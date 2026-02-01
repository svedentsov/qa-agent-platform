package com.example.ragollama.ide.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record MentoringAnalysisResponse(
        String type,
        String violation,
        String principle,
        String explanation,
        String suggestion,
        String codeDiff
) {
}
