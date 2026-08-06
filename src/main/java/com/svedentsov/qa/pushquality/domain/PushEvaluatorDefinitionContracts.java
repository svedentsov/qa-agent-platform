package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Public contracts for project-scoped Push evaluator definition lifecycle. */
public final class PushEvaluatorDefinitionContracts {

    public static final String CONTRACT_VERSION =
            "push-evaluator-definition-lifecycle-v1";

    private PushEvaluatorDefinitionContracts() {
    }

    public enum OwnershipKind {
        PACKAGED,
        PROJECT
    }

    public enum LifecycleState {
        DRAFT,
        ACTIVE,
        ARCHIVED
    }

    public enum DefinitionActionCode {
        EDIT_METADATA,
        ACTIVATE,
        ARCHIVE,
        RESTORE,
        DELETE
    }

    public record DefinitionAction(
            DefinitionActionCode code,
            boolean allowed,
            String reasonCode
    ) {

        public DefinitionAction {
            code = Objects.requireNonNull(code, "code");
            reasonCode = machineCode(reasonCode, "reasonCode");
        }
    }

    public record DeletionBlockers(
            boolean packaged,
            boolean notDraft,
            boolean hasPromptDefinition,
            boolean everBound,
            boolean everExecuted,
            boolean usageProjectionUnavailable,
            int activeDraftCount,
            int publishedProfileCount,
            int historicalPublishedProfileCount
    ) {

        public DeletionBlockers {
            if (activeDraftCount < 0 || publishedProfileCount < 0
                    || historicalPublishedProfileCount < 0) {
                throw new IllegalArgumentException(
                        "Evaluator deletion blocker counts cannot be negative"
                );
            }
        }

        public boolean blocked() {
            return packaged || notDraft || hasPromptDefinition
                    || everBound || everExecuted
                    || usageProjectionUnavailable
                    || activeDraftCount > 0
                    || publishedProfileCount > 0
                    || historicalPublishedProfileCount > 0;
        }
    }

    public record EvaluatorDefinitionView(
            String contractVersion,
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            OwnershipKind ownership,
            LifecycleState lifecycleState,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            LifecycleState restoreState,
            String label,
            String description,
            long definitionRevision,
            String etag,
            DeletionBlockers deletionBlockers,
            List<DefinitionAction> actions,
            String createdBy,
            Instant createdAt,
            String updatedBy,
            Instant updatedAt,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            String archivedBy,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            Instant archivedAt,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            String archiveReason
    ) {

        public EvaluatorDefinitionView {
            contractVersion = required(contractVersion, "contractVersion", 100);
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorDefinitionContracts.evaluatorCode(
                    evaluatorCode
            );
            familyCode = PushEvaluatorDefinitionContracts.evaluatorCode(
                    familyCode
            );
            ownership = Objects.requireNonNull(ownership, "ownership");
            lifecycleState = Objects.requireNonNull(
                    lifecycleState,
                    "lifecycleState"
            );
            label = required(label, "label", 200);
            description = required(description, "description", 2000);
            if (definitionRevision < 1) {
                throw new IllegalArgumentException(
                        "definitionRevision must be positive"
                );
            }
            etag = required(etag, "etag", 200);
            deletionBlockers = Objects.requireNonNull(
                    deletionBlockers,
                    "deletionBlockers"
            );
            actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
            createdBy = required(createdBy, "createdBy", 255);
            Objects.requireNonNull(createdAt, "createdAt");
            updatedBy = required(updatedBy, "updatedBy", 255);
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (lifecycleState == LifecycleState.ARCHIVED) {
                Objects.requireNonNull(restoreState, "restoreState");
                archivedBy = required(archivedBy, "archivedBy", 255);
                Objects.requireNonNull(archivedAt, "archivedAt");
                archiveReason = required(
                        archiveReason,
                        "archiveReason",
                        500
                );
            } else if (restoreState != null || archivedBy != null
                    || archivedAt != null || archiveReason != null) {
                throw new IllegalArgumentException(
                        "Non-archived definition cannot expose archive metadata"
                );
            }
        }
    }

    public record EvaluatorDefinitionDeletion(
            String contractVersion,
            UUID projectId,
            String evaluatorCode,
            boolean deleted,
            UUID eventId,
            Instant occurredAt
    ) {

        public EvaluatorDefinitionDeletion {
            contractVersion = required(contractVersion, "contractVersion", 100);
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorDefinitionContracts.evaluatorCode(
                    evaluatorCode
            );
            if (!deleted) {
                throw new IllegalArgumentException(
                        "Deletion receipt must describe a completed deletion"
                );
            }
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public static String evaluatorCode(String value) {
        String normalized = required(value, "evaluatorCode", 120);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new IllegalArgumentException("Invalid evaluator code");
        }
        return normalized;
    }

    public static String required(
            String value,
            String field,
            int maxLength
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String machineCode(String value, String field) {
        String normalized = required(value, field, 100);
        if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
