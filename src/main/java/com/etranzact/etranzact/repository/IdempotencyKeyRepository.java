package com.etranzact.etranzact.repository;

import com.etranzact.etranzact.domain.entity.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, UUID> {
    Optional<IdempotencyKey> findByIdempotencyKeyAndCustomerEmail(String idempotencyKey, String customerEmail);
}
