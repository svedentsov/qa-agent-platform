package com.svedentsov.qa.pushquality.domain;

import java.time.Instant;
import java.util.UUID;

/** Immutable provenance for a new evaluator identity, distinct from version restore. */
public final class PushGlobalEvaluatorCloneContracts {
    private PushGlobalEvaluatorCloneContracts() { }

    public record CloneSource(
        String evaluatorCode, UUID versionId,
        String sourceEvaluatorCode, UUID sourceVersionId, int sourceVersion,
        String sourceContentDigest, String sourcePromptDigest,
        String createdBy, Instant createdAt
    ) { }

    public record CloneSourceResponse(CloneSource source) { }
}
