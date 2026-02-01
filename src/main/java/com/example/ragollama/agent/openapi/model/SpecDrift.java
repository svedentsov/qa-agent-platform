package com.example.ragollama.agent.openapi.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одно расхождение между спецификацией и реализацией")
public record SpecDrift(
        EndpointInfo endpoint,
        DriftType driftType
) {
    public enum DriftType {
        MISSING_IN_CODE,
        MISSING_IN_SPEC
    }
}
