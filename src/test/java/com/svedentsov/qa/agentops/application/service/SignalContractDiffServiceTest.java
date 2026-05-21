package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalContractDiffServiceTest {

    private final SignalContractDiffService service = new SignalContractDiffService();

    @Test
    void shouldMarkAddedRequiredFieldAsBreaking() {
        var result = service.compare(
                List.of(field("event_id", "string", true)),
                List.of(field("event_id", "string", true), field("cost", "number", true))
        );

        assertEquals(1, result.summary().added());
        assertEquals(1, result.summary().breaking());
        assertTrue(result.changes().stream()
                .filter(change -> "cost".equals(change.fieldPath()))
                .findFirst()
                .orElseThrow()
                .breaking());
    }

    @Test
    void shouldTreatIntegerToNumberAsWarningNotBreaking() {
        var result = service.compare(
                List.of(field("latency_ms", "integer", true)),
                List.of(field("latency_ms", "number", true))
        );

        assertEquals(1, result.summary().changed());
        assertEquals(1, result.summary().warnings());
        assertEquals(0, result.summary().breaking());
        assertFalse(result.changes().get(0).breaking());
        assertEquals("warning", result.changes().get(0).compatibility());
    }

    @Test
    void shouldMarkRemovedFieldAsBreaking() {
        var result = service.compare(
                List.of(field("event_id", "string", true), field("trace_id", "string", false)),
                List.of(field("event_id", "string", true))
        );

        assertEquals(1, result.summary().removed());
        assertEquals(1, result.summary().breaking());
    }

    private AgentOpsSignalContractField field(String path, String type, boolean required) {
        return AgentOpsSignalContractField.builder()
                .id(UUID.randomUUID())
                .fieldPath(path)
                .fieldName(path)
                .jsonType(type)
                .required(required)
                .nullable(false)
                .sortOrder(10)
                .build();
    }
}
