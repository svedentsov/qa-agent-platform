package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.personalization.PushPersonalizationContractPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.personalization
        .PushPersonalizationContractPolicy.*;

/**
 * Privacy-minimal contracts for online personalization experiments.
 *
 * <p>The boundary accepts only project-scoped pseudonymous subject hashes,
 * immutable evaluated content references and bounded categorical/numeric
 * features. Raw recipient identifiers and message content are forbidden.</p>
 */
public final class PushPersonalizationContracts {

    public static final String CONTEXT_SCHEMA_VERSION =
            "push-user-context-v1";
    public static final String ACTION_SCHEMA_VERSION =
            "push-personalization-action-v1";
    public static final String EXPERIMENT_SCHEMA_VERSION =
            "push-personalization-experiment-v1";
    public static final String RELEVANCE_VERSION =
            "push-user-message-relevance-v1";
    public static final String SHUFFLE_TEST_VERSION =
            "push-personalization-shuffle-v1";
    public static final String DECISION_VERSION =
            "push-personalization-decision-v1";
    public static final String LIFT_VERSION =
            "push-incremental-lift-v1";
    public static final String OFFLINE_POLICY_VERSION =
            "push-offline-policy-evaluation-v1";
    public static final String BANDIT_POLICY_SCHEMA_VERSION =
            "push-contextual-bandit-policy-v1";
    public static final String NO_SEND_ACTION_REF = "NO_SEND";
    public static final int ALLOCATION_TOTAL_BASIS_POINTS = 10_000;

    private PushPersonalizationContracts() {
    }

    public enum RelevanceStatus {
        ELIGIBLE,
        INELIGIBLE,
        NOT_EVALUATED
    }

    public enum PolicyKind {
        RANDOMIZED_EXPERIMENT,
        CONTEXTUAL_BANDIT
    }

    public enum SendEventType {
        DISPATCHED,
        DELIVERED,
        FAILED,
        BOUNCED
    }

    public enum OutcomeType {
        OPEN,
        CLICK,
        CONVERSION,
        REVENUE,
        UNSUBSCRIBE,
        RETENTION
    }

    public enum ReportStatus {
        READY,
        INSUFFICIENT_DATA,
        NO_CONTROL,
        NO_OVERLAP,
        NOT_RANDOMIZED
    }

    public enum BanditReadinessStatus {
        NOT_READY,
        READY,
        ACTIVE
    }

    public record UserContextPayload(
            String schemaVersion,
            String locale,
            List<String> segmentCodes,
            List<String> interestCodes,
            List<String> recentEventCodes,
            List<String> eligibilityCodes,
            Map<String, BigDecimal> numericFeatures,
            boolean marketingSuppressed
    ) {

        public UserContextPayload {
            if (!CONTEXT_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported user context schema version"
                );
            }
            locale = nullableLanguageTag(locale);
            segmentCodes = codes(segmentCodes, 64, "segmentCodes");
            interestCodes = codes(interestCodes, 128, "interestCodes");
            recentEventCodes = codes(
                    recentEventCodes,
                    128,
                    "recentEventCodes"
            );
            eligibilityCodes = codes(
                    eligibilityCodes,
                    64,
                    "eligibilityCodes"
            );
            numericFeatures = PushPersonalizationContractPolicy.numericFeatures(
                    numericFeatures,
                    64,
                    "numericFeatures"
            );
        }

