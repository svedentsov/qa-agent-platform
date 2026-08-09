package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.row.PushRowEvaluationContractPolicy.*;

/**
 * Commands and leased work contracts for one non-release row revision.
 */
public final class PushRowEvaluationContracts {

    private PushRowEvaluationContracts() {
    }

    public enum EvaluationMode {
        SAME_CONTENT,
        EDITED_CONTENT
    }

    public enum CommandType {
        CREATE,
        TECHNICAL_RETRY
    }

    public enum JobStatus {
        READY,
        RUNNING,
        RETRY_WAIT,
        COMPLETED,
        FAILED
    }

    /**
     * HTTP/application request before trusted scope and persistence coordinates
     * are attached. Raw content is intentionally absent from toString().
     */
    public record Request(
            EvaluationMode mode,
            SemanticCachePolicy semanticCachePolicy,
            String title,
            String description,
            String reason
    ) {

        public Request {
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            reason = bounded(reason, "reason", 500);
            if (mode == EvaluationMode.SAME_CONTENT) {
                if (title != null || description != null) {
                    throw new IllegalArgumentException(
                            "SAME_CONTENT must not contain edited content"
                    );
                }
            } else {
                title = requiredContent(title, "title");
                description = requiredContent(
                        description,
                        "description"
                );
            }
        }

        public NormalizedContent editedContent() {
            return mode == EvaluationMode.EDITED_CONTENT
                    ? new NormalizedContent(title, description)
                    : null;
        }

        @Override
        public String toString() {
            return "Request[mode=" + mode
                    + ", semanticCachePolicy=" + semanticCachePolicy
                    + ", content=[PRIVATE_PUSH_CONTENT], reason=[REDACTED]]";
        }
    }

    /**
     * A newly encrypted content artifact. Null on SAME_CONTENT, which reuses
     * the selected immutable content revision.
     */
    public record ContentRevisionDraft(
            UUID contentRevisionId,
            String contentHash,
            String encryptedArtifactLocator
    ) {

        public ContentRevisionDraft {
            Objects.requireNonNull(
                    contentRevisionId,
                    "contentRevisionId"
            );
            requireHash(contentHash, "contentHash");
            encryptedArtifactLocator = bounded(
                    encryptedArtifactLocator,
                    "encryptedArtifactLocator",
                    2_000
            );
            if (encryptedArtifactLocator.matches(
                    "(?i)^(data|file|http|https):.*"
            )) {
                throw new IllegalArgumentException(
                        "encryptedArtifactLocator has an unsafe scheme"
                );
            }
        }

        @Override
        public String toString() {
            return "ContentRevisionDraft[contentRevisionId="
                    + contentRevisionId + ", contentHash=" + contentHash
                    + ", encryptedArtifactLocator=[PRIVATE_ARTIFACT]]";
        }
    }

    public record ReplayQuery(
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            String idempotencyKeyHash,
            String requestFingerprint,
            long operationGeneration
    ) {

        public ReplayQuery(
                UUID projectId,
                UUID sourceRunId,
                UUID sourceRowId,
                String idempotencyKeyHash,
                String requestFingerprint
        ) {
            this(
                    projectId,
                    sourceRunId,
                    sourceRowId,
                    idempotencyKeyHash,
                    requestFingerprint,
                    0L
            );
        }

        public ReplayQuery {
            requireRoute(projectId, sourceRunId, sourceRowId);
            requireHash(idempotencyKeyHash, "idempotencyKeyHash");
            requireHash(requestFingerprint, "requestFingerprint");
            requireGeneration(operationGeneration);
        }
    }

