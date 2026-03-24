package com.svedentsov.rag.ide.dto;

public record AdherenceAnalysisResponse(
        String type,
        String message,
        String context
) {
}
