package com.svedentsov.qa.orchestration.determinism;

import java.util.UUID;

@FunctionalInterface
public interface OrchestrationIdSource {
    UUID next(String namespace);
}
