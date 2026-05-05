package com.etranzact.etranzact.audit;

import com.etranzact.etranzact.domain.entity.OutboxEvent;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.repository.OutboxEventRepository;
import com.etranzact.etranzact.util.IpUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Around("@annotation(audited)")
    public Object audit(ProceedingJoinPoint joinPoint, Audited audited) throws Throwable {
        Object result = null;
        Throwable thrown = null;
        try {
            result = joinPoint.proceed();
            return result;
        } catch (Throwable t) {
            thrown = t;
            throw t;
        } finally {
            writeOutboxEvent(audited, joinPoint, result, thrown); // failure rolls back the transaction
        }
    }

    private void writeOutboxEvent(Audited audited, ProceedingJoinPoint joinPoint, Object result, Throwable thrown) throws Exception {
        String action = thrown != null ? audited.action() + "_FAILED" : audited.action();
        String details = thrown != null
                ? joinPoint.getSignature().getName() + ": " + thrown.getMessage()
                : joinPoint.getSignature().getName();

        AuditEventPayload payload = new AuditEventPayload(
                resolveActor(),
                action,
                audited.entityType(),
                extractEntityId(result, joinPoint),
                details,
                resolveIp()
        );

        outboxEventRepository.save(OutboxEvent.builder()
                .eventType("AUDIT")
                .payload(objectMapper.writeValueAsString(payload))
                .build());
    }

    private String extractEntityId(Object result, ProceedingJoinPoint joinPoint) {
        if (result instanceof AccountResponse r) return String.valueOf(r.getId());
        for (Object arg : joinPoint.getArgs()) {
            if (arg instanceof java.util.UUID id) return id.toString();
        }
        return null;
    }

    private String resolveActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (auth != null && auth.isAuthenticated()) ? auth.getName() : "anonymous";
    }

    private String resolveIp() {
        try {
            var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            return attrs != null ? IpUtils.resolve(attrs.getRequest()) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
