package com.svedentsov.rag.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ImpactAnalysis(
        String impactedComponent,
        String impactDescription,
        String severity,
        String sourceFile
) {
}
