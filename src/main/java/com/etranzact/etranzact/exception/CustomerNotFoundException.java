package com.etranzact.etranzact.exception;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class CustomerNotFoundException extends RuntimeException {
    public CustomerNotFoundException(String email) {
        super("Customer not found");
        log.debug("Customer not found for email: {}", email);
    }
    public CustomerNotFoundException(Long id) {
        super("Customer not found");
        log.debug("Customer not found for id: {}", id);
    }
}
