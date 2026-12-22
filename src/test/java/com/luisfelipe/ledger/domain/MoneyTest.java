package com.luisfelipe.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @Test
    void normalizesScaleUpToTwoDecimalPlaces() {
        assertThat(Money.of(new BigDecimal("10")).amount()).isEqualTo(new BigDecimal("10.00"));
        assertThat(Money.of(new BigDecimal("10.5")).amount()).isEqualTo(new BigDecimal("10.50"));
        assertThat(Money.of(new BigDecimal("10.55")).amount()).isEqualTo(new BigDecimal("10.55"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-0.01", "-10", "10.001", "10.000", "0.123"})
    void rejectsNonPositiveOrMoreThanTwoDecimalPlaces(String raw) {
        assertThatThrownBy(() -> Money.of(new BigDecimal(raw))).isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> Money.of((BigDecimal) null)).isInstanceOf(InvalidAmountException.class);
    }
}
