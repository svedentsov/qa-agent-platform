package com.svedentsov.qa.orchestration.determinism;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Reproducible exponential backoff with bounded ±10% jitter derived from the operation key. */
@Component
public class SeededOrchestrationBackoffPolicy implements OrchestrationBackoffPolicy {
    @Override
    public Duration delay(Duration base, Duration maximum, int attempt, String stableOperationKey) {
        Duration safeBase = positive(base, Duration.ofSeconds(1));
        Duration safeMaximum = positive(maximum, safeBase);
        int exponent = Math.max(0, Math.min(30, attempt - 1));
        long unjittered;
        try {
            unjittered = Math.min(safeMaximum.toMillis(), Math.multiplyExact(safeBase.toMillis(), 1L << exponent));
        } catch (ArithmeticException error) {
            unjittered = safeMaximum.toMillis();
        }
        int bucket = Math.floorMod(java.util.Arrays.hashCode(
                String.valueOf(stableOperationKey).getBytes(StandardCharsets.UTF_8)), 21) - 10;
        long jittered = Math.max(1, unjittered + Math.round(unjittered * (bucket / 100.0)));
        return Duration.ofMillis(Math.min(safeMaximum.toMillis(), jittered));
    }

    private Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}
