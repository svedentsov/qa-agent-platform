package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Builder
public record SupportQualityRunRequest(
        UUID projectId,
        String packageCode,
        UUID modelVersionId,
        String environment,
        String agentName,
        String agentLevel,
        String language,
        String modelName,
        BigDecimal temperature,
        Integer maxTokens,
        Integer timeoutSeconds,
        Integer parallelism,
        Integer retryCount,
        Boolean stopOnCriticalFailure,
        String runMode,
        UUID expectedJsonSchemaArtifactId,
        String expectedJsonSchemaName,
        Map<String, Object> expectedJsonSchema,
        UUID scenarioBuilderDraftId,
        Instant periodStart,
        Instant periodEnd,
        Map<String, BigDecimal> metricValues,
        String createdBy
) {
}
