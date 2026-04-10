package com.svedentsov.qa.rag.domain.model;

public record QueryFormationStep(
        String stepName,
        String description,
        Object result
) {
}
