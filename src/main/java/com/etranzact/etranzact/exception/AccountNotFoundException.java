package com.etranzact.etranzact.exception;

import lombok.extern.slf4j.Slf4j;

import java.util.UUID;

@Slf4j
public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException(UUID accountId) {
        super("Account not found");
        log.debug("Account not found: {}", accountId);
    }
}
