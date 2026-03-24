package com.svedentsov.rag.ide.dto;

public record AdherenceAnalysisRequest(
        String codeContent,
        String project,
        String module,
        String layer
) {
}
