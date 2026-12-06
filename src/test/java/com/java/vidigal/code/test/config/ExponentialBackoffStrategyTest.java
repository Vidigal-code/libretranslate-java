package com.java.vidigal.code.test.config;

import com.java.vidigal.code.utilities.config.ExponentialBackoffStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExponentialBackoffStrategyTest {

    private final ExponentialBackoffStrategy strategy = new ExponentialBackoffStrategy(100, 2.0, 1_000);

    @ParameterizedTest
    @CsvSource({"1, 100", "2, 200", "3, 400", "4, 800", "5, 1000", "60, 1000", "5000, 1000"})
    void doublesTheDelayUpToTheMaximum(int attempt, long expectedDelayMillis) {
        assertEquals(expectedDelayMillis, strategy.getNextDelay(attempt));
    }

    @Test
    void rejectsANonPositiveAttempt() {
        assertThrows(IllegalArgumentException.class, () -> strategy.getNextDelay(0));
    }

    @Test
    void rejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new ExponentialBackoffStrategy(0, 2.0, 1_000));
        assertThrows(IllegalArgumentException.class, () -> new ExponentialBackoffStrategy(100, 1.0, 1_000));
        assertThrows(IllegalArgumentException.class, () -> new ExponentialBackoffStrategy(100, 2.0, 99));
    }
}
