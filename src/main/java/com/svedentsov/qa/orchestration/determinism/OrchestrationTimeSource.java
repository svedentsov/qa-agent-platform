package com.svedentsov.qa.orchestration.determinism;

import java.time.Instant;

@FunctionalInterface
public interface OrchestrationTimeSource {
    Instant now();
}
