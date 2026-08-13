package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.OwnershipKind;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistence boundary for project-scoped evaluator definition lifecycle.
 */
public interface PushEvaluatorDefinitionPort
    extends PushEvaluatorDefinitionCatalogPort {

    Flux<StoredEvaluatorDefinition> findAll(UUID projectId);

    Mono<StoredEvaluatorDefinition> find(
        UUID projectId,
        String evaluatorCode
    );

    Mono<Boolean> hasPromptDefinition(
        UUID projectId,
        String evaluatorCode
    );

    Mono<StoredEvaluatorDefinition> create(CreateDefinitionCommand command);

    Mono<StoredEvaluatorDefinition> update(UpdateDefinitionCommand command);

    Mono<StoredEvaluatorDefinition> activate(ActivateDefinitionCommand command);

    Mono<StoredEvaluatorDefinition> makeDraft(MakeDraftDefinitionCommand command);

    Mono<StoredEvaluatorDefinition> archive(ArchiveDefinitionCommand command);

    Mono<StoredEvaluatorDefinition> restore(RestoreDefinitionCommand command);

    Mono<DeletedEvaluatorDefinition> delete(DeleteDefinitionCommand command);

    Mono<Void> recordDeleteRejected(
        DeleteDefinitionCommand command,
        StoredEvaluatorDefinition definition
    );

    record StoredEvaluatorDefinition(
        UUID projectId,
        String evaluatorCode,
        String familyCode,
        OwnershipKind ownership,
        LifecycleState lifecycleState,
        LifecycleState restoreState,
        String label,
        String description,
        long definitionRevision,
        boolean everBound,
        boolean everExecuted,
        String createdBy,
        Instant createdAt,
        String updatedBy,
        Instant updatedAt,
        String archivedBy,
        Instant archivedAt,
        String archiveReason
    ) {

        public StoredEvaluatorDefinition {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            familyCode = familyCode(familyCode);
            Objects.requireNonNull(ownership, "ownership");
            Objects.requireNonNull(lifecycleState, "lifecycleState");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(description, "description");
            if (definitionRevision < 1) {
                throw new IllegalArgumentException(
                    "Definition revision must be positive"
                );
            }
            Objects.requireNonNull(createdBy, "createdBy");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(updatedBy, "updatedBy");
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (lifecycleState == LifecycleState.ARCHIVED) {
                Objects.requireNonNull(restoreState, "restoreState");
                Objects.requireNonNull(archivedBy, "archivedBy");
                Objects.requireNonNull(archivedAt, "archivedAt");
                Objects.requireNonNull(archiveReason, "archiveReason");
            }
        }

        private static String familyCode(String value) {
            String normalized = Objects.requireNonNull(value, "familyCode")
                .trim().toUpperCase(java.util.Locale.ROOT);
            if (!normalized.matches("[A-Z][A-Z0-9_]{1,79}")) {
                throw new IllegalArgumentException("Evaluator family is invalid");
            }
            return normalized;
        }
    }

    record MutationMetadata(
        UUID eventId,
        UUID correlationId,
        String actorId,
        Instant occurredAt,
        String idempotencyKeyHash,
        String requestFingerprint,
        String reason
    ) {

        public MutationMetadata {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(correlationId, "correlationId");
            Objects.requireNonNull(actorId, "actorId");
            Objects.requireNonNull(occurredAt, "occurredAt");
            Objects.requireNonNull(idempotencyKeyHash, "idempotencyKeyHash");
            Objects.requireNonNull(requestFingerprint, "requestFingerprint");
        }
    }

    record CreateDefinitionCommand(
        StoredEvaluatorDefinition definition,
        MutationMetadata metadata
    ) {

        public CreateDefinitionCommand {
            Objects.requireNonNull(definition, "definition");
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record UpdateDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        String label,
        String description,
        StoredEvaluatorDefinition virtualPackagedDefinition,
        MutationMetadata metadata
    ) {

        public UpdateDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record ArchiveDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        StoredEvaluatorDefinition virtualPackagedDefinition,
        MutationMetadata metadata
    ) {

        public ArchiveDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record ActivateDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        UUID evaluatorVersionId,
        MutationMetadata metadata
    ) {

        public ActivateDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    /**
     * Fail-closed transition used when an active packaged evaluator loses the
     * exact runtime prerequisites declared by its production template.
     */
    record MakeDraftDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        MutationMetadata metadata
    ) {

        public MakeDraftDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record RestoreDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        MutationMetadata metadata
    ) {

        public RestoreDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record DeleteDefinitionCommand(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        MutationMetadata metadata
    ) {

        public DeleteDefinitionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(metadata, "metadata");
        }
    }

    record DeletedEvaluatorDefinition(
        UUID projectId,
        String evaluatorCode,
        UUID eventId,
        Instant occurredAt
    ) {

        public DeletedEvaluatorDefinition {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }
}
