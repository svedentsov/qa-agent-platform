package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;

/** Договор серверной подготовки проверенного снимка требования для J1. */
public final class J1RequirementContextContracts {

    public static final String ARTIFACT_TYPE = "qa.context.requirement-snapshot";
    public static final String PAYLOAD_SCHEMA = "qa-context-requirement-snapshot-v1";
    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern IDEMPOTENCY_KEY =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$");

    private J1RequirementContextContracts() {
    }

    public enum SourceKind {
        APPROVED_REQUIREMENT,
        MANUAL_INPUT
    }

    /** Понятная строка выбора для карточки «Спроектировать тестирование». */
    public record ApprovedRequirementOption(
            UUID requirementId,
            String title,
            String statement,
            String type,
            String priority,
            String sourceType,
            String sourceReference,
            String approvedBy,
            Instant approvedAt,
            Instant updatedAt,
            List<AcceptanceCriterion> acceptanceCriteria,
            List<String> businessRules,
            List<String> openQuestions,
            List<String> sourceReferences,
            boolean canUse,
            String unavailableReason
    ) {
        public ApprovedRequirementOption {
            requirementId = requiredUuid(requirementId, "requirementId");
            title = text(title, "title", 500);
            statement = text(statement, "statement", 20_000);
            type = text(type, "type", 50);
            priority = text(priority, "priority", 20);
            sourceType = optionalText(sourceType, 30);
            sourceReference = optionalText(sourceReference, 1_000);
            approvedBy = text(approvedBy, "approvedBy", 255);
            approvedAt = Objects.requireNonNull(approvedAt, "approvedAt");
            updatedAt = updatedAt == null ? approvedAt : updatedAt;
            acceptanceCriteria = bounded(acceptanceCriteria, 256, "acceptanceCriteria");
            businessRules = boundedText(businessRules, 256, 4_000, "businessRules");
            openQuestions = boundedText(openQuestions, 128, 4_000, "openQuestions");
            sourceReferences = boundedText(sourceReferences, 256, 1_000, "sourceReferences");
            unavailableReason = optionalText(unavailableReason, 1_000);
            if (canUse && acceptanceCriteria.isEmpty()) {
                throw new IllegalArgumentException("usable approved requirement needs acceptance criteria");
            }
            if (canUse == !unavailableReason.isEmpty()) {
                throw new IllegalArgumentException("approved requirement availability reason is inconsistent");
            }
        }
    }

    public record ManualCriterion(String statement, boolean verifiable) {
        public ManualCriterion {
            statement = text(statement, "criterion statement", 4_000);
        }
    }

    public record ManualRequirementDraft(
            String title,
            String statement,
            List<ManualCriterion> acceptanceCriteria,
            List<String> businessRules,
            List<String> openQuestions,
            List<String> sourceReferences
    ) {
        public ManualRequirementDraft {
            title = text(title, "title", 500);
            statement = text(statement, "statement", 20_000);
            acceptanceCriteria = bounded(acceptanceCriteria, 256, "acceptanceCriteria");
            businessRules = boundedText(businessRules, 256, 4_000, "businessRules");
            openQuestions = boundedText(openQuestions, 128, 4_000, "openQuestions");
            sourceReferences = boundedText(sourceReferences, 256, 1_000, "sourceReferences");
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID artifactId,
            UUID receiptId,
            UUID evidenceId,
            AssistantScope scope,
            SourceKind sourceKind,
            UUID sourceRequirementId,
            Requirement requirement,
            String payloadJson,
            String payloadHash,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = requiredUuid(captureId, "captureId");
            runId = requiredUuid(runId, "runId");
            stepId = requiredUuid(stepId, "stepId");
            taskId = requiredUuid(taskId, "taskId");
            artifactId = requiredUuid(artifactId, "artifactId");
            receiptId = requiredUuid(receiptId, "receiptId");
            evidenceId = requiredUuid(evidenceId, "evidenceId");
            if (List.of(captureId, runId, stepId, taskId, artifactId, receiptId, evidenceId)
                    .stream().distinct().count() != 7) {
                throw new IllegalArgumentException("J1_REQUIREMENT_CAPTURE_IDS_NOT_UNIQUE");
            }
            scope = Objects.requireNonNull(scope, "scope");
            sourceKind = Objects.requireNonNull(sourceKind, "sourceKind");
            if ((sourceKind == SourceKind.APPROVED_REQUIREMENT) != (sourceRequirementId != null)) {
                throw new IllegalArgumentException("J1_REQUIREMENT_SOURCE_BINDING_INVALID");
            }
            requirement = Objects.requireNonNull(requirement, "requirement");
            payloadJson = text(payloadJson, "payloadJson", 1_048_576);
            payloadHash = hash(payloadHash, "payloadHash");
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
            if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
                throw new IllegalArgumentException("J1_REQUIREMENT_IDEMPOTENCY_KEY_INVALID");
            }
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            SourceKind sourceKind,
            UUID sourceRequirementId,
            Requirement requirement,
            String requestedBy,
            String artifactHash,
            ContextClaim contextClaim,
            Instant capturedAt,
            boolean createdNew
    ) {
        public CaptureView {
            captureId = requiredUuid(captureId, "captureId");
            workspaceId = requiredUuid(workspaceId, "workspaceId");
            sourceKind = Objects.requireNonNull(sourceKind, "sourceKind");
            if ((sourceKind == SourceKind.APPROVED_REQUIREMENT) != (sourceRequirementId != null)) {
                throw new IllegalArgumentException("J1_REQUIREMENT_SOURCE_BINDING_INVALID");
            }
            requirement = Objects.requireNonNull(requirement, "requirement");
            requestedBy = text(requestedBy, "requestedBy", 160);
            artifactHash = hash(artifactHash, "artifactHash");
            contextClaim = Objects.requireNonNull(contextClaim, "contextClaim");
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
        }
    }

    private static UUID requiredUuid(UUID value, String field) {
        UUID result = Objects.requireNonNull(value, field);
        if (result.equals(new UUID(0L, 0L))) {
            throw new IllegalArgumentException(field + " must not be nil");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maximum) {
            throw new IllegalArgumentException(field + " must contain 1.." + maximum + " characters");
        }
        return result;
    }

    private static String optionalText(String value, int maximum) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String result = value.trim();
        if (result.length() > maximum) {
            throw new IllegalArgumentException("optional text exceeds " + maximum + " characters");
        }
        return result;
    }

    private static <T> List<T> bounded(List<T> values, int maximum, String field) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " contains too many or null values");
        }
        return result;
    }

    private static List<String> boundedText(
            List<String> values,
            int maximumItems,
            int maximumLength,
            String field
    ) {
        List<String> result = bounded(values, maximumItems, field).stream()
                .map(value -> text(value, field + " item", maximumLength))
                .toList();
        if (result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException(field + " contains duplicates");
        }
        return result;
    }
}
