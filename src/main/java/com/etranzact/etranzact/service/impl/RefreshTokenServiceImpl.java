package com.etranzact.etranzact.service.impl;

import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.RefreshToken;
import com.etranzact.etranzact.exception.TokenException;
import com.etranzact.etranzact.repository.RefreshTokenRepository;
import com.etranzact.etranzact.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;

    @Value("${app.jwt.refresh-expiration-days:7}")
    private int refreshExpirationDays;

    @Override
    @Transactional
    public RefreshToken create(Customer customer) {
        String rawToken = UUID.randomUUID().toString();
        LocalDateTime expiresAt = LocalDateTime.now().plusDays(refreshExpirationDays);
        refreshTokenRepository.save(RefreshToken.builder()
                .token(hash(rawToken))
                .customer(customer)
                .expiresAt(expiresAt)
                .revoked(false)
                .build());
        // Return an unmanaged instance carrying the raw token — DB holds the hash
        return RefreshToken.builder()
                .token(rawToken)
                .customer(customer)
                .expiresAt(expiresAt)
                .revoked(false)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public RefreshToken validate(String token) {
        return refreshTokenRepository.findByToken(hash(token))
                .filter(RefreshToken::isValid)
                .orElseThrow(() -> new TokenException("Refresh token is invalid or expired"));
    }

    @Override
    @Transactional
    public void revoke(String token) {
        refreshTokenRepository.findByToken(hash(token)).ifPresent(t -> {
            t.setRevoked(true);
            refreshTokenRepository.save(t);
        });
    }

    private static String hash(String token) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    @Override
    @Transactional
    public void revokeAll(UUID customerId) {
        refreshTokenRepository.revokeAllByCustomerId(customerId);
    }
}
