package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ImpactAnalysis(
        String impactedComponent,
        String impactDescription,
        String severity,
        String sourceFile
) {
}
