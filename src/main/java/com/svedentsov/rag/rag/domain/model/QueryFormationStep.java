package com.svedentsov.rag.rag.domain.model;

public record QueryFormationStep(
        String stepName,
        String description,
        Object result
) {
}
