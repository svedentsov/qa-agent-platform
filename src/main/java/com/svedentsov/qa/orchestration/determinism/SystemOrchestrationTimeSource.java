package com.svedentsov.qa.orchestration.determinism;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

@Component
public class SystemOrchestrationTimeSource implements OrchestrationTimeSource {
    private final Clock clock = Clock.systemUTC();

    @Override
    public Instant now() {
        return clock.instant();
    }
}
