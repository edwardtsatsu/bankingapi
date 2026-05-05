package com.etranzact.etranzact.unit;

import com.etranzact.etranzact.util.CurrencyUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CurrencyUtilsTest {

    @ParameterizedTest
    @CsvSource({
        "1.00,   GHS, 100",
        "1.50,   GHS, 150",
        "0.01,   GHS, 1",
        "100.00, USD, 10000",
        "9.99,   EUR, 999",
        "1,      JPY, 1",
        "100,    JPY, 100",
        "1.000,  KWD, 1000",
        "1.999,  KWD, 1999",
    })
    void toMinorUnits_convertsCorrectly(String major, String currency, long expectedMinor) {
        assertThat(CurrencyUtils.toMinorUnits(new BigDecimal(major), currency))
                .isEqualTo(expectedMinor);
    }

    @ParameterizedTest
    @CsvSource({
        "100,   GHS, 1.00",
        "150,   GHS, 1.50",
        "1,     GHS, 0.01",
        "10000, USD, 100.00",
        "1,     JPY, 1",
        "100,   JPY, 100",
        "1000,  KWD, 1.000",
    })
    void toMajorUnits_convertsCorrectly(long minor, String currency, String expectedMajor) {
        assertThat(CurrencyUtils.toMajorUnits(minor, currency))
                .isEqualByComparingTo(new BigDecimal(expectedMajor));
    }

    @Test
    void roundTrip_preservesValue() {
        BigDecimal original = new BigDecimal("42.50");
        Long minor = CurrencyUtils.toMinorUnits(original, "GHS");
        BigDecimal back = CurrencyUtils.toMajorUnits(minor, "GHS");
        assertThat(back).isEqualByComparingTo(original);
    }

    @ParameterizedTest
    @CsvSource({
        "JPY, 0",
        "KRW, 0",
        "USD, 2",
        "GHS, 2",
        "EUR, 2",
        "KWD, 3",
        "BHD, 3",
    })
    void decimalPlaces_returnsCorrectScale(String currency, int expected) {
        assertThat(CurrencyUtils.decimalPlaces(currency)).isEqualTo(expected);
    }
}
