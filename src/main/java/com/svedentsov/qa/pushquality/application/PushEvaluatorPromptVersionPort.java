package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort.EvaluatorPromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable lifecycle for project-scoped evaluator prompt versions.
 */
public interface PushEvaluatorPromptVersionPort {

    Mono<StoredEvaluatorPromptDefinition> findDefinition(
        UUID projectId,
        String evaluatorCode
    );

    Mono<StoredEvaluatorPromptVersion> findCurrent(
        UUID projectId,
        String evaluatorCode
    );

    Mono<StoredEvaluatorPromptVersion> findVersion(
        UUID projectId,
        String evaluatorCode,
        UUID versionId
    );

    Flux<StoredEvaluatorPromptVersion> findHistory(
        UUID projectId,
        String evaluatorCode
    );

    Mono<EvaluatorPromptArtifactReservation> reserve(
        ReserveEvaluatorPromptArtifactCommand command
    );

    Mono<StoredEvaluatorPromptVersion> publish(
        PublishEvaluatorPromptVersionCommand command
    );

    Mono<StoredEvaluatorPromptVersion> findIdempotentUpdate(
        EvaluatorPromptUpdateReplayQuery query
    );

    Mono<Void> failReservation(
        UUID projectId,
        UUID reservationToken,
        Instant failedAt
    );

    Mono<StoredEvaluatorPromptDefinition> moveProductionLabel(
        MoveEvaluatorPromptProductionLabelCommand command
    );

    record StoredEvaluatorPromptDefinition(
        UUID projectId,
        String evaluatorCode,
        String familyCode,
        SemanticTaskType taskType,
        long definitionRevision,
        UUID currentVersionId,
        UUID productionVersionId,
        String createdBy,
        Instant createdAt,
        String updatedBy,
        Instant updatedAt
    ) {

        public StoredEvaluatorPromptDefinition {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            familyCode = validFamilyCode(familyCode);
            taskType = Objects.requireNonNull(taskType, "taskType");
            if (familyCode.isBlank()) {
                throw new IllegalArgumentException(
                    "Evaluator prompt family is invalid"
                );
            }
            positive(definitionRevision, "definitionRevision");
            required(createdBy, "createdBy", 255);
            Objects.requireNonNull(createdAt, "createdAt");
            required(updatedBy, "updatedBy", 255);
            Objects.requireNonNull(updatedAt, "updatedAt");
        }

        public StoredEvaluatorPromptDefinition(
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            long definitionRevision,
            UUID currentVersionId,
            String createdBy,
            Instant createdAt,
            String updatedBy,
            Instant updatedAt
        ) {
            this(
                projectId, evaluatorCode, familyCode, taskType,
                definitionRevision, currentVersionId, currentVersionId,
                createdBy, createdAt, updatedBy, updatedAt
            );
        }
    }

    record MoveEvaluatorPromptProductionLabelCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedDefinitionRevision,
        UUID versionId,
        String actorId,
        Instant occurredAt
    ) {

        public MoveEvaluatorPromptProductionLabelCommand {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            Objects.requireNonNull(versionId, "versionId");
            required(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record ReserveEvaluatorPromptArtifactCommand(
        UUID projectId,
        String evaluatorCode,
        String familyCode,
        SemanticTaskType taskType,
        long expectedDefinitionRevision,
        UUID baseVersionId,
        String promptDigest,
        int promptBytes,
        UUID artifactId,
        UUID reservationToken,
        String actorId,
        Instant occurredAt
    ) {

        public ReserveEvaluatorPromptArtifactCommand {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            familyCode = validFamilyCode(familyCode);
            taskType = Objects.requireNonNull(taskType, "taskType");
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            if (expectedDefinitionRevision > 1) {
                Objects.requireNonNull(baseVersionId, "baseVersionId");
            }
            hash(promptDigest, "promptDigest");
            if (promptBytes < 1) {
                throw new IllegalArgumentException(
                    "Prompt bytes must be positive"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(reservationToken, "reservationToken");
            required(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

    }

    record EvaluatorPromptArtifactReservation(
        UUID projectId,
        String evaluatorCode,
        long expectedDefinitionRevision,
        UUID expectedCurrentVersionId,
        UUID baseVersionId,
        int version,
        UUID versionId,
        UUID artifactId,
        UUID reservationToken,
        String promptDigest,
        int promptBytes
    ) {

        public EvaluatorPromptArtifactReservation {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Stored evaluator prompt version must be positive"
                );
            }
            if ((version == 1) != (baseVersionId == null)) {
                throw new IllegalArgumentException(
                    "Only the first evaluator prompt version may omit a base"
                );
            }
            Objects.requireNonNull(versionId, "versionId");
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(reservationToken, "reservationToken");
            hash(promptDigest, "promptDigest");
            if (promptBytes < 1) {
                throw new IllegalArgumentException(
                    "Prompt bytes must be positive"
                );
            }
        }

        public EvaluatorPromptArtifactCoordinate coordinate() {
            return new EvaluatorPromptArtifactCoordinate(
                projectId,
                evaluatorCode,
                artifactId
            );
        }
    }

    record PublishEvaluatorPromptVersionCommand(
        EvaluatorPromptArtifactReservation reservation,
        StoredEvaluatorPromptArtifact storedArtifact,
        PromptProtection protection,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId,
        String actorId,
        Instant occurredAt,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {

        public PublishEvaluatorPromptVersionCommand {
            Objects.requireNonNull(reservation, "reservation");
            Objects.requireNonNull(storedArtifact, "storedArtifact");
            Objects.requireNonNull(protection, "protection");
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            Objects.requireNonNull(modelBinding, "modelBinding");
            Objects.requireNonNull(modelConfiguration, "modelConfiguration");
            Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            required(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
            if (!reservation.coordinate().locator().equals(
                storedArtifact.locator()
            ) || !reservation.promptDigest().equals(
                storedArtifact.plaintextSha256()
            ) || reservation.promptBytes()
                != storedArtifact.plaintextBytes()) {
                throw new IllegalArgumentException(
                    "Evaluator prompt artifact binding is invalid"
                );
            }
        }

        public PublishEvaluatorPromptVersionCommand(
            EvaluatorPromptArtifactReservation reservation,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration,
            String actorId,
            Instant occurredAt,
            String idempotencyKeyHash,
            String requestFingerprint
        ) {
            this(
                reservation, storedArtifact, protection, lintIssues,
                modelBinding, modelConfiguration, runtimeConfiguration,
                null, actorId, occurredAt, idempotencyKeyHash,
                requestFingerprint
            );
        }

        public PublishEvaluatorPromptVersionCommand(
            EvaluatorPromptArtifactReservation reservation,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            String actorId,
            Instant occurredAt,
            String idempotencyKeyHash,
            String requestFingerprint
        ) {
            this(
                reservation, storedArtifact, protection, lintIssues,
                modelBinding, ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM, null, actorId,
                occurredAt, idempotencyKeyHash, requestFingerprint
            );
        }

        public PublishEvaluatorPromptVersionCommand(
            EvaluatorPromptArtifactReservation reservation,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            String actorId,
            Instant occurredAt,
            String idempotencyKeyHash,
            String requestFingerprint
        ) {
            this(
                reservation, storedArtifact, protection, lintIssues,
                modelBinding, modelConfiguration,
                RuntimeConfiguration.DEFAULT_LLM, null, actorId,
                occurredAt, idempotencyKeyHash, requestFingerprint
            );
        }
    }

    record EvaluatorPromptUpdateReplayQuery(
        UUID projectId,
        String evaluatorCode,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {

        public EvaluatorPromptUpdateReplayQuery {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
        }
    }

    record StoredEvaluatorPromptVersion(
        UUID projectId,
        String evaluatorCode,
        long definitionRevision,
        UUID evaluatorVersionId,
        int version,
        UUID baseVersionId,
        UUID sourceTemplateVersionId,
        UUID artifactId,
        StoredEvaluatorPromptArtifact storedArtifact,
        PromptProtection protection,
        PromptQualityState qualityState,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        String requestFingerprint,
        boolean current,
        boolean production,
        String createdBy,
        Instant createdAt
    ) {

        public StoredEvaluatorPromptVersion {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = validEvaluatorCode(evaluatorCode);
            positive(definitionRevision, "definitionRevision");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Stored evaluator prompt version must be positive"
                );
            }
            if ((version == 1) != (baseVersionId == null)) {
                throw new IllegalArgumentException(
                    "Only the first evaluator prompt version may omit a base"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(storedArtifact, "storedArtifact");
            Objects.requireNonNull(protection, "protection");
            Objects.requireNonNull(qualityState, "qualityState");
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            Objects.requireNonNull(modelBinding, "modelBinding");
            Objects.requireNonNull(modelConfiguration, "modelConfiguration");
            Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            hash(requestFingerprint, "requestFingerprint");
            required(createdBy, "createdBy", 255);
            Objects.requireNonNull(createdAt, "createdAt");
        }

        public StoredEvaluatorPromptVersion(
            UUID projectId,
            String evaluatorCode,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            UUID artifactId,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration,
            String requestFingerprint,
            boolean current,
            boolean production,
            String createdBy,
            Instant createdAt
        ) {
            this(
                projectId, evaluatorCode, definitionRevision,
                evaluatorVersionId, version, baseVersionId, null,
                artifactId, storedArtifact, protection, qualityState,
                lintIssues, modelBinding, modelConfiguration,
                runtimeConfiguration, requestFingerprint, current,
                production, createdBy, createdAt
            );
        }

        public StoredEvaluatorPromptVersion(
            UUID projectId,
            String evaluatorCode,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            UUID artifactId,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            String requestFingerprint,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                projectId, evaluatorCode, definitionRevision,
                evaluatorVersionId, version, baseVersionId, null,
                artifactId,
                storedArtifact, protection, qualityState, lintIssues,
                modelBinding, ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                requestFingerprint, current, current, createdBy, createdAt
            );
        }

        public StoredEvaluatorPromptVersion(
            UUID projectId,
            String evaluatorCode,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            UUID artifactId,
            StoredEvaluatorPromptArtifact storedArtifact,
            PromptProtection protection,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            String requestFingerprint,
            boolean current,
            boolean production,
            String createdBy,
            Instant createdAt
        ) {
            this(
                projectId, evaluatorCode, definitionRevision,
                evaluatorVersionId, version, baseVersionId, null,
                artifactId,
                storedArtifact, protection, qualityState, lintIssues,
                modelBinding, modelConfiguration,
                RuntimeConfiguration.DEFAULT_LLM, requestFingerprint,
                current, production, createdBy, createdAt
            );
        }

        public String promptDigest() {
            return storedArtifact.plaintextSha256();
        }

        public EvaluatorPromptArtifactCoordinate coordinate() {
            return new EvaluatorPromptArtifactCoordinate(
                projectId,
                evaluatorCode,
                artifactId
            );
        }
    }

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }

    private static String validEvaluatorCode(String value) {
        return com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.evaluatorCode(value);
    }

    private static String validFamilyCode(String value) {
        String normalized = requiredValue(value, "familyCode", 80)
            .toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,79}")) {
            throw new IllegalArgumentException("familyCode is invalid");
        }
        return normalized;
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void required(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static String requiredValue(
        String value,
        String field,
        int maximum
    ) {
        required(value, field, maximum);
        return value.trim();
    }
}
