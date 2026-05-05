package com.etranzact.etranzact.exception;

public class UnauthorizedAccountAccessException extends RuntimeException {
    public UnauthorizedAccountAccessException() {
        super("You are not authorized to access this account");
    }
}