        @JsonIgnore
        public boolean hasRelevanceSignal() {
            return locale != null
                    || !segmentCodes.isEmpty()
                    || !interestCodes.isEmpty()
                    || !recentEventCodes.isEmpty()
                    || !eligibilityCodes.isEmpty();
        }
    }

    public record PublishUserContextCommand(
            UUID contextId,
            UUID projectId,
            String subjectKeyHash,
            UserContextPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt,
            Instant expiresAt
    ) {

        public PublishUserContextCommand {
            Objects.requireNonNull(contextId, "contextId");
            Objects.requireNonNull(projectId, "projectId");
            subjectKeyHash = hash(subjectKeyHash, "subjectKeyHash");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!createdAt.isBefore(expiresAt)) {
                throw new IllegalArgumentException(
                        "User context expiry must be after creation"
                );
            }
        }
    }

    public record UserContextSnapshot(
            UUID id,
            UUID projectId,
            int version,
            String subjectKeyHash,
            UserContextPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt,
            Instant expiresAt
    ) {

        public UserContextSnapshot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            positive(version, "version");
            subjectKeyHash = hash(subjectKeyHash, "subjectKeyHash");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!createdAt.isBefore(expiresAt)) {
                throw new IllegalArgumentException(
                        "User context expiry must be after creation"
                );
            }
        }

        public boolean effectiveAt(Instant at) {
            Instant value = Objects.requireNonNull(at, "at");
            return !value.isBefore(createdAt) && value.isBefore(expiresAt);
        }

        @Override
        public String toString() {
            return "UserContextSnapshot[id=" + id
                    + ", projectId=" + projectId
                    + ", version=" + version
                    + ", subjectKeyHash="
                    + subjectKeyHash.substring(0, 12)
                    + "…, payloadHash="
                    + payloadHash.substring(0, 12)
                    + "…, expiresAt=" + expiresAt + ']';
        }
    }

    public record UserContextSummary(
            UUID id,
            int version,
            String subjectKeyHash,
            String payloadHash,
            boolean marketingSuppressed,
            Instant createdAt,
            Instant expiresAt
    ) {

        public UserContextSummary {
            Objects.requireNonNull(id, "id");
            positive(version, "version");
            subjectKeyHash = hash(subjectKeyHash, "subjectKeyHash");
            payloadHash = hash(payloadHash, "payloadHash");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    public record ActionMetadata(
            String schemaVersion,
            String locale,
            List<String> topicCodes,
            List<String> audienceCodes,
            List<String> requiredEligibilityCodes,
            Map<String, BigDecimal> numericContextWeights
    ) {

        public ActionMetadata {
            if (!ACTION_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported personalization action schema version"
                );
            }
            locale = nullableLanguageTag(locale);
            topicCodes = codes(topicCodes, 64, "topicCodes");
            audienceCodes = codes(
                    audienceCodes,
                    64,
                    "audienceCodes"
            );
            requiredEligibilityCodes = codes(
                    requiredEligibilityCodes,
                    64,
                    "requiredEligibilityCodes"
            );
            numericContextWeights = numericFeatures(
                    numericContextWeights,
                    64,
                    "numericContextWeights"
            );
        }
    }

    public record RegisterActionCommand(
            UUID actionId,
            UUID projectId,
            String actionRef,
            UUID rowEvaluationId,
            ActionMetadata metadata,
            String metadataHash,
            String createdBy,
            Instant createdAt
    ) {

        public RegisterActionCommand {
            Objects.requireNonNull(actionId, "actionId");
            Objects.requireNonNull(projectId, "projectId");
            actionRef = reference(actionRef, "actionRef");
            if (NO_SEND_ACTION_REF.equalsIgnoreCase(actionRef)) {
                throw new IllegalArgumentException(
                        "NO_SEND is reserved"
                );
            }
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            metadata = Objects.requireNonNull(metadata, "metadata");
            metadataHash = hash(metadataHash, "metadataHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record PersonalizationAction(
            UUID id,
            UUID projectId,
            int version,
            String actionRef,
            UUID rowEvaluationId,
            String contentHash,
            ActionMetadata metadata,
            String metadataHash,
            String createdBy,
            Instant createdAt
    ) {

        public PersonalizationAction {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            positive(version, "version");
            actionRef = reference(actionRef, "actionRef");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            contentHash = hash(contentHash, "contentHash");
            metadata = Objects.requireNonNull(metadata, "metadata");
            metadataHash = hash(metadataHash, "metadataHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record PersonalizationActionSummary(
            UUID id,
            int version,
            String actionRef,
            UUID rowEvaluationId,
            String contentHash,
            String metadataHash,
            Instant createdAt
    ) {

        public PersonalizationActionSummary {
            Objects.requireNonNull(id, "id");
            positive(version, "version");
            actionRef = reference(actionRef, "actionRef");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            contentHash = hash(contentHash, "contentHash");
            metadataHash = hash(metadataHash, "metadataHash");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record ExperimentArm(
            String armCode,
            UUID actionId,
            boolean noSend,
            int allocationBasisPoints
    ) {

        public ExperimentArm {
            armCode = code(armCode, "armCode");
            if (noSend == (actionId != null)) {
                throw new IllegalArgumentException(
                        "Experiment arm must select exactly one of "
                                + "actionId or noSend"
                );
            }
            if (allocationBasisPoints < 1
                    || allocationBasisPoints
                    >= ALLOCATION_TOTAL_BASIS_POINTS) {
                throw new IllegalArgumentException(
                        "allocationBasisPoints is invalid"
                );
            }
        }

        @JsonIgnore
        public String selectedActionRef(
                Map<UUID, PersonalizationAction> actions
        ) {
            if (noSend) {
                return NO_SEND_ACTION_REF;
            }
            PersonalizationAction action = actions.get(actionId);
            if (action == null) {
                throw new IllegalArgumentException(
                        "Experiment references unknown action"
                );
            }
            return action.actionRef();
        }
    }

    public record ExperimentPayload(
            String schemaVersion,
            String experimentCode,
            String name,
            OutcomeType primaryOutcome,
            int minimumRelevanceScore,
            Instant startsAt,
            Instant endsAt,
            List<ExperimentArm> arms
    ) {

        public ExperimentPayload {
            if (!EXPERIMENT_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported experiment schema version"
                );
            }
            experimentCode = code(
                    experimentCode,
                    "experimentCode"
            );
            name = text(name, "name", 160);
            primaryOutcome = Objects.requireNonNull(
                    primaryOutcome,
                    "primaryOutcome"
            );
            if (minimumRelevanceScore < 0
                    || minimumRelevanceScore > 100) {
                throw new IllegalArgumentException(
                        "minimumRelevanceScore is invalid"
                );
            }
            startsAt = Objects.requireNonNull(startsAt, "startsAt");
            endsAt = Objects.requireNonNull(endsAt, "endsAt");
            if (!startsAt.isBefore(endsAt)) {
                throw new IllegalArgumentException(
                        "Experiment window is invalid"
                );
            }
            arms = bounded(arms, 16, "arms");
            if (arms.size() < 2) {
                throw new IllegalArgumentException(
                        "Experiment requires at least two arms"
                );
            }
            unique(arms, ExperimentArm::armCode, "armCode");
            uniqueNonNull(
                    arms,
                    ExperimentArm::actionId,
                    "actionId"
            );
            long allocation = arms.stream()
                    .mapToLong(ExperimentArm::allocationBasisPoints)
                    .sum();
            if (allocation != ALLOCATION_TOTAL_BASIS_POINTS) {
                throw new IllegalArgumentException(
                        "Experiment allocation must total 10000 basis points"
                );
            }
            if (arms.stream().filter(ExperimentArm::noSend).count() != 1) {
                throw new IllegalArgumentException(
                        "Experiment requires exactly one no-send holdout"
                );
            }
        }
    }

    public record PublishExperimentCommand(
            UUID experimentId,
            UUID projectId,
            ExperimentPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt
    ) {

        public PublishExperimentCommand {
            Objects.requireNonNull(experimentId, "experimentId");
            Objects.requireNonNull(projectId, "projectId");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record Experiment(
            UUID id,
            UUID projectId,
            int version,
            ExperimentPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt
    ) {

        public Experiment {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            positive(version, "version");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public boolean effectiveAt(Instant at) {
            Instant value = Objects.requireNonNull(at, "at");
            return !value.isBefore(payload.startsAt())
                    && value.isBefore(payload.endsAt());
        }
    }

    public record ExperimentSummary(
            UUID id,
            int version,
            String experimentCode,
            String name,
            OutcomeType primaryOutcome,
            Instant startsAt,
            Instant endsAt,
            String payloadHash,
            Instant createdAt
    ) {

        public ExperimentSummary {
            Objects.requireNonNull(id, "id");
            positive(version, "version");
            experimentCode = code(
                    experimentCode,
                    "experimentCode"
            );
            name = text(name, "name", 160);
            Objects.requireNonNull(primaryOutcome, "primaryOutcome");
            Objects.requireNonNull(startsAt, "startsAt");
            Objects.requireNonNull(endsAt, "endsAt");
            payloadHash = hash(payloadHash, "payloadHash");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record RelevanceAssessment(
            String version,
            RelevanceStatus status,
            int score,
            List<String> reasonCodes,
            int matchedTopicCount,
            int matchedAudienceCount,
            int matchedEligibilityCount
    ) {

        public RelevanceAssessment {
            if (!RELEVANCE_VERSION.equals(version)) {
                throw new IllegalArgumentException(
                        "Unsupported relevance version"
                );
            }
            status = Objects.requireNonNull(status, "status");
            if (score < 0 || score > 100
                    || matchedTopicCount < 0
                    || matchedAudienceCount < 0
                    || matchedEligibilityCount < 0) {
                throw new IllegalArgumentException(
                        "Relevance metrics are invalid"
                );
            }
            reasonCodes = codes(reasonCodes, 16, "reasonCodes");
            if (status == RelevanceStatus.ELIGIBLE
                    && reasonCodes.contains("MARKETING_SUPPRESSED")) {
                throw new IllegalArgumentException(
                        "Suppressed context cannot be eligible"
                );
            }
        }
    }

    public record DecisionAction(
            String armCode,
            UUID actionId,
            String actionRef,
            boolean noSend,
            boolean eligible,
            RelevanceAssessment relevance,
            BigDecimal selectionPropensity
    ) {

        public DecisionAction {
            armCode = code(armCode, "armCode");
            if (noSend == (actionId != null)) {
                throw new IllegalArgumentException(
                        "Decision action identity is invalid"
                );
            }
            actionRef = noSend
                    ? requireNoSend(actionRef)
                    : reference(actionRef, "actionRef");
            relevance = Objects.requireNonNull(relevance, "relevance");
            selectionPropensity = probability(
                    selectionPropensity,
                    "selectionPropensity",
                    true
            );
            if (!eligible && selectionPropensity.signum() != 0) {
                throw new IllegalArgumentException(
                        "Ineligible action must have zero propensity"
                );
            }
            if (eligible && selectionPropensity.signum() == 0) {
                throw new IllegalArgumentException(
                        "Eligible action must have positive propensity"
                );
            }
        }
    }

    public record ShuffleDiagnostic(
            String version,
            int eligibleSendActionCount,
            int selectedRank,
            BigDecimal selectedScorePercentile
    ) {

        public ShuffleDiagnostic {
            if (!SHUFFLE_TEST_VERSION.equals(version)) {
                throw new IllegalArgumentException(
                        "Unsupported shuffle diagnostic version"
                );
            }
            if (eligibleSendActionCount < 0
                    || selectedRank < 0
                    || selectedRank > eligibleSendActionCount) {
                throw new IllegalArgumentException(
                        "Shuffle diagnostic counts are invalid"
                );
            }
            selectedScorePercentile = probability(
                    selectedScorePercentile,
                    "selectedScorePercentile",
                    true
            );
        }
    }

    public record PersonalizationDecision(
            UUID id,
            UUID projectId,
            UUID contextSnapshotId,
            UUID experimentId,
            UUID selectedActionId,
            String selectedActionRef,
            String selectedArmCode,
            boolean noSend,
            BigDecimal selectionPropensity,
            PolicyKind policyKind,
            String policyVersion,
            List<DecisionAction> actions,
            ShuffleDiagnostic shuffleDiagnostic,
            String idempotencyKeyHash,
            Instant decidedAt
    ) {

        public PersonalizationDecision {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(
                    contextSnapshotId,
                    "contextSnapshotId"
            );
            Objects.requireNonNull(experimentId, "experimentId");
            if (noSend == (selectedActionId != null)) {
                throw new IllegalArgumentException(
                        "Decision selection identity is invalid"
                );
            }
            selectedActionRef = noSend
                    ? requireNoSend(selectedActionRef)
                    : reference(selectedActionRef, "selectedActionRef");
            selectedArmCode = code(
                    selectedArmCode,
                    "selectedArmCode"
            );
            selectionPropensity = probability(
                    selectionPropensity,
                    "selectionPropensity",
                    false
            );
            policyKind = Objects.requireNonNull(
                    policyKind,
                    "policyKind"
            );
            policyVersion = text(
                    policyVersion,
                    "policyVersion",
                    160
            );
            actions = bounded(actions, 16, "actions");
            if (actions.isEmpty()) {
                throw new IllegalArgumentException(
                        "Decision requires logged eligible actions"
                );
            }
            unique(actions, DecisionAction::armCode, "decision armCode");
            String exactSelectedArmCode = selectedArmCode;
            String exactSelectedActionRef = selectedActionRef;
            long selected = actions.stream()
                    .filter(action -> action.armCode().equals(
                            exactSelectedArmCode
                    ))
                    .filter(DecisionAction::eligible)
                    .filter(action -> action.actionRef().equals(
                            exactSelectedActionRef
                    ))
                    .count();
            if (selected != 1) {
                throw new IllegalArgumentException(
                        "Selected action must match one eligible action"
                );
            }
            BigDecimal propensitySum = actions.stream()
                    .map(DecisionAction::selectionPropensity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (propensitySum.subtract(BigDecimal.ONE).abs()
                    .compareTo(new BigDecimal("0.000001")) > 0) {
                throw new IllegalArgumentException(
                        "Decision propensities must total one"
                );
            }
            shuffleDiagnostic = Objects.requireNonNull(
                    shuffleDiagnostic,
                    "shuffleDiagnostic"
            );
            idempotencyKeyHash = hash(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            decidedAt = Objects.requireNonNull(decidedAt, "decidedAt");
        }

        @Override
        public String toString() {
            return "PersonalizationDecision[id=" + id
                    + ", projectId=" + projectId
                    + ", experimentId=" + experimentId
                    + ", selectedActionRef=" + selectedActionRef
                    + ", noSend=" + noSend
                    + ", policyKind=" + policyKind
                    + ", decidedAt=" + decidedAt + ']';
        }
    }

    public record RecordSendEventCommand(
            UUID eventId,
            UUID projectId,
            UUID decisionId,
            SendEventType eventType,
            String providerReferenceHash,
            String idempotencyKeyHash,
            long operationGeneration,
            String requestFingerprint,
            Instant occurredAt,
            Instant recordedAt
    ) {

        public RecordSendEventCommand(
                UUID eventId,
                UUID projectId,
                UUID decisionId,
                SendEventType eventType,
                String providerReferenceHash,
                String idempotencyKeyHash,
                Instant occurredAt,
                Instant recordedAt
        ) {
            this(
                    eventId,
                    projectId,
                    decisionId,
                    eventType,
                    providerReferenceHash,
                    idempotencyKeyHash,
                    0L,
                    PushOperationContracts.framedFingerprint(
                            "push-personalization-send-v1",
                            projectId.toString(),
                            decisionId.toString(),
                            eventType.name(),
                            Objects.toString(providerReferenceHash, ""),
                            occurredAt.toString()
                    ),
                    occurredAt,
                    recordedAt
            );
        }

        public RecordSendEventCommand {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(decisionId, "decisionId");
            eventType = Objects.requireNonNull(eventType, "eventType");
            providerReferenceHash = nullableHash(
                    providerReferenceHash,
                    "providerReferenceHash"
            );
            idempotencyKeyHash = hash(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            generation(operationGeneration);
            requestFingerprint = hash(
                    requestFingerprint,
                    "requestFingerprint"
            );
            occurredAt = Objects.requireNonNull(
                    occurredAt,
                    "occurredAt"
            );
            recordedAt = Objects.requireNonNull(
                    recordedAt,
                    "recordedAt"
            );
            if (occurredAt.isAfter(recordedAt.plusSeconds(300))) {
                throw new IllegalArgumentException(
                        "Send event is too far in the future"
                );
            }
        }
    }

    public record SendEvent(
            UUID id,
            UUID projectId,
            UUID decisionId,
            SendEventType eventType,
            String providerReferenceHash,
            Instant occurredAt,
            Instant recordedAt
    ) {

        public SendEvent {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(decisionId, "decisionId");
            eventType = Objects.requireNonNull(eventType, "eventType");
            providerReferenceHash = nullableHash(
                    providerReferenceHash,
                    "providerReferenceHash"
            );
            occurredAt = Objects.requireNonNull(
                    occurredAt,
                    "occurredAt"
            );
            recordedAt = Objects.requireNonNull(
                    recordedAt,
                    "recordedAt"
            );
        }
    }

    public record RecordOutcomeCommand(
            UUID outcomeId,
            UUID projectId,
            UUID decisionId,
            UUID sendEventId,
            OutcomeType outcomeType,
            BigDecimal value,
            String idempotencyKeyHash,
            long operationGeneration,
            String requestFingerprint,
            Instant occurredAt,
            Instant recordedAt
    ) {

        public RecordOutcomeCommand(
                UUID outcomeId,
                UUID projectId,
                UUID decisionId,
                UUID sendEventId,
                OutcomeType outcomeType,
                BigDecimal value,
                String idempotencyKeyHash,
                Instant occurredAt,
                Instant recordedAt
        ) {
            this(
                    outcomeId,
                    projectId,
                    decisionId,
                    sendEventId,
                    outcomeType,
                    value,
                    idempotencyKeyHash,
                    0L,
                    PushOperationContracts.framedFingerprint(
                            "push-personalization-outcome-v1",
                            projectId.toString(),
                            decisionId.toString(),
                            Objects.toString(sendEventId, ""),
                            outcomeType.name(),
                            value == null
                                    ? "1"
                                    : value.stripTrailingZeros()
                                            .toPlainString(),
                            occurredAt.toString()
                    ),
                    occurredAt,
                    recordedAt
            );
        }

        public RecordOutcomeCommand {
            Objects.requireNonNull(outcomeId, "outcomeId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(decisionId, "decisionId");
            outcomeType = Objects.requireNonNull(
                    outcomeType,
                    "outcomeType"
            );
            value = outcomeValue(outcomeType, value);
            idempotencyKeyHash = hash(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            generation(operationGeneration);
            requestFingerprint = hash(
                    requestFingerprint,
                    "requestFingerprint"
            );
            occurredAt = Objects.requireNonNull(
                    occurredAt,
                    "occurredAt"
            );
            recordedAt = Objects.requireNonNull(
                    recordedAt,
                    "recordedAt"
            );
            if (occurredAt.isAfter(recordedAt.plusSeconds(300))) {
                throw new IllegalArgumentException(
                        "Outcome is too far in the future"
                );
            }
        }
    }

    public record OutcomeEvent(
            UUID id,
            UUID projectId,
            UUID decisionId,
            UUID sendEventId,
            OutcomeType outcomeType,
            BigDecimal value,
            Instant occurredAt,
            Instant recordedAt
    ) {

        public OutcomeEvent {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(decisionId, "decisionId");
            outcomeType = Objects.requireNonNull(
                    outcomeType,
                    "outcomeType"
            );
            value = outcomeValue(outcomeType, value);
            occurredAt = Objects.requireNonNull(
                    occurredAt,
                    "occurredAt"
            );
            recordedAt = Objects.requireNonNull(
                    recordedAt,
                    "recordedAt"
            );
        }
    }

    public record ShuffleTestReport(
            String version,
            ReportStatus status,
            int sampleSize,
            int permutations,
            BigDecimal observedMean,
            BigDecimal shuffledMean,
            BigDecimal meanDifference,
            BigDecimal pValue,
            List<String> reasonCodes,
            Instant generatedAt
    ) {

        public ShuffleTestReport {
            if (!SHUFFLE_TEST_VERSION.equals(version)) {
                throw new IllegalArgumentException(
                        "Unsupported shuffle test version"
                );
            }
            status = Objects.requireNonNull(status, "status");
            nonNegative(sampleSize, "sampleSize");
            nonNegative(permutations, "permutations");
            observedMean = decimalOrNull(observedMean, "observedMean");
            shuffledMean = decimalOrNull(shuffledMean, "shuffledMean");
            meanDifference = decimalOrNull(
                    meanDifference,
                    "meanDifference"
            );
            pValue = probability(pValue, "pValue", true);
            reasonCodes = codes(reasonCodes, 16, "reasonCodes");
            generatedAt = Objects.requireNonNull(
                    generatedAt,
                    "generatedAt"
            );
        }
    }

    public record ArmLift(
            String armCode,
            String actionRef,
            boolean noSend,
            long assignedCount,
            long observedCount,
            BigDecimal meanOutcome,
            BigDecimal incrementalLift,
            BigDecimal standardError,
            BigDecimal confidenceLower,
            BigDecimal confidenceUpper
    ) {

        public ArmLift {
            armCode = code(armCode, "armCode");
            actionRef = noSend
                    ? requireNoSend(actionRef)
                    : reference(actionRef, "actionRef");
            nonNegative(assignedCount, "assignedCount");
            nonNegative(observedCount, "observedCount");
            meanOutcome = decimalOrNull(meanOutcome, "meanOutcome");
            incrementalLift = decimalOrNull(
                    incrementalLift,
                    "incrementalLift"
            );
            standardError = nonNegativeDecimalOrNull(
                    standardError,
                    "standardError"
            );
            confidenceLower = decimalOrNull(
                    confidenceLower,
                    "confidenceLower"
            );
            confidenceUpper = decimalOrNull(
                    confidenceUpper,
                    "confidenceUpper"
            );
        }
    }

    public record IncrementalLiftReport(
            String version,
            ReportStatus status,
            UUID experimentId,
            OutcomeType outcomeType,
            String controlArmCode,
            List<ArmLift> arms,
            List<String> reasonCodes,
            Instant generatedAt
    ) {

        public IncrementalLiftReport {
            if (!LIFT_VERSION.equals(version)) {
                throw new IllegalArgumentException(
                        "Unsupported lift report version"
                );
            }
            status = Objects.requireNonNull(status, "status");
            Objects.requireNonNull(experimentId, "experimentId");
            outcomeType = Objects.requireNonNull(
                    outcomeType,
                    "outcomeType"
            );
            controlArmCode = nullableCode(
                    controlArmCode,
                    "controlArmCode"
            );
            arms = bounded(arms, 16, "arms");
            unique(arms, ArmLift::armCode, "lift armCode");
            reasonCodes = codes(reasonCodes, 16, "reasonCodes");
            generatedAt = Objects.requireNonNull(
                    generatedAt,
                    "generatedAt"
            );
        }
    }

    public record TargetPolicyWeight(
            String actionRef,
            BigDecimal probability
    ) {

        public TargetPolicyWeight {
            actionRef = NO_SEND_ACTION_REF.equals(actionRef)
                    ? NO_SEND_ACTION_REF
                    : reference(actionRef, "actionRef");
            probability = PushPersonalizationContractPolicy.probability(
                    probability,
                    "probability",
                    true
            );
        }
    }

    public record OfflinePolicyEvaluationRequest(
            UUID experimentId,
            OutcomeType outcomeType,
            String targetPolicyVersion,
            List<TargetPolicyWeight> targetPolicy,
            BigDecimal maximumImportanceWeight
    ) {

        public OfflinePolicyEvaluationRequest {
            Objects.requireNonNull(experimentId, "experimentId");
            outcomeType = Objects.requireNonNull(
                    outcomeType,
                    "outcomeType"
            );
            targetPolicyVersion = text(
                    targetPolicyVersion,
                    "targetPolicyVersion",
                    160
            );
            targetPolicy = bounded(
                    targetPolicy,
                    16,
                    "targetPolicy"
            );
            if (targetPolicy.isEmpty()) {
                throw new IllegalArgumentException(
                        "targetPolicy must not be empty"
                );
            }
            unique(
                    targetPolicy,
                    TargetPolicyWeight::actionRef,
                    "target policy actionRef"
            );
            BigDecimal total = targetPolicy.stream()
                    .map(TargetPolicyWeight::probability)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (total.subtract(BigDecimal.ONE).abs()
                    .compareTo(new BigDecimal("0.000001")) > 0) {
                throw new IllegalArgumentException(
                        "Target policy probabilities must total one"
                );
            }
            maximumImportanceWeight = boundedDecimal(
                    maximumImportanceWeight,
                    new BigDecimal("1"),
                    new BigDecimal("100"),
                    "maximumImportanceWeight"
            );
        }
    }

    public record OfflinePolicyEvaluationReport(
            String version,
            ReportStatus status,
            UUID experimentId,
            OutcomeType outcomeType,
            String targetPolicyVersion,
            long sampleSize,
            long supportedSampleSize,
            long matchedSampleSize,
            BigDecimal supportCoverage,
            BigDecimal outcomeCoverage,
            BigDecimal ipsEstimate,
            BigDecimal snipsEstimate,
            BigDecimal effectiveSampleSize,
            BigDecimal maximumObservedWeight,
            BigDecimal clippedWeightFraction,
            List<String> reasonCodes,
            Instant generatedAt
    ) {

        public OfflinePolicyEvaluationReport {
            if (!OFFLINE_POLICY_VERSION.equals(version)) {
                throw new IllegalArgumentException(
                        "Unsupported offline policy report version"
                );
            }
            status = Objects.requireNonNull(status, "status");
            Objects.requireNonNull(experimentId, "experimentId");
            outcomeType = Objects.requireNonNull(
                    outcomeType,
                    "outcomeType"
            );
            targetPolicyVersion = text(
                    targetPolicyVersion,
                    "targetPolicyVersion",
                    160
            );
            nonNegative(sampleSize, "sampleSize");
            nonNegative(supportedSampleSize, "supportedSampleSize");
            nonNegative(matchedSampleSize, "matchedSampleSize");
            supportCoverage = probability(
                    supportCoverage,
                    "supportCoverage",
                    true
            );
            outcomeCoverage = probability(
                    outcomeCoverage,
                    "outcomeCoverage",
                    true
            );
            ipsEstimate = decimalOrNull(ipsEstimate, "ipsEstimate");
            snipsEstimate = decimalOrNull(
                    snipsEstimate,
                    "snipsEstimate"
            );
            effectiveSampleSize = nonNegativeDecimalOrNull(
                    effectiveSampleSize,
                    "effectiveSampleSize"
            );
            maximumObservedWeight = nonNegativeDecimalOrNull(
                    maximumObservedWeight,
                    "maximumObservedWeight"
            );
            clippedWeightFraction = probability(
                    clippedWeightFraction,
                    "clippedWeightFraction",
                    true
            );
            reasonCodes = codes(reasonCodes, 16, "reasonCodes");
            generatedAt = Objects.requireNonNull(
                    generatedAt,
                    "generatedAt"
            );
        }
    }

    public record BanditReadiness(
            BanditReadinessStatus status,
            UUID experimentId,
            long decisionCount,
            long minimumActionDecisionCount,
            BigDecimal outcomeCoverage,
            BigDecimal minimumLoggedPropensity,
            BigDecimal effectiveSampleSize,
            List<String> blockerCodes,
            Instant evaluatedAt
    ) {

        public BanditReadiness {
            status = Objects.requireNonNull(status, "status");
            Objects.requireNonNull(experimentId, "experimentId");
            nonNegative(decisionCount, "decisionCount");
            nonNegative(
                    minimumActionDecisionCount,
                    "minimumActionDecisionCount"
            );
            outcomeCoverage = probability(
                    outcomeCoverage,
                    "outcomeCoverage",
                    true
            );
            minimumLoggedPropensity = probability(
                    minimumLoggedPropensity,
                    "minimumLoggedPropensity",
                    true
            );
            effectiveSampleSize = nonNegativeDecimalOrNull(
                    effectiveSampleSize,
                    "effectiveSampleSize"
            );
            blockerCodes = codes(
                    blockerCodes,
                    16,
                    "blockerCodes"
            );
            evaluatedAt = Objects.requireNonNull(
                    evaluatedAt,
                    "evaluatedAt"
            );
            if (status != BanditReadinessStatus.NOT_READY
                    && !blockerCodes.isEmpty()) {
                throw new IllegalArgumentException(
                        "Ready bandit state cannot contain blockers"
                );
            }
        }
    }

    public record BanditActionModel(
            UUID actionId,
            BigDecimal intercept,
            Map<String, BigDecimal> featureWeights,
            BigDecimal uncertainty
    ) {

        public BanditActionModel {
            Objects.requireNonNull(actionId, "actionId");
            intercept = boundedDecimal(
                    intercept,
                    new BigDecimal("-1000"),
                    new BigDecimal("1000"),
                    "intercept"
            );
            featureWeights = numericFeatures(
                    featureWeights,
                    64,
                    "featureWeights"
            );
            uncertainty = boundedDecimal(
                    uncertainty,
                    BigDecimal.ZERO,
                    new BigDecimal("1000"),
                    "uncertainty"
            );
        }
    }

    public record BanditPolicyPayload(
            String schemaVersion,
            String policyVersion,
            BigDecimal explorationAlpha,
            BigDecimal temperature,
            BigDecimal minimumActionProbability,
            List<BanditActionModel> actionModels
    ) {

        public BanditPolicyPayload {
            if (!BANDIT_POLICY_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported bandit policy schema version"
                );
            }
            policyVersion = text(
                    policyVersion,
                    "policyVersion",
                    160
            );
            explorationAlpha = boundedDecimal(
                    explorationAlpha,
                    BigDecimal.ZERO,
                    new BigDecimal("10"),
                    "explorationAlpha"
            );
            temperature = boundedDecimal(
                    temperature,
                    new BigDecimal("0.01"),
                    new BigDecimal("100"),
                    "temperature"
            );
            minimumActionProbability = boundedDecimal(
                    minimumActionProbability,
                    new BigDecimal("0.001"),
                    new BigDecimal("0.20"),
                    "minimumActionProbability"
            );
            actionModels = bounded(
                    actionModels,
                    15,
                    "actionModels"
            );
            if (actionModels.isEmpty()) {
                throw new IllegalArgumentException(
                        "Bandit policy requires action models"
                );
            }
            unique(
                    actionModels,
                    model -> model.actionId().toString(),
                    "bandit actionId"
            );
            if (minimumActionProbability
                    .multiply(BigDecimal.valueOf(
                            actionModels.size() + 1L
                    ))
                    .compareTo(BigDecimal.ONE) >= 0) {
                throw new IllegalArgumentException(
                        "Minimum probabilities leave no allocation mass"
                );
            }
        }
    }

    public record PublishBanditPolicyCommand(
            UUID policyId,
            UUID projectId,
            UUID experimentId,
            BanditPolicyPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt
    ) {

        public PublishBanditPolicyCommand {
            Objects.requireNonNull(policyId, "policyId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(experimentId, "experimentId");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record BanditPolicy(
            UUID id,
            UUID projectId,
            UUID experimentId,
            int version,
            BanditPolicyPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt
    ) {

        public BanditPolicy {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(experimentId, "experimentId");
            positive(version, "version");
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record RelevanceObservation(
            UserContextPayload context,
            ActionMetadata action,
            boolean selected
    ) {

        public RelevanceObservation {
            context = Objects.requireNonNull(context, "context");
            action = Objects.requireNonNull(action, "action");
        }
    }

    public record OutcomeSample(
            String armCode,
            String actionRef,
            boolean noSend,
            BigDecimal loggedPropensity,
            BigDecimal outcomeValue
    ) {

        public OutcomeSample {
            armCode = code(armCode, "armCode");
            actionRef = noSend
                    ? requireNoSend(actionRef)
                    : reference(actionRef, "actionRef");
            loggedPropensity = probability(
                    loggedPropensity,
                    "loggedPropensity",
                    false
            );
            outcomeValue = nonNegativeDecimalOrNull(
                    outcomeValue,
                    "outcomeValue"
            );
        }
    }

    public record ArmOutcomeAggregate(
            String armCode,
            String actionRef,
            boolean noSend,
            long assignedCount,
            long observedCount,
            BigDecimal outcomeSum,
            BigDecimal outcomeSquareSum
    ) {

        public ArmOutcomeAggregate {
            armCode = code(armCode, "armCode");
            actionRef = noSend
                    ? requireNoSend(actionRef)
                    : reference(actionRef, "actionRef");
            nonNegative(assignedCount, "assignedCount");
            nonNegative(observedCount, "observedCount");
            outcomeSum = nonNegativeDecimalOrNull(
                    outcomeSum,
                    "outcomeSum"
            );
            outcomeSquareSum = nonNegativeDecimalOrNull(
                    outcomeSquareSum,
                    "outcomeSquareSum"
            );
        }
    }

    public record BanditReadinessFacts(
            long decisionCount,
            long minimumActionDecisionCount,
            long outcomeCount,
            BigDecimal minimumLoggedPropensity,
            BigDecimal importanceWeightSum,
            BigDecimal importanceWeightSquareSum,
            boolean activePolicy
    ) {

        public BanditReadinessFacts {
            nonNegative(decisionCount, "decisionCount");
            nonNegative(
                    minimumActionDecisionCount,
                    "minimumActionDecisionCount"
            );
            nonNegative(outcomeCount, "outcomeCount");
            minimumLoggedPropensity = probability(
                    minimumLoggedPropensity,
                    "minimumLoggedPropensity",
                    true
            );
            importanceWeightSum = nonNegativeDecimalOrNull(
                    importanceWeightSum,
                    "importanceWeightSum"
            );
            importanceWeightSquareSum = nonNegativeDecimalOrNull(
                    importanceWeightSquareSum,
                    "importanceWeightSquareSum"
            );
        }
    }

}
