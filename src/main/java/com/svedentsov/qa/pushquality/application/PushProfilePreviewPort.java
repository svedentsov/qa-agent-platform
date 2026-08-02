package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.PreviewArtifactCoordinate;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.StoredPreviewArtifact;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable metadata and idempotency boundary for bounded preview requests. */
public interface PushProfilePreviewPort {

    Mono<PreviewReservation> reserve(StartPreviewCommand command);

    Mono<ProfilePreview> complete(CompletePreviewCommand command);

    Mono<Void> fail(FailPreviewCommand command);

    Flux<ExpiredPreviewArtifact> findExpired(
            Instant now,
            int limit
    );

    Mono<Void> markExpired(
            UUID previewId,
            Instant deletedAt
    );

    enum LifecycleStatus {
        PROCESSING,
        COMPLETED,
        FAILED,
        EXPIRED
    }

    record StartPreviewCommand(
            UUID previewId,
            UUID projectId,
            UUID draftId,
            long draftRevision,
            UUID profileFamilyId,
            PreviewMode mode,
            String catalogVersion,
            String syntheticExampleId,
            PreviewArtifactCoordinate artifactCoordinate,
            StoredPreviewArtifact artifact,
            Instant expiresAt,
            String idempotencyKeyHash,
            String requestFingerprint,
            String actorId,
            Instant requestedAt
    ) {

        public StartPreviewCommand {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (draftRevision < 1) {
                throw new IllegalArgumentException(
                        "Preview draft revision must be positive"
                );
            }
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            mode = Objects.requireNonNull(mode, "mode");
            catalogVersion = required(
                    catalogVersion,
                    "catalogVersion",
                    80
            );
            idempotencyKeyHash = hash(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                    requestFingerprint,
                    "requestFingerprint"
            );
            actorId = required(actorId, "actorId", 255);
            requestedAt = Objects.requireNonNull(
                    requestedAt,
                    "requestedAt"
            );
            if (mode == PreviewMode.PRIVATE) {
                Objects.requireNonNull(
                        artifactCoordinate,
                        "artifactCoordinate"
                );
                Objects.requireNonNull(artifact, "artifact");
                Objects.requireNonNull(expiresAt, "expiresAt");
                if (!artifactCoordinate.projectId().equals(projectId)
                        || !artifactCoordinate.draftId().equals(draftId)
                        || !artifactCoordinate.previewId().equals(previewId)
                        || syntheticExampleId != null
                        || !expiresAt.isAfter(requestedAt)) {
                    throw new IllegalArgumentException(
                            "Private preview lifecycle binding is invalid"
                    );
                }
            } else if (syntheticExampleId == null
                    || artifactCoordinate != null
                    || artifact != null
                    || expiresAt != null) {
                throw new IllegalArgumentException(
                        "Synthetic preview lifecycle binding is invalid"
                );
            }
        }
    }

    record PreviewReservation(
            UUID previewId,
            boolean created,
            LifecycleStatus status,
            ProfilePreview completedResult
    ) {

        public PreviewReservation {
            Objects.requireNonNull(previewId, "previewId");
            status = Objects.requireNonNull(status, "status");
            if (created && (status != LifecycleStatus.PROCESSING
                    || completedResult != null)) {
                throw new IllegalArgumentException(
                        "New preview reservation is invalid"
                );
            }
            if (!created && status == LifecycleStatus.COMPLETED
                    && completedResult == null) {
                throw new IllegalArgumentException(
                        "Completed preview reservation has no result"
                );
            }
        }
    }

    record CompletePreviewCommand(
            UUID previewId,
            UUID projectId,
            ProfilePreview result,
            Instant completedAt,
            Instant inputDeletedAt
    ) {

        public CompletePreviewCommand {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(projectId, "projectId");
            result = Objects.requireNonNull(result, "result");
            completedAt = Objects.requireNonNull(
                    completedAt,
                    "completedAt"
            );
            if (!result.id().equals(previewId)) {
                throw new IllegalArgumentException(
                        "Preview result id binding is invalid"
                );
            }
            if (result.mode() == PreviewMode.PRIVATE
                    && inputDeletedAt == null) {
                throw new IllegalArgumentException(
                        "Private preview completion requires input cleanup"
                );
            }
        }
    }

    record FailPreviewCommand(
            UUID previewId,
            UUID projectId,
            String failureCode,
            Instant failedAt,
            Instant inputDeletedAt
    ) {

        public FailPreviewCommand {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(projectId, "projectId");
            if (failureCode == null
                    || !failureCode.matches("[A-Z][A-Z0-9_]{1,95}")) {
                throw new IllegalArgumentException(
                        "Preview failure code is invalid"
                );
            }
            failedAt = Objects.requireNonNull(failedAt, "failedAt");
        }
    }

    record ExpiredPreviewArtifact(
            UUID previewId,
            PreviewArtifactCoordinate coordinate,
            StoredPreviewArtifact artifact,
            Instant expiresAt
    ) {

        public ExpiredPreviewArtifact {
            Objects.requireNonNull(previewId, "previewId");
            coordinate = Objects.requireNonNull(coordinate, "coordinate");
            artifact = Objects.requireNonNull(artifact, "artifact");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!coordinate.previewId().equals(previewId)) {
                throw new IllegalArgumentException(
                        "Expired preview artifact binding is invalid"
                );
            }
        }
    }

    private static String hash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value;
    }

    private static String required(
            String value,
            String name,
            int maximum
    ) {
        if (value == null || value.isBlank()
                || value.trim().length() > maximum) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }
}
