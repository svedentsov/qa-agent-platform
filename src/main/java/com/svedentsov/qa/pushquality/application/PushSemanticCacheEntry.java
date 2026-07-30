package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable private cache value created only by the validated admission path.
 */
@JsonIgnoreType
public final class PushSemanticCacheEntry {

    private final FullEvaluationFingerprint evaluationFingerprint;
    private final PushSemanticTaskOutput output;
    private final PushSemanticValidationReceipt validationReceipt;
    private final Instant createdAt;
    private final Instant expiresAt;

    PushSemanticCacheEntry(
            FullEvaluationFingerprint evaluationFingerprint,
            PushSemanticTaskOutput output,
            PushSemanticValidationReceipt validationReceipt,
            Instant createdAt,
            Instant expiresAt
    ) {
        this.evaluationFingerprint = Objects.requireNonNull(
                evaluationFingerprint,
                "evaluationFingerprint"
        );
        this.output = Objects.requireNonNull(output, "output");
        this.validationReceipt = Objects.requireNonNull(
                validationReceipt,
                "validationReceipt"
        );
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        validateBindings();
        if (!PushSemanticCacheService.isAdmissible(
                this.evaluationFingerprint,
                this.output,
                this.validationReceipt
        )) {
            throw new IllegalArgumentException(
                    "unsafe semantic output cannot enter cache storage"
            );
        }
    }

    public FullEvaluationFingerprint evaluationFingerprint() {
        return evaluationFingerprint;
    }

    @JsonIgnore
    public PushSemanticTaskOutput output() {
        return output;
    }

    public String outputFingerprint() {
        return validationReceipt.outputFingerprint();
    }

    @JsonIgnore
    public PushSemanticValidationReceipt validationReceipt() {
        return validationReceipt;
    }

    public UUID sourceExecutionRef() {
        return validationReceipt.sourceExecutionRef();
    }

    public UUID sourceStageAttemptRef() {
        return validationReceipt.sourceStageAttemptRef();
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public boolean isExpiredAt(Instant instant) {
        return !Objects.requireNonNull(instant, "instant")
                .isBefore(expiresAt);
    }

    @Override
    public String toString() {
        return "PushSemanticCacheEntry[evaluationFingerprint="
                + evaluationFingerprint.digest()
                + ", outputFingerprint=" + outputFingerprint()
                + ", taskType=" + output.taskType()
                + ", schemaVersion=" + output.schemaVersion()
                + ", output=[PRIVATE_SEMANTIC_PAYLOAD]"
                + ", validation=" + validationReceipt
                + ", expiresAt=" + expiresAt
                + "]";
    }

    private void validateBindings() {
        if (output.taskType() != evaluationFingerprint.taskType()
                || !output.schemaVersion().equals(
                evaluationFingerprint.outputSchemaVersion()
        )
                || !validationReceipt.evaluationFingerprint().equals(
                evaluationFingerprint.digest()
        )
                || !validationReceipt.taskInputFingerprint().equals(
                evaluationFingerprint.components().get(
                        FingerprintComponent.TASK_INPUT_FINGERPRINT
                )
        )
                || !createdAt.isBefore(expiresAt)) {
            throw new IllegalArgumentException(
                    "semantic cache entry bindings are inconsistent"
            );
        }
    }
}
