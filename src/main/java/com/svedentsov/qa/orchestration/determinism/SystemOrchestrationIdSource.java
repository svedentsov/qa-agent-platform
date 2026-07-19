package com.svedentsov.qa.orchestration.determinism;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class SystemOrchestrationIdSource implements OrchestrationIdSource {
    @Override
    public UUID next(String namespace) {
        return UUID.randomUUID();
    }
}
