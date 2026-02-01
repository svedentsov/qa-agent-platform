package com.example.ragollama.monitoring.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record VerificationResult(
        boolean isValid,
        List<String> missingCitations,
        String reasoning
) {
}