    public record CreateCommand(
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            long expectedRowVersion,
            String idempotencyKeyHash,
            String requestFingerprint,
            long operationGeneration,
            EvaluationMode mode,
            SemanticCachePolicy semanticCachePolicy,
            String reason,
            String actorId,
            Instant occurredAt,
            SemanticVersionSnapshot semanticVersions,
            ContentRevisionDraft contentRevision
    ) {

        public CreateCommand(
                UUID projectId,
                UUID sourceRunId,
                UUID sourceRowId,
                long expectedRowVersion,
                String idempotencyKeyHash,
                String requestFingerprint,
                EvaluationMode mode,
                SemanticCachePolicy semanticCachePolicy,
                String reason,
                String actorId,
                Instant occurredAt,
                SemanticVersionSnapshot semanticVersions,
                ContentRevisionDraft contentRevision
        ) {
            this(
                    projectId,
                    sourceRunId,
                    sourceRowId,
                    expectedRowVersion,
                    idempotencyKeyHash,
                    requestFingerprint,
                    0L,
                    mode,
                    semanticCachePolicy,
                    reason,
                    actorId,
                    occurredAt,
                    semanticVersions,
                    contentRevision
            );
        }

        public CreateCommand {
            requireRoute(projectId, sourceRunId, sourceRowId);
            if (expectedRowVersion < 0) {
                throw new IllegalArgumentException(
                        "expectedRowVersion cannot be negative"
                );
            }
            requireHash(idempotencyKeyHash, "idempotencyKeyHash");
            requireHash(requestFingerprint, "requestFingerprint");
            requireGeneration(operationGeneration);
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            reason = bounded(reason, "reason", 500);
            actorId = bounded(actorId, "actorId", 200);
            Objects.requireNonNull(occurredAt, "occurredAt");
            Objects.requireNonNull(
                    semanticVersions,
                    "semanticVersions"
            );
            if ((mode == EvaluationMode.EDITED_CONTENT)
                    != (contentRevision != null)) {
                throw new IllegalArgumentException(
                        "edited mode and content revision must match"
                );
            }
        }

        @Override
        public String toString() {
            return "CreateCommand[projectId=" + projectId
                    + ", sourceRunId=" + sourceRunId
                    + ", sourceRowId=" + sourceRowId
                    + ", mode=" + mode
                    + ", semanticCachePolicy=" + semanticCachePolicy
                    + ", request=[REDACTED], actorId=" + actorId
                    + ", contentRevision=" + contentRevision + "]";
        }
    }

    /**
     * Immutable semantic runtime snapshot captured before admission.
     * Unsupported or unavailable runtime facts are represented by an
     * all-null semantic pin set so the worker can fail closed without calling
     * the provider.
     */
    public record SemanticVersionSnapshot(
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion
    ) {

        public SemanticVersionSnapshot {
            boolean available = promptVersion != null;
            if (available != (rubricVersion != null)
                    || available
                    != (modelCapabilityProfileVersion != null)
                    || available != (modelFingerprint != null)) {
                throw new IllegalArgumentException(
                        "semantic version pins must be complete or unavailable"
                );
            }
            if (available) {
                promptVersion = bounded(
                        promptVersion,
                        "promptVersion",
                        80
                );
                rubricVersion = bounded(
                        rubricVersion,
                        "rubricVersion",
                        80
                );
                modelCapabilityProfileVersion = bounded(
                        modelCapabilityProfileVersion,
                        "modelCapabilityProfileVersion",
                        80
                );
                requireHash(modelFingerprint, "modelFingerprint");
            }
            recommendationPolicyVersion = bounded(
                    recommendationPolicyVersion,
                    "recommendationPolicyVersion",
                    80
            );
        }

        public boolean available() {
            return promptVersion != null;
        }
    }

