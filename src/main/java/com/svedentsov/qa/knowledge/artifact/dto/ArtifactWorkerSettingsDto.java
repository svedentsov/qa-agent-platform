package com.svedentsov.qa.knowledge.artifact.dto;

public record ArtifactWorkerSettingsDto(
        Boolean enabled,
        Integer legacyBatchSize,
        Integer configuredStageDispatchSize,
        Integer effectiveStageDispatchSize,
        Integer configuredRunFetchSize,
        Integer effectiveRunFetchSize,
        Integer configuredRunConcurrency,
        Integer effectiveRunConcurrency,
        Boolean dispatchInProgress,
        Long pollDelayMs,
        Boolean staleRecoveryEnabled,
        Long staleRecoveryTimeoutMs,
        Long staleRecoveryTimeoutSeconds,
        Long staleRecoveryDelayMs,
        Integer staleRecoveryBatchSize,
        Boolean recoveryInProgress
) {
}
