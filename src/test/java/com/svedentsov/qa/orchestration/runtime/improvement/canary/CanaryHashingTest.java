package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanaryHashingTest {

    @Test
    void hashDoesNotDependOnCallerDateSettings() {
        CanaryHashing numeric = new CanaryHashing(new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
        CanaryHashing textual = new CanaryHashing(new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
        CanaryContracts.CanaryPlan plan = CanaryTestFixtures.plan();

        assertEquals(numeric.planHash(plan), textual.planHash(plan));
        assertEquals(numeric.encode(plan), textual.encode(plan));
        assertTrue(numeric.encode(plan).json().contains("\"createdAt\":\"2026-07-11T12:00:00Z\""));
    }
}
