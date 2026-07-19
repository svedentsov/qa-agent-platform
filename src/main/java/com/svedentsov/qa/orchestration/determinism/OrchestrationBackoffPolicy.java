package com.svedentsov.qa.orchestration.determinism;

import java.time.Duration;

@FunctionalInterface
public interface OrchestrationBackoffPolicy {
    Duration delay(Duration base, Duration maximum, int attempt, String stableOperationKey);
}
