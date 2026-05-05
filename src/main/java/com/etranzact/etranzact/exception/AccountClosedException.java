package com.etranzact.etranzact.exception;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AccountClosedException extends RuntimeException {
    public AccountClosedException(String accountNumber) {
        super("Account is not active");
        log.debug("Operation attempted on inactive account: {}", accountNumber);
    }
}
