package com.svedentsov.qa.agenttesting.agent.core;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record AiAgentTestingContext(
        UUID runId,
        String agentName,
        UUID scenarioId,
        UUID scenarioVersionId,
        Map<String, Object> inputPayload,
        Map<String, Object> expectedBehavior,
        Map<String, Object> policyConstraints,
        Map<String, Object> qualityProfile,
        Map<String, Object> modelConfig,
        Map<String, Object> parsedOutput,
        Map<String, Object> metrics,
        Map<String, Object> baseline,
        Map<String, Object> metadata
) {

    public AiAgentTestingContext {
        inputPayload = safeMap(inputPayload);
        expectedBehavior = safeMap(expectedBehavior);
        policyConstraints = safeMap(policyConstraints);
        qualityProfile = safeMap(qualityProfile);
        modelConfig = safeMap(modelConfig);
        parsedOutput = safeMap(parsedOutput);
        metrics = safeMap(metrics);
        baseline = safeMap(baseline);
        metadata = safeMap(metadata);
    }

    public Object input(String key) {
        return inputPayload.get(key);
    }

    public Object output(String key) {
        return parsedOutput.get(key);
    }

    public List<?> outputList(String key) {
        Object value = parsedOutput.get(key);
        return value instanceof List<?> list ? list : List.of();
    }

    public AiAgentTestingContext withMetadata(Map<String, Object> metadata) {
        return new AiAgentTestingContext(
                runId,
                agentName,
                scenarioId,
                scenarioVersionId,
                inputPayload,
                expectedBehavior,
                policyConstraints,
                qualityProfile,
                modelConfig,
                parsedOutput,
                metrics,
                baseline,
                mergeMetadata(this.metadata, metadata)
        );
    }

    public AiAgentTestingContext withMetadata(String key, Object value) {
        return withMetadata(Map.of(key, value));
    }

    public AiAgentTestingContext withParsedOutput(Map<String, Object> parsedOutput) {
        return new AiAgentTestingContext(
                runId,
                agentName,
                scenarioId,
                scenarioVersionId,
                inputPayload,
                expectedBehavior,
                policyConstraints,
                qualityProfile,
                modelConfig,
                parsedOutput == null ? Map.of() : parsedOutput,
                metrics,
                baseline,
                metadata
        );
    }

    private static Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null ? Map.of() : new LinkedHashMap<>(value);
    }

    private static Map<String, Object> mergeMetadata(Map<String, Object> base, Map<String, Object> additions) {
        if (additions == null || additions.isEmpty()) {
            return base;
        }
        Map<String, Object> merged = new LinkedHashMap<>(base);
        merged.putAll(additions);
        return merged;
    }
}
