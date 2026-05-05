package com.etranzact.etranzact.exception;

public class InvalidPinException extends RuntimeException {
    public InvalidPinException() {
        super("Invalid transaction PIN");
    }
}
