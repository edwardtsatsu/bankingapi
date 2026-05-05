package com.etranzact.etranzact.filter;

import com.etranzact.etranzact.util.IpUtils;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final String TOO_MANY_REQUESTS_BODY =
            "{\"success\":false,\"message\":\"Too many requests. Please try again later.\"}";

    private static final Pattern FINANCIAL_URI = Pattern.compile(
            ".*/api/v1/accounts/[0-9a-fA-F\\-]{36}/(deposit|withdraw|transfer)$");

    private final int loginLimit;
    private final int registerLimit;
    private final int financialLimit;
    private final int refreshLimit;

    private final LoadingCache<String, AtomicInteger> loginCounters;
    private final LoadingCache<String, AtomicInteger> registerCounters;
    private final LoadingCache<String, AtomicInteger> financialCounters;
    private final LoadingCache<String, AtomicInteger> refreshCounters;

    public RateLimitFilter(
            @Value("${app.rate-limit.login:5}") int loginLimit,
            @Value("${app.rate-limit.register:3}") int registerLimit,
            @Value("${app.rate-limit.financial:10}") int financialLimit,
            @Value("${app.rate-limit.refresh:10}") int refreshLimit) {
        this.loginLimit = loginLimit;
        this.registerLimit = registerLimit;
        this.financialLimit = financialLimit;
        this.refreshLimit = refreshLimit;
        this.loginCounters    = buildCounter();
        this.registerCounters = buildCounter();
        this.financialCounters = buildCounter();
        this.refreshCounters  = buildCounter();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if ("POST".equalsIgnoreCase(request.getMethod()) && isRateLimited(request)) {
            response.setStatus(HTTP_TOO_MANY_REQUESTS);
            response.setContentType("application/json");
            response.getWriter().write(TOO_MANY_REQUESTS_BODY);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isRateLimited(HttpServletRequest request) {
        String ip = IpUtils.resolve(request);
        String uri = request.getRequestURI();

        if (uri.endsWith("/api/v1/auth/login")) {
            return loginCounters.get(ip).incrementAndGet() > loginLimit;
        }
        if (uri.endsWith("/api/v1/auth/register")) {
            return registerCounters.get(ip).incrementAndGet() > registerLimit;
        }
        if (uri.endsWith("/api/v1/auth/refresh")) {
            return refreshCounters.get(ip).incrementAndGet() > refreshLimit;
        }
        if (FINANCIAL_URI.matcher(uri).matches()) {
            return financialCounters.get(ip).incrementAndGet() > financialLimit;
        }
        return false;
    }

    private static LoadingCache<String, AtomicInteger> buildCounter() {
        return Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(1))
                .build(key -> new AtomicInteger(0));
    }
}
