package com.cloudarc.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {
    private final List<Duration> slept = new ArrayList<>();
    private final RetryPolicy policy = new RetryPolicy(4, Duration.ofMillis(100), Duration.ofMillis(300),
            slept::add, () -> 1.0);

    @Test
    void backsOffExponentiallyUpToTheCapThenGivesUp() {
        AtomicInteger calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> policy.call(() -> {
            calls.incrementAndGet();
            throw new IllegalStateException();
        }, e -> true));
        assertEquals(4, calls.get());
        assertEquals(List.of(Duration.ofMillis(100), Duration.ofMillis(200), Duration.ofMillis(300)), slept);
    }

    @Test
    void returnsAsSoonAsAnAttemptSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        assertEquals("ok", policy.call(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new IllegalStateException();
            }
            return "ok";
        }, e -> true));
        assertEquals(2, slept.size());
    }

    @Test
    void doesNotRetryPermanentErrors() {
        assertThrows(IllegalArgumentException.class, () -> policy.call(() -> {
            throw new IllegalArgumentException();
        }, IllegalStateException.class::isInstance));
        assertEquals(0, slept.size());
    }
}