    public record RetryCommand(
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            UUID rowEvaluationId,
            String idempotencyKeyHash,
            String requestFingerprint,
            long operationGeneration,
            String actorId,
            Instant occurredAt
    ) {

        public RetryCommand(
                UUID projectId,
                UUID sourceRunId,
                UUID sourceRowId,
                UUID rowEvaluationId,
                String idempotencyKeyHash,
                String requestFingerprint,
                String actorId,
                Instant occurredAt
        ) {
            this(
                    projectId,
                    sourceRunId,
                    sourceRowId,
                    rowEvaluationId,
                    idempotencyKeyHash,
                    requestFingerprint,
                    0L,
                    actorId,
                    occurredAt
            );
        }

        public RetryCommand {
            requireRoute(projectId, sourceRunId, sourceRowId);
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            requireHash(idempotencyKeyHash, "idempotencyKeyHash");
            requireHash(requestFingerprint, "requestFingerprint");
            requireGeneration(operationGeneration);
            actorId = bounded(actorId, "actorId", 200);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record Resource(
            UUID rowEvaluationId,
            UUID sourceRunId,
            UUID sourceRowId,
            UUID originRowId,
            UUID parentRowEvaluationId,
            int revisionNumber,
            RowEvaluationStatus status,
            boolean contributesToBatchVerdict,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            long rowVersion,
            long evaluationVersion,
            int attemptCount
    ) {

        public Resource {
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            Objects.requireNonNull(sourceRunId, "sourceRunId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(originRowId, "originRowId");
            if (revisionNumber < 1
                    || rowVersion < 0
                    || evaluationVersion < 0
                    || attemptCount < 0) {
                throw new IllegalArgumentException(
                        "row evaluation resource versions are invalid"
                );
            }
            Objects.requireNonNull(status, "status");
            if (contributesToBatchVerdict) {
                throw new IllegalArgumentException(
                        "individual evaluation cannot affect batch verdict"
                );
            }
            Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            Objects.requireNonNull(cacheStatus, "cacheStatus");
        }

        public String etag() {
            return "\"push-row-" + rowVersion + "\"";
        }
    }

    /**
     * A worker claim contains only protected artifact coordinates and hashes.
     * The processor retrieves plaintext exclusively through PrivateArtifactStore.
     */
    public record ClaimedJob(
            UUID projectId,
            UUID rootRunId,
            Resource resource,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            UUID contentRevisionId,
            UUID contentArtifactRunId,
            String encryptedArtifactLocator,
            int profileVersion,
            String ruleVersion,
            String configFingerprint,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion,
            UUID approvalId,
            String campaignType,
            String locale,
            String platformProfileVersion,
            Instant retentionDeadline,
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt,
            long jobVersion,
            int attemptNumber
    ) {

        public ClaimedJob {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(rootRunId, "rootRunId");
            Objects.requireNonNull(resource, "resource");
            if (rowNumber < 1
                    || profileVersion < 1
                    || jobVersion < 0
                    || attemptNumber < 1) {
                throw new IllegalArgumentException(
                        "claimed row evaluation job is invalid"
                );
            }
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
            Objects.requireNonNull(
                    contentRevisionId,
                    "contentRevisionId"
            );
            Objects.requireNonNull(
                    contentArtifactRunId,
                    "contentArtifactRunId"
            );
            encryptedArtifactLocator = bounded(
                    encryptedArtifactLocator,
                    "encryptedArtifactLocator",
                    2_000
            );
            ruleVersion = bounded(ruleVersion, "ruleVersion", 80);
            requireHash(configFingerprint, "configFingerprint");
            promptVersion = optionalBounded(
                    promptVersion,
                    "promptVersion",
                    80
            );
            rubricVersion = optionalBounded(
                    rubricVersion,
                    "rubricVersion",
                    80
            );
            modelCapabilityProfileVersion = optionalBounded(
                    modelCapabilityProfileVersion,
                    "modelCapabilityProfileVersion",
                    80
            );
            if (modelFingerprint != null) {
                requireHash(modelFingerprint, "modelFingerprint");
            }
            recommendationPolicyVersion = bounded(
                    recommendationPolicyVersion,
                    "recommendationPolicyVersion",
                    80
            );
            Objects.requireNonNull(approvalId, "approvalId");
            campaignType = bounded(
                    campaignType,
                    "campaignType",
                    80
            );
            if (locale == null
                    || !locale.matches(
                    "[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}"
            )) {
                throw new IllegalArgumentException("locale is invalid");
            }
            platformProfileVersion = bounded(
                    platformProfileVersion,
                    "platformProfileVersion",
                    80
            );
            Objects.requireNonNull(
                    retentionDeadline,
                    "retentionDeadline"
            );
            leaseOwner = bounded(leaseOwner, "leaseOwner", 200);
            Objects.requireNonNull(leaseToken, "leaseToken");
            Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
        }

        @Override
        public String toString() {
            return "ClaimedJob[rowEvaluationId="
                    + resource.rowEvaluationId()
                    + ", sourceRunId=" + resource.sourceRunId()
                    + ", sourceRowId=" + resource.sourceRowId()
                    + ", approvalId=[REFERENCE_ONLY]"
                    + ", content=[PRIVATE_ARTIFACT], leaseToken="
                    + leaseToken + "]";
        }
    }

    public record Completion(
            PersistedRowEvaluation evaluation,
            CacheStatus cacheStatus,
            Instant completedAt,
            SemanticCompletion semantic
    ) {

        public Completion {
            Objects.requireNonNull(evaluation, "evaluation");
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            Objects.requireNonNull(completedAt, "completedAt");
            Objects.requireNonNull(semantic, "semantic");
        }

        public Completion(
                PersistedRowEvaluation evaluation,
                CacheStatus cacheStatus,
                Instant completedAt
        ) {
            this(
                    evaluation,
                    cacheStatus,
                    completedAt,
                    SemanticCompletion.notRequested()
            );
        }
    }

    /**
     * Outcome of one exact evaluator binding in a frozen evaluator execution plan.
     * Unlike the legacy profile score projection, more than one evaluator may
     * share a task type, so identity is always the evaluator code/version.
     */
    public enum EvaluatorResultStatus {
        COMPLETED,
        ABSTAINED,
        SKIPPED,
        UNAVAILABLE,
        FAILED
    }

    /**
     * Safe evaluator-owned result envelope for evaluator run lineage. It intentionally
     * contains only pinned identity and bounded result facts; raw prompts,
     * provider payloads and model reasoning remain outside this projection.
     */
    public record EvaluatorResultEnvelope(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest,
            String familyCode,
            SemanticTaskType taskType,
            EvaluatorResultStatus status,
            boolean applicable,
            String resultSchemaVersion,
            String outcomeCode,
            String safeSummaryCode,
            BigDecimal score,
            BigDecimal scoreContribution,
            BigDecimal penaltyContribution,
            String decisionAuthority
    ) {

        public static final String RESULT_SCHEMA_VERSION =
                "push-evaluator-result-envelope-v1";

        public EvaluatorResultEnvelope {
            evaluatorCode = evaluatorCode(evaluatorCode);
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                        "evaluatorVersion must be positive"
                );
            }
            requireHash(definitionDigest, "definitionDigest");
            familyCode = familyCode(familyCode);
            taskType = Objects.requireNonNull(taskType, "taskType");
            status = Objects.requireNonNull(status, "status");
            if ((status == EvaluatorResultStatus.SKIPPED) != !applicable) {
                throw new IllegalArgumentException(
                        "evaluator applicability does not match status"
                );
            }
            if (!RESULT_SCHEMA_VERSION.equals(resultSchemaVersion)) {
                throw new IllegalArgumentException(
                        "unsupported evaluator result schema"
                );
            }
            if (outcomeCode != null) {
                outcomeCode = machineCode(outcomeCode, "outcomeCode");
            }
            safeSummaryCode = machineCode(
                    safeSummaryCode,
                    "safeSummaryCode"
            );
            decisionAuthority = machineCode(
                    decisionAuthority,
                    "decisionAuthority"
            );
            if (status != EvaluatorResultStatus.COMPLETED) {
                if (score != null || scoreContribution != null
                        || penaltyContribution != null) {
                    throw new IllegalArgumentException(
                            "non-completed evaluator cannot contribute"
                    );
                }
                if (status != EvaluatorResultStatus.ABSTAINED
                        && outcomeCode != null) {
                    throw new IllegalArgumentException(
                            "unfinished evaluator cannot carry an outcome"
                    );
                }
            } else {
                score = optionalPercentage(score, "score");
                scoreContribution = optionalPercentage(
                        scoreContribution,
                        "scoreContribution"
                );
                penaltyContribution = optionalPercentage(
                        penaltyContribution,
                        "penaltyContribution"
                );
            }
        }

        private static String evaluatorCode(String value) {
            String normalized = bounded(value, "evaluatorCode", 120);
            if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
                throw new IllegalArgumentException("evaluatorCode is invalid");
            }
            return normalized;
        }

        private static String familyCode(String value) {
            String normalized = bounded(value, "familyCode", 80);
            if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
                throw new IllegalArgumentException("familyCode is invalid");
            }
            return normalized;
        }

