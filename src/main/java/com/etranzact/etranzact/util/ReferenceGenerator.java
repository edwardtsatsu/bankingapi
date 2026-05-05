package com.etranzact.etranzact.util;

import java.util.UUID;

public final class ReferenceGenerator {

    private static final String ACCOUNT_PREFIX = "ACC";
    private static final String TRANSACTION_PREFIX = "TXN";
    private static final int SUFFIX_LENGTH = 13;

    private ReferenceGenerator() {}

    public static String accountNumber() {
        return ACCOUNT_PREFIX + randomSuffix();
    }

    public static String transactionReference() {
        return TRANSACTION_PREFIX + randomSuffix();
    }

    private static String randomSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, SUFFIX_LENGTH).toUpperCase();
    }
}
