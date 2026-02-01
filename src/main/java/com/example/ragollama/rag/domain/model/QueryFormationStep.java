package com.example.ragollama.rag.domain.model;

import io.swagger.v3.oas.annotations.media.Schema;

public record QueryFormationStep(
        String stepName,
        String description,
        Object result
) {
}
