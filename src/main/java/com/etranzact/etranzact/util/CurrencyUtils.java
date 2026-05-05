package com.etranzact.etranzact.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class CurrencyUtils {

    private CurrencyUtils() {}

    public static Long toMinorUnits(BigDecimal majorAmount, String currencyCode) {
        int scale = decimalPlaces(currencyCode);
        return majorAmount
                .multiply(BigDecimal.TEN.pow(scale))
                .setScale(0, RoundingMode.HALF_EVEN)
                .longValue();
    }

    public static BigDecimal toMajorUnits(Long minorAmount, String currencyCode) {
        int scale = decimalPlaces(currencyCode);
        return BigDecimal.valueOf(minorAmount)
                .divide(BigDecimal.TEN.pow(scale), scale, RoundingMode.HALF_EVEN);
    }

    // Using this to take care of the future if iun case we want to handle other currency
    // for an account, eg dollar account
    public static int decimalPlaces(String currencyCode) {
        return switch (currencyCode.toUpperCase()) {
            case "JPY", "KRW", "VND", "CLP", "GNF", "IDR", "ISK",
                 "MGA", "PYG", "RWF", "UGX", "XAF", "XOF", "BIF" -> 0;
            case "KWD", "BHD", "OMR", "JOD", "IQD", "TND", "LYD" -> 3;
            default -> 2;
        };
    }
}
