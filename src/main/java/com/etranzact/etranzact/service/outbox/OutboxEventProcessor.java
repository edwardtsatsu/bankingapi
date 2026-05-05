package com.etranzact.etranzact.service.outbox;

import com.etranzact.etranzact.audit.AuditEventPayload;
import com.etranzact.etranzact.domain.entity.AuditLog;
import com.etranzact.etranzact.domain.entity.OutboxEvent;
import com.etranzact.etranzact.repository.AuditLogRepository;
import com.etranzact.etranzact.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Outbox pattern: reads unprocessed audit events written in the same transaction
 * as the business operation and reliably fans them out to audit_logs.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OutboxEventProcessor {

    private final OutboxEventRepository outboxEventRepository;
    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${app.outbox.poll-ms:5000}")
    @Transactional
    public void process() {
        List<OutboxEvent> pending = outboxEventRepository.findTop50ByProcessedFalseOrderByCreatedAtAsc();
        for (OutboxEvent event : pending) {
            try {
                AuditEventPayload p = objectMapper.readValue(event.getPayload(), AuditEventPayload.class);
                auditLogRepository.save(AuditLog.builder()
                        .actorEmail(p.actorEmail())
                        .action(p.action())
                        .entityType(p.entityType())
                        .entityId(p.entityId())
                        .details(p.details())
                        .ipAddress(p.ipAddress())
                        .build());
                event.setProcessed(true);
                event.setProcessedAt(LocalDateTime.now());
                outboxEventRepository.save(event);
            } catch (Exception e) {
                log.error("Failed to process outbox event {}: {}", event.getId(), e.getMessage());
            }
        }
    }
}
