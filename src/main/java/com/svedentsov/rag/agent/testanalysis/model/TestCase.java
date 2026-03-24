package com.svedentsov.rag.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCase(
        String title,
        String type,
        List<String> steps,
        String expectedResult
) {
}
