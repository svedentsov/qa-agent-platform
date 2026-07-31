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
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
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
            String calibrationProfileVersion,
            String recommendationPolicyVersion
    ) {

        public SemanticVersionSnapshot {
            boolean available = promptVersion != null;
            if (available != (rubricVersion != null)
                    || available
                    != (modelCapabilityProfileVersion != null)
                    || available != (modelFingerprint != null)
                    || available
                    != (calibrationProfileVersion != null)) {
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
                calibrationProfileVersion = bounded(
                        calibrationProfileVersion,
                        "calibrationProfileVersion",
                        80
                );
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
            String calibrationProfileVersion,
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
            calibrationProfileVersion = optionalBounded(
                    calibrationProfileVersion,
                    "calibrationProfileVersion",
                    80
            );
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

    public enum ProfileEvaluationStatus {
        CALCULATED,
        NOT_APPLICABLE,
        UNAVAILABLE
    }

    public enum PromptBindingStatus {
        MATCH,
        MISMATCH,
        NOT_CALLED
    }

    /** One user-visible profile check with reproducible scoring provenance. */
    public record ProfileEvaluationResult(
            String code,
            SemanticTaskType taskType,
            ProfileEvaluationStatus status,
            BigDecimal score,
            int configuredWeightPercent,
            BigDecimal effectiveWeightPercent,
            BigDecimal contribution,
            int acceptedFindingCount,
            int candidateCount,
            String formulaCode,
            String explanationCode,
            String expectedPromptVersion,
            String expectedPromptDigest,
            String actualPromptVersion,
            String actualPromptDigest,
            PromptBindingStatus promptBindingStatus
    ) {

        public ProfileEvaluationResult {
            code = bounded(code, "code", 80);
            taskType = Objects.requireNonNull(taskType, "taskType");
            status = Objects.requireNonNull(status, "status");
            if (configuredWeightPercent < 0
                    || configuredWeightPercent > 100
                    || acceptedFindingCount < 0
                    || candidateCount < 0
                    || acceptedFindingCount > candidateCount) {
                throw new IllegalArgumentException(
                        "profile evaluation counters are invalid"
                );
            }
            formulaCode = machineCode(formulaCode, "formulaCode");
            explanationCode = machineCode(
                    explanationCode,
                    "explanationCode"
            );
            expectedPromptVersion = bounded(
                    expectedPromptVersion,
                    "expectedPromptVersion",
                    160
            );
            requireHash(expectedPromptDigest, "expectedPromptDigest");
            promptBindingStatus = Objects.requireNonNull(
                    promptBindingStatus,
                    "promptBindingStatus"
            );
            if (promptBindingStatus == PromptBindingStatus.NOT_CALLED) {
                if (actualPromptVersion != null
                        || actualPromptDigest != null) {
                    throw new IllegalArgumentException(
                            "not-called evaluation has an actual prompt"
                    );
                }
            } else {
                actualPromptVersion = bounded(
                        actualPromptVersion,
                        "actualPromptVersion",
                        160
                );
                requireHash(actualPromptDigest, "actualPromptDigest");
                boolean matches = expectedPromptVersion.equals(
                        actualPromptVersion
                ) && expectedPromptDigest.equals(actualPromptDigest);
                if (matches != (promptBindingStatus
                        == PromptBindingStatus.MATCH)) {
                    throw new IllegalArgumentException(
                            "profile prompt comparison is inconsistent"
                    );
                }
            }
            if (status == ProfileEvaluationStatus.CALCULATED) {
                score = percentage(score, "score");
                effectiveWeightPercent = percentage(
                        effectiveWeightPercent,
                        "effectiveWeightPercent"
                );
                contribution = percentage(
                        contribution,
                        "contribution"
                );
            } else if (score != null
                    || effectiveWeightPercent != null
                    || contribution != null) {
                throw new IllegalArgumentException(
                        "non-calculated evaluation cannot contribute"
                );
            }
        }

        private static BigDecimal percentage(
                BigDecimal value,
                String field
        ) {
            if (value == null
                    || value.compareTo(BigDecimal.ZERO) < 0
                    || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                        field + " must be within [0, 100]"
                );
            }
            return value.setScale(3, RoundingMode.HALF_UP);
        }
    }

    /**
     * Safe row-level semantic projection. PARTIAL is reserved for incomplete
     * untrusted work. UNCALIBRATED means the full verifier/reducer/remediation
     * path completed, but accepted findings remain advisory and require review.
     */
    public record SemanticCompletion(
            SemanticState state,
            CacheStatus cacheStatus,
            UUID latestSemanticExecutionId,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String calibrationProfileVersion,
            CalibrationStatus calibrationStatus,
            java.math.BigDecimal calibratedReliability,
            String failureCode,
            int acceptedFindingCount,
            boolean freshVerificationRequired,
            boolean reviewRequired,
            List<ProfileEvaluationResult> profileEvaluations
    ) {

        public SemanticCompletion {
            Objects.requireNonNull(state, "state");
            cacheStatus = Objects.requireNonNull(
                    cacheStatus,
                    "cacheStatus"
            );
            calibrationStatus = Objects.requireNonNull(
                    calibrationStatus,
                    "calibrationStatus"
            );
            profileEvaluations = List.copyOf(
                    profileEvaluations == null
                            ? List.of()
                            : profileEvaluations
            );
            if (profileEvaluations.stream()
                    .map(ProfileEvaluationResult::taskType)
                    .distinct()
                    .count() != profileEvaluations.size()
                    || !profileEvaluations.isEmpty()
                    && profileEvaluations.size()
                    != SemanticTaskType.values().length) {
                throw new IllegalArgumentException(
                        "profile evaluation result coverage is invalid"
                );
            }
            if (state == SemanticState.NOT_REQUESTED) {
                if (latestSemanticExecutionId != null
                        || promptVersion != null
                        || rubricVersion != null
                        || modelCapabilityProfileVersion != null
                        || modelFingerprint != null
                        || calibrationProfileVersion != null
                        || calibrationStatus
                        != CalibrationStatus.NOT_APPLICABLE
                        || calibratedReliability != null
                        || failureCode != null
                        || acceptedFindingCount != 0
                        || freshVerificationRequired
                        || reviewRequired
                        || !profileEvaluations.isEmpty()) {
                    throw new IllegalArgumentException(
                            "not-requested semantic completion is invalid"
                    );
                }
            } else if (state != SemanticState.PARTIAL
                    && state != SemanticState.UNCALIBRATED
                    && state != SemanticState.COMPLETED) {
                throw new IllegalArgumentException(
                        "semantic completion state is unsupported"
                );
            } else {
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
                if (modelFingerprint != null) {
                    requireHash(
                            modelFingerprint,
                            "modelFingerprint"
                    );
                }
                calibrationProfileVersion = bounded(
                        calibrationProfileVersion,
                        "calibrationProfileVersion",
                        80
                );
                CalibrationMetadata calibration =
                        new CalibrationMetadata(
                                calibrationStatus,
                                calibratedReliability,
                                calibrationProfileVersion
                        );
                calibratedReliability =
                        calibration.calibratedReliability();
                if (failureCode != null) {
                    failureCode = machineCode(
                            failureCode,
                            "failureCode"
                    );
                }
                if (state == SemanticState.PARTIAL) {
                    if (acceptedFindingCount != 0
                            || !freshVerificationRequired
                            || !reviewRequired
                            || calibrationStatus
                            != CalibrationStatus.UNCALIBRATED) {
                        throw new IllegalArgumentException(
                                "partial semantic candidates "
                                        + "must remain untrusted"
                        );
                    }
                } else if (acceptedFindingCount < 0
                        || freshVerificationRequired
                        || failureCode != null
                        || state == SemanticState.UNCALIBRATED
                        != (calibrationStatus
                        == CalibrationStatus.UNCALIBRATED)
                        || reviewRequired
                        != (calibrationStatus
                        != CalibrationStatus.CALIBRATED)
                        || state == SemanticState.COMPLETED
                        && calibrationStatus
                        != CalibrationStatus.CALIBRATED
                        && calibrationStatus
                        != CalibrationStatus.DEGRADED) {
                    throw new IllegalArgumentException(
                            "uncalibrated semantic completion is invalid"
                    );
                }
            }
        }

        public static SemanticCompletion notRequested() {
            return new SemanticCompletion(
                    SemanticState.NOT_REQUESTED,
                    CacheStatus.MISS,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    CalibrationStatus.NOT_APPLICABLE,
                    null,
                    null,
                    0,
                    false,
                    false,
                    List.of()
            );
        }

        public static SemanticCompletion partial(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                String calibrationProfileVersion,
                String failureCode
        ) {
            return partial(
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibrationProfileVersion,
                    failureCode,
                    CacheStatus.MISS
            );
        }

        public static SemanticCompletion partial(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                String calibrationProfileVersion,
                String failureCode,
                CacheStatus cacheStatus
        ) {
            return new SemanticCompletion(
                    SemanticState.PARTIAL,
                    cacheStatus,
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibrationProfileVersion,
                    CalibrationStatus.UNCALIBRATED,
                    null,
                    failureCode,
                    0,
                    true,
                    true,
                    List.of()
            );
        }

        public static SemanticCompletion uncalibrated(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                String calibrationProfileVersion,
                int acceptedFindingCount
        ) {
            return new SemanticCompletion(
                    SemanticState.UNCALIBRATED,
                    CacheStatus.MISS,
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibrationProfileVersion,
                    CalibrationStatus.UNCALIBRATED,
                    null,
                    null,
                    acceptedFindingCount,
                    false,
                    true,
                    List.of()
            );
        }

        public static SemanticCompletion evaluated(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                CalibrationMetadata calibration,
                int acceptedFindingCount
        ) {
            return evaluated(
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibration,
                    acceptedFindingCount,
                    CacheStatus.MISS
            );
        }

        public static SemanticCompletion evaluated(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                CalibrationMetadata calibration,
                int acceptedFindingCount,
                CacheStatus cacheStatus
        ) {
            return evaluated(
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibration,
                    acceptedFindingCount,
                    cacheStatus,
                    List.of()
            );
        }

        public static SemanticCompletion evaluated(
                UUID latestSemanticExecutionId,
                String promptVersion,
                String rubricVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                CalibrationMetadata calibration,
                int acceptedFindingCount,
                CacheStatus cacheStatus,
                List<ProfileEvaluationResult> profileEvaluations
        ) {
            CalibrationMetadata required = Objects.requireNonNull(
                    calibration,
                    "calibration"
            );
            if (required.calibrationStatus()
                    == CalibrationStatus.NOT_APPLICABLE) {
                throw new IllegalArgumentException(
                        "semantic evaluation requires model calibration"
                );
            }
            return new SemanticCompletion(
                    required.calibrationStatus()
                            == CalibrationStatus.UNCALIBRATED
                            ? SemanticState.UNCALIBRATED
                            : SemanticState.COMPLETED,
                    cacheStatus,
                    latestSemanticExecutionId,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    required.calibrationProfileVersion(),
                    required.calibrationStatus(),
                    required.calibratedReliability(),
                    null,
                    acceptedFindingCount,
                    false,
                    required.calibrationStatus()
                            != CalibrationStatus.CALIBRATED,
                    profileEvaluations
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
