package com.etranzact.etranzact.infrastructure.cache;

import com.etranzact.etranzact.repository.IdempotencyKeyRepository;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Cache-Aside pattern: check in-memory cache first, fall back to DB on a miss,
 * then populate the cache so subsequent requests skip the DB entirely.
 * I would have handled this with REDIS if there is time--
 */
@Component
@RequiredArgsConstructor
public class IdempotencyCache {

    private final IdempotencyKeyRepository repository;

    private final Cache<String, Boolean> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofHours(24))
            .maximumSize(10_000)
            .build();

    public boolean isProcessed(String idempotencyKey, String userEmail) {
        String key = cacheKey(idempotencyKey, userEmail);
        if (cache.getIfPresent(key) != null) return true;

        boolean inDb = repository
                .findByIdempotencyKeyAndCustomerEmail(idempotencyKey, userEmail)
                .filter(k -> k.getExpiresAt().isAfter(LocalDateTime.now()))
                .isPresent();

        if (inDb) cache.put(key, Boolean.TRUE);
        return inDb;
    }

    public void markProcessed(String idempotencyKey, String userEmail) {
        cache.put(cacheKey(idempotencyKey, userEmail), Boolean.TRUE);
    }

    private String cacheKey(String idempotencyKey, String userEmail) {
        return userEmail + ":" + idempotencyKey;
    }
}