        private static BigDecimal optionalPercentage(
                BigDecimal value,
                String field
        ) {
            if (value == null) {
                return null;
            }
            if (value.compareTo(BigDecimal.ZERO) < 0
                    || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                        field + " must be within [0, 100]"
                );
            }
            return value.setScale(3, RoundingMode.HALF_UP);
        }
    }

    /** Stable facade for the extracted semantic policy. */
    public record SemanticCompletion(
            SemanticState state,
            CacheStatus cacheStatus,
            UUID latestSemanticExecutionId,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String failureCode,
            int acceptedFindingCount,
            boolean freshVerificationRequired,
            boolean reviewRequired,
            List<EvaluatorResultEnvelope> evaluatorResults
    ) {

        public SemanticCompletion {
            var normalized = new SemanticCompletionPolicy(
                    state, cacheStatus, latestSemanticExecutionId,
                    promptVersion, rubricVersion,
                    modelCapabilityProfileVersion, modelFingerprint,
                    failureCode,
                    acceptedFindingCount, freshVerificationRequired,
                    reviewRequired, evaluatorResults
            );
            state = normalized.state();
            cacheStatus = normalized.cacheStatus();
            latestSemanticExecutionId = normalized.latestSemanticExecutionId();
            promptVersion = normalized.promptVersion();
            rubricVersion = normalized.rubricVersion();
            modelCapabilityProfileVersion =
                    normalized.modelCapabilityProfileVersion();
            modelFingerprint = normalized.modelFingerprint();
            failureCode = normalized.failureCode();
            acceptedFindingCount = normalized.acceptedFindingCount();
            freshVerificationRequired =
                    normalized.freshVerificationRequired();
            reviewRequired = normalized.reviewRequired();
            evaluatorResults = normalized.evaluatorResults();
        }

        public static SemanticCompletion notRequested() {
            return from(SemanticCompletionPolicy.notRequested());
        }

        public static SemanticCompletion partial(
                UUID executionId, String promptVersion,
                String rubricVersion, String capabilityVersion,
                String modelFingerprint,
                String failureCode
        ) {
            return from(SemanticCompletionPolicy.partial(
                    executionId, promptVersion, rubricVersion,
                    capabilityVersion, modelFingerprint,
                    failureCode, CacheStatus.MISS
            ));
        }

        public static SemanticCompletion partial(
                UUID executionId, String promptVersion,
                String rubricVersion, String capabilityVersion,
                String modelFingerprint,
                String failureCode,
                CacheStatus cacheStatus
        ) {
            return from(SemanticCompletionPolicy.partial(
                    executionId, promptVersion, rubricVersion,
                    capabilityVersion, modelFingerprint,
                    failureCode, cacheStatus
            ));
        }

        public static SemanticCompletion evaluated(
                UUID executionId, String promptVersion,
                String rubricVersion, String capabilityVersion,
                String modelFingerprint,
                int acceptedFindingCount
        ) {
            return from(SemanticCompletionPolicy.evaluated(
                    executionId, promptVersion, rubricVersion,
                    capabilityVersion, modelFingerprint,
                    acceptedFindingCount, CacheStatus.MISS,
                    List.of()
            ));
        }

        public static SemanticCompletion evaluated(
                UUID executionId, String promptVersion,
                String rubricVersion, String capabilityVersion,
                String modelFingerprint,
                int acceptedFindingCount,
                CacheStatus cacheStatus
        ) {
            return from(SemanticCompletionPolicy.evaluated(
                    executionId, promptVersion, rubricVersion,
                    capabilityVersion, modelFingerprint,
                    acceptedFindingCount, cacheStatus,
                    List.of()
            ));
        }

        public static SemanticCompletion evaluated(
                UUID executionId, String promptVersion,
                String rubricVersion, String capabilityVersion,
                String modelFingerprint,
                int acceptedFindingCount,
                CacheStatus cacheStatus,
                List<EvaluatorResultEnvelope> evaluatorResults
        ) {
            return from(SemanticCompletionPolicy.evaluated(
                    executionId, promptVersion, rubricVersion,
                    capabilityVersion, modelFingerprint,
                    acceptedFindingCount, cacheStatus, evaluatorResults
            ));
        }

        private static SemanticCompletion from(
                SemanticCompletionPolicy value
        ) {
            return new SemanticCompletion(
                    value.state(), value.cacheStatus(),
                    value.latestSemanticExecutionId(), value.promptVersion(),
                    value.rubricVersion(),
                    value.modelCapabilityProfileVersion(),
                    value.modelFingerprint(),
                    value.failureCode(), value.acceptedFindingCount(),
                    value.freshVerificationRequired(), value.reviewRequired(),
                    value.evaluatorResults()
            );
        }
    }

    public record RetrySchedule(
            String failureCode,
            Duration delay,
            Instant failedAt
    ) {

        public RetrySchedule {
            failureCode = machineCode(failureCode, "failureCode");
            Objects.requireNonNull(delay, "delay");
            if (delay.isNegative() || delay.isZero()) {
                throw new IllegalArgumentException(
                        "retry delay must be positive"
                );
            }
            Objects.requireNonNull(failedAt, "failedAt");
        }
    }

}
