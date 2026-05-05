package com.etranzact.etranzact.unit;

import com.etranzact.etranzact.util.ReferenceGenerator;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceGeneratorTest {

    @Test
    void accountNumber_startsWithACC() {
        assertThat(ReferenceGenerator.accountNumber()).startsWith("ACC");
    }

    @Test
    void transactionReference_startsWithTXN() {
        assertThat(ReferenceGenerator.transactionReference()).startsWith("TXN");
    }

    @Test
    void accountNumber_hasExpectedLength() {
        assertThat(ReferenceGenerator.accountNumber()).hasSize(16);
    }

    @Test
    void transactionReference_hasExpectedLength() {
        assertThat(ReferenceGenerator.transactionReference()).hasSize(16);
    }

    @Test
    void accountNumbers_areUnique() {
        Set<String> refs = IntStream.range(0, 1000)
                .mapToObj(i -> ReferenceGenerator.accountNumber())
                .collect(Collectors.toSet());
        assertThat(refs).hasSize(1000);
    }

    @Test
    void transactionReferences_areUnique() {
        Set<String> refs = IntStream.range(0, 1000)
                .mapToObj(i -> ReferenceGenerator.transactionReference())
                .collect(Collectors.toSet());
        assertThat(refs).hasSize(1000);
    }

    @Test
    void accountNumber_isUppercaseAlphanumeric() {
        assertThat(ReferenceGenerator.accountNumber()).matches("[A-Z0-9]+");
    }
}
