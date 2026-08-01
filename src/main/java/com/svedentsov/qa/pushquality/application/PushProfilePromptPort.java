package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushProfilePromptArtifactPort.PromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.application
        .PushProfilePromptArtifactPort.StoredPromptArtifact;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL-owned lifecycle for raw prompt reservations and versions. */
public interface PushProfilePromptPort {

    Mono<StoredPromptVersion> findCurrent(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    );

    Flux<StoredPromptVersion> findCurrent(UUID projectId, UUID draftId);

    Mono<StoredPromptMaterial> findMaterial(
            UUID projectId,
            UUID promptVersionId
    );

    Mono<PublishedPromptBinding> findPublishedBinding(
            UUID projectId,
            UUID profileId,
            SemanticTaskType taskType
    );

    Mono<PromptArtifactReservation> reserve(
            ReservePromptArtifactCommand command
    );

    Mono<StoredPromptVersion> publish(
            PublishPromptVersionCommand command
    );

    Mono<Void> failReservation(
            UUID projectId,
            UUID reservationToken,
            Instant failedAt
    );

    record ReservePromptArtifactCommand(
            UUID projectId,
            UUID draftId,
            long expectedDraftRevision,
            SemanticTaskType taskType,
            String promptDigest,
            int promptBytes,
            UUID artifactId,
            UUID reservationToken,
            String actorId,
            Instant occurredAt
    ) {

        public ReservePromptArtifactCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedDraftRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected draft revision must be positive"
                );
            }
            Objects.requireNonNull(taskType, "taskType");
            requireHash(promptDigest, "promptDigest");
            if (promptBytes < 1) {
                throw new IllegalArgumentException(
                        "Prompt bytes must be positive"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(reservationToken, "reservationToken");
            requireText(actorId, "actorId");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record PromptArtifactReservation(
            UUID projectId,
            UUID draftId,
            UUID profileFamilyId,
            UUID taskProfileFamilyId,
            SemanticTaskType taskType,
            long expectedDraftRevision,
            UUID artifactId,
            UUID reservationToken,
            UUID basePromptVersionId,
            String previousPromptDigest
    ) {

        public PromptArtifactReservation {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(
                    taskProfileFamilyId,
                    "taskProfileFamilyId"
            );
            Objects.requireNonNull(taskType, "taskType");
            if (expectedDraftRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected draft revision must be positive"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(reservationToken, "reservationToken");
            if (previousPromptDigest != null) {
                requireHash(previousPromptDigest, "previousPromptDigest");
            }
        }

        public PromptArtifactCoordinate coordinate() {
            return new PromptArtifactCoordinate(
                    projectId,
                    profileFamilyId,
                    taskProfileFamilyId,
                    taskType,
                    artifactId
            );
        }
    }

    record PublishPromptVersionCommand(
            PromptArtifactReservation reservation,
            StoredPromptArtifact storedArtifact,
            PromptProtection protection,
            List<PromptLintIssue> lintIssues,
            String actorId,
            Instant occurredAt
    ) {

        public PublishPromptVersionCommand {
            Objects.requireNonNull(reservation, "reservation");
            Objects.requireNonNull(storedArtifact, "storedArtifact");
            Objects.requireNonNull(protection, "protection");
            lintIssues = List.copyOf(lintIssues);
            requireText(actorId, "actorId");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record StoredPromptVersion(
            UUID projectId,
            UUID draftId,
            UUID profileFamilyId,
            UUID taskProfileFamilyId,
            SemanticTaskType taskType,
            long draftRevision,
            UUID promptVersionId,
            int promptVersion,
            UUID basePromptVersionId,
            UUID artifactId,
            StoredPromptArtifact storedArtifact,
            PromptProtection protection,
            PromptQualityState qualityState,
            List<PromptLintIssue> lintIssues,
            String updatedBy,
            Instant updatedAt
    ) {

        public StoredPromptVersion {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(
                    taskProfileFamilyId,
                    "taskProfileFamilyId"
            );
            Objects.requireNonNull(taskType, "taskType");
            if (draftRevision < 1 || promptVersion < 1) {
                throw new IllegalArgumentException(
                        "Prompt or draft revision is invalid"
                );
            }
            Objects.requireNonNull(promptVersionId, "promptVersionId");
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(storedArtifact, "storedArtifact");
            Objects.requireNonNull(protection, "protection");
            Objects.requireNonNull(qualityState, "qualityState");
            lintIssues = List.copyOf(lintIssues);
            requireText(updatedBy, "updatedBy");
            Objects.requireNonNull(updatedAt, "updatedAt");
        }

        public String promptDigest() {
            return storedArtifact.plaintextSha256();
        }

        public PromptArtifactCoordinate coordinate() {
            return new PromptArtifactCoordinate(
                    projectId,
                    profileFamilyId,
                    taskProfileFamilyId,
                    taskType,
                    artifactId
            );
        }
    }

    record StoredPromptMaterial(
            UUID projectId,
            UUID profileFamilyId,
            UUID taskProfileFamilyId,
            SemanticTaskType taskType,
            UUID promptVersionId,
            int promptVersion,
            UUID artifactId,
            StoredPromptArtifact storedArtifact
    ) {

        public StoredPromptMaterial {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(
                    taskProfileFamilyId,
                    "taskProfileFamilyId"
            );
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(promptVersionId, "promptVersionId");
            if (promptVersion < 1) {
                throw new IllegalArgumentException(
                        "Prompt version must be positive"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(storedArtifact, "storedArtifact");
        }

        public PromptArtifactCoordinate coordinate() {
            return new PromptArtifactCoordinate(
                    projectId,
                    profileFamilyId,
                    taskProfileFamilyId,
                    taskType,
                    artifactId
            );
        }
    }

    record PublishedPromptBinding(
            UUID projectId,
            UUID profileId,
            SemanticTaskType taskType,
            PromptSource source,
            UUID promptVersionId,
            Integer promptVersion,
            String builtInVersion,
            String promptDigest
    ) {

        public PublishedPromptBinding {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileId, "profileId");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(source, "source");
            requireHash(promptDigest, "promptDigest");
            if (source == PromptSource.BUILT_IN) {
                requireText(builtInVersion, "builtInVersion");
                if (promptVersionId != null || promptVersion != null) {
                    throw new IllegalArgumentException(
                            "Built-in published binding is invalid"
                    );
                }
            } else {
                Objects.requireNonNull(promptVersionId, "promptVersionId");
                if (promptVersion == null || promptVersion < 1
                        || builtInVersion != null) {
                    throw new IllegalArgumentException(
                            "Versioned published binding is invalid"
                    );
                }
            }
        }
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 255) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }
}
