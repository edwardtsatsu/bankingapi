package com.etranzact.etranzact.service;

import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.RefreshToken;

import java.util.UUID;

public interface RefreshTokenService {
    RefreshToken create(Customer customer);
    RefreshToken validate(String token);
    void revoke(String token);
    void revokeAll(UUID customerId);
}
