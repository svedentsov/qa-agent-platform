package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Неизменяемые договоры J3 «прогон → дефект → настоящий повторный прогон».
 */
public final class DefectJourneyContracts {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,255}");
    private static final UUID NIL_UUID = new UUID(0L, 0L);
    public static final String NO_HASH = "0".repeat(64);

    private DefectJourneyContracts() {
    }

    public enum JourneyStage {
        ANALYZED,
        REPRODUCTION_FAILED,
        REPRODUCED,
        DEFECT_APPROVED,
        DEFECT_REJECTED,
        DEFECT_CREATED,
        RETEST_FAILED,
        RETEST_PASSED
    }

    public enum AnalysisStatus {
        READY, NOT_EVALUATED
    }

    public enum RunPurpose {
        ORIGINAL, REPRODUCTION, RETEST
    }

    public enum RunOutcome {
        PASSED, FAILED, CANCELLED, TIMED_OUT
    }

    public enum TestOutcome {
        PASSED, FAILED, SKIPPED
    }

    public enum ClusterKind {
        CONSISTENT_FAILURE, FLAKY, UNKNOWN
    }

    public enum CauseStatus {
        ESTABLISHED, NOT_EVALUATED
    }

    public enum CauseKind {
        PRODUCT_CODE,
        TEST_CODE,
        TEST_DATA,
        ENVIRONMENT,
        EXTERNAL_DEPENDENCY,
        INTERMITTENT_BEHAVIOR,
        UNKNOWN
    }

    public enum ReproductionStatus {
        REPRODUCED, NOT_REPRODUCED
    }

    public enum ApprovalDecision {
        APPROVED, REJECTED
    }

    public enum ExternalDefectStatus {
        OPEN,
        IN_PROGRESS,
        IN_REVIEW,
        RESOLVED,
        CLOSED,
        BLOCKED,
        REJECTED,
        DEFERRED,
        CANCELLED,
        ARCHIVED
    }

    public enum RetestStatus {
        PASSED, FAILED
    }

    public enum Severity {
        LOW, MEDIUM, HIGH, CRITICAL
    }

    public enum EvidenceKind {
        RUN_RESULT,
        FAILURE_LOG,
        TEST_HISTORY,
        ROOT_CAUSE,
        REPRODUCTION_PLAN,
        APPROVAL,
        DEFECT_TRACKER,
        RETEST,
        ARTIFACT
    }

    public enum EvidenceIntegrity {
        VERIFIED, UNVERIFIED, UNKNOWN
    }

    public record DataScope(String tenantId, String projectId, UUID workspaceId) {
        public DataScope {
            tenantId = token(tenantId, "tenantId", 160);
            projectId = token(projectId, "projectId", 160);
            workspaceId = uuid(workspaceId, "workspaceId");
        }

        public String scopeHash() {
            return DefectJourneyHashing.scopeHash(this);
        }
    }

    public record EvidenceRef(
        UUID evidenceId,
        String scopeHash,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        String source,
        String subjectId,
        Instant observedAt
    ) {
        public EvidenceRef {
            evidenceId = uuid(evidenceId, "evidenceId");
            scopeHash = hash(scopeHash, "scopeHash");
            kind = Objects.requireNonNull(kind, "kind");
            contentHash = hash(contentHash, "contentHash");
            integrity = Objects.requireNonNull(integrity, "integrity");
            source = token(source, "source", 160);
            subjectId = text(subjectId, "subjectId", 512);
            observedAt = instant(observedAt, "observedAt");
        }

        public boolean verified() {
            return integrity == EvidenceIntegrity.VERIFIED;
        }
    }

    public record RunLocator(
        String provider,
        String project,
        String pipeline,
        String externalRunId,
        int attempt
    ) {
        public RunLocator {
            provider = token(provider, "provider", 80);
            project = token(project, "run.project", 256);
            pipeline = token(pipeline, "pipeline", 256);
            externalRunId = token(externalRunId, "externalRunId", 256);
            if (attempt < 1) {
                throw new IllegalArgumentException("attempt должен быть положительным");
            }
        }
    }

    public record RunBinding(
        String scopeHash,
        RunPurpose purpose,
        String commitHash,
        String selectedTestSetHash,
        String configurationHash,
        String sourceHash,
        String bindingHash
    ) {
        public RunBinding {
            scopeHash = hash(scopeHash, "scopeHash");
            purpose = Objects.requireNonNull(purpose, "purpose");
            commitHash = commit(commitHash, "commitHash");
            selectedTestSetHash = hash(selectedTestSetHash, "selectedTestSetHash");
            configurationHash = hash(configurationHash, "configurationHash");
            sourceHash = hash(sourceHash, "sourceHash");
            bindingHash = hash(bindingHash, "bindingHash");
        }
    }

    public record TestObservation(
        UUID observationId,
        String testId,
        int attempt,
        TestOutcome outcome,
        String errorClass,
        String failureMessageHash,
        String stackTraceHash,
        long durationMillis,
        List<EvidenceRef> evidence,
        Instant observedAt
    ) {
        public TestObservation {
            observationId = uuid(observationId, "observationId");
            testId = token(testId, "testId", 256);
            if (attempt < 1) {
                throw new IllegalArgumentException("test attempt должен быть положительным");
            }
            outcome = Objects.requireNonNull(outcome, "outcome");
            errorClass = optionalToken(errorClass, "errorClass", 256);
            failureMessageHash = optionalHash(failureMessageHash, "failureMessageHash");
            stackTraceHash = optionalHash(stackTraceHash, "stackTraceHash");
            if (durationMillis < 0 || durationMillis > 86_400_000L) {
                throw new IllegalArgumentException("durationMillis вне допустимого диапазона");
            }
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "observation evidence");
            observedAt = instant(observedAt, "observedAt");
            if (outcome == TestOutcome.FAILED
                && (errorClass.isBlank() || failureMessageHash.isBlank() || stackTraceHash.isBlank())) {
                throw new IllegalArgumentException("Падение теста требует класса ошибки и хешей сообщения и стека");
            }
            if (outcome != TestOutcome.FAILED
                && (!errorClass.isBlank() || !failureMessageHash.isBlank() || !stackTraceHash.isBlank())) {
                throw new IllegalArgumentException("Успешное или пропущенное наблюдение не содержит ошибки");
            }
        }
    }

    /**
     * Запись, повторно прочитанная через официальное API системы прогонов.
     */
    public record AuthoritativeRun(
        RunLocator locator,
        RunBinding binding,
        List<String> executedTestIds,
        List<TestObservation> observations,
        RunOutcome outcome,
        int exitCode,
        String resultDigest,
        List<EvidenceRef> evidence,
        Instant startedAt,
        Instant finishedAt,
        Instant fetchedAt
    ) {
        public AuthoritativeRun {
            locator = Objects.requireNonNull(locator, "locator");
            binding = Objects.requireNonNull(binding, "binding");
            executedTestIds = tokens(executedTestIds, 20_000, "executedTestIds");
            observations = boundedUniqueList(
                observations, 100_000, TestObservation::observationId, "test observations"
            );
            outcome = Objects.requireNonNull(outcome, "outcome");
            if (outcome == RunOutcome.PASSED && exitCode != 0) {
                throw new IllegalArgumentException("Успешный прогон обязан иметь exitCode 0");
            }
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 512, EvidenceRef::evidenceId, "run evidence");
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            fetchedAt = instant(fetchedAt, "fetchedAt");
            if (finishedAt.isBefore(startedAt) || fetchedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Нарушена временная последовательность прогона");
            }
        }
    }

    public record RunStartRequest(
        UUID requestId,
        String idempotencyKey,
        RunBinding binding,
        List<String> orderedTestIds,
        RunExecutionSpec executionSpec,
        Instant requestedAt
    ) {
        public RunStartRequest {
            requestId = uuid(requestId, "requestId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            binding = Objects.requireNonNull(binding, "binding");
            orderedTestIds = tokens(orderedTestIds, 20_000, "orderedTestIds");
            if (orderedTestIds.isEmpty()) {
                throw new IllegalArgumentException("Запрос прогона требует точного набора тестов");
            }
            executionSpec = Objects.requireNonNull(executionSpec, "executionSpec");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    /** Исполнимая спецификация запуска без открытых секретов и персональных данных. */
    public record RunExecutionSpec(
        String runnerProfile,
        String environmentHash,
        String inputBundleHash
    ) {
        public RunExecutionSpec {
            runnerProfile = token(runnerProfile, "runnerProfile", 160);
            environmentHash = hash(environmentHash, "environmentHash");
            inputBundleHash = hash(inputBundleHash, "inputBundleHash");
        }
    }

    public record RunStartHandle(
        RunLocator locator,
        String requestBindingHash,
        Instant acceptedAt
    ) {
        public RunStartHandle {
            locator = Objects.requireNonNull(locator, "locator");
            requestBindingHash = hash(requestBindingHash, "requestBindingHash");
            acceptedAt = instant(acceptedAt, "acceptedAt");
        }
    }

    public record VerifiedRunReceipt(
        UUID receiptId,
        RunLocator locator,
        RunBinding binding,
        List<String> executedTestIds,
        List<TestObservation> observations,
        RunOutcome outcome,
        int exitCode,
        String resultDigest,
        List<EvidenceRef> evidence,
        Instant startedAt,
        Instant finishedAt,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedRunReceipt {
            receiptId = uuid(receiptId, "receiptId");
            locator = Objects.requireNonNull(locator, "locator");
            binding = Objects.requireNonNull(binding, "binding");
            executedTestIds = tokens(executedTestIds, 20_000, "executedTestIds");
            observations = boundedUniqueList(
                observations, 100_000, TestObservation::observationId, "verified observations"
            );
            outcome = Objects.requireNonNull(outcome, "outcome");
            if (outcome == RunOutcome.PASSED && exitCode != 0) {
                throw new IllegalArgumentException("Успешная квитанция обязана иметь exitCode 0");
            }
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 512, EvidenceRef::evidenceId, "verified run evidence");
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            if (finishedAt.isBefore(startedAt) || verifiedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Нарушена временная последовательность квитанции");
            }
            receiptHash = hash(receiptHash, "receiptHash");
        }
    }

    public record FlakinessProfile(
        String scopeHash,
        String testId,
        int observedRuns,
        int failedRuns,
        int outcomeTransitions,
        List<EvidenceRef> evidence,
        String profileHash
    ) {
        public FlakinessProfile {
            scopeHash = hash(scopeHash, "scopeHash");
            testId = token(testId, "testId", 256);
            if (observedRuns < 1 || failedRuns < 0 || failedRuns > observedRuns
                || outcomeTransitions < 0 || outcomeTransitions > observedRuns - 1) {
                throw new IllegalArgumentException("Некорректная история стабильности теста");
            }
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "history evidence");
            profileHash = hash(profileHash, "profileHash");
        }

        public int failureBasisPoints() {
            return (int) (((long) failedRuns * 10_000L) / observedRuns);
        }
    }

    public record FailureCluster(
        String clusterId,
        String fingerprintHash,
        ClusterKind kind,
        List<String> testIds,
        List<UUID> observationIds,
        List<String> profileHashes,
        List<String> evidenceHashes,
        String clusterHash
    ) {
        public FailureCluster {
            clusterId = token(clusterId, "clusterId", 160);
            fingerprintHash = hash(fingerprintHash, "fingerprintHash");
            kind = Objects.requireNonNull(kind, "kind");
            testIds = tokens(testIds, 20_000, "cluster testIds");
            observationIds = uuids(observationIds, 100_000, "observationIds");
            profileHashes = hashes(profileHashes, 20_000, "profileHashes");
            evidenceHashes = hashes(evidenceHashes, 100_000, "evidenceHashes");
            if (testIds.isEmpty() || observationIds.isEmpty() || evidenceHashes.isEmpty()) {
                throw new IllegalArgumentException("Кластер падений требует тесты, наблюдения и доказательства");
            }
            clusterHash = hash(clusterHash, "clusterHash");
        }
    }

    public record RootCauseAssessment(
        String scopeHash,
        String originalRunReceiptHash,
        List<String> clusterHashes,
        CauseStatus status,
        String reasonCode,
        CauseKind cause,
        int confidenceBasisPoints,
        List<String> suspectedArtifactHashes,
        List<EvidenceRef> evidence,
        Instant assessedAt,
        String assessmentHash
    ) {
        public RootCauseAssessment {
            scopeHash = hash(scopeHash, "scopeHash");
            originalRunReceiptHash = hash(originalRunReceiptHash, "originalRunReceiptHash");
            clusterHashes = hashes(clusterHashes, 10_000, "clusterHashes");
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            cause = Objects.requireNonNull(cause, "cause");
            confidenceBasisPoints = basisPoints(confidenceBasisPoints, "confidenceBasisPoints");
            suspectedArtifactHashes = hashes(
                suspectedArtifactHashes, 10_000, "suspectedArtifactHashes"
            );
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "root cause evidence");
            assessedAt = instant(assessedAt, "assessedAt");
            assessmentHash = hash(assessmentHash, "assessmentHash");
            if (status == CauseStatus.ESTABLISHED
                && (cause == CauseKind.UNKNOWN || confidenceBasisPoints == 0 || clusterHashes.isEmpty())) {
                throw new IllegalArgumentException("Установленная причина требует тип, уверенность и кластеры");
            }
            if (status == CauseStatus.NOT_EVALUATED
                && (cause != CauseKind.UNKNOWN || confidenceBasisPoints != 0)) {
                throw new IllegalArgumentException("Неоценённая причина должна оставаться неизвестной");
            }
        }
    }

    public record ReproductionRecipe(
        UUID recipeId,
        String scopeHash,
        String originalRunReceiptHash,
        String rootCauseAssessmentHash,
        List<String> targetTestIds,
        String environmentHash,
        String inputBundleHash,
        String runnerProfile,
        List<EvidenceRef> evidence,
        Instant createdAt,
        String recipeHash
    ) {
        public ReproductionRecipe {
            recipeId = uuid(recipeId, "recipeId");
            scopeHash = hash(scopeHash, "scopeHash");
            originalRunReceiptHash = hash(originalRunReceiptHash, "originalRunReceiptHash");
            rootCauseAssessmentHash = hash(rootCauseAssessmentHash, "rootCauseAssessmentHash");
            targetTestIds = tokens(targetTestIds, 20_000, "targetTestIds");
            if (targetTestIds.isEmpty()) {
                throw new IllegalArgumentException("План воспроизведения требует тесты");
            }
            environmentHash = hash(environmentHash, "environmentHash");
            inputBundleHash = hash(inputBundleHash, "inputBundleHash");
            runnerProfile = token(runnerProfile, "runnerProfile", 160);
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "recipe evidence");
            createdAt = instant(createdAt, "createdAt");
            recipeHash = hash(recipeHash, "recipeHash");
        }
    }

    public record AnalysisBundle(
        String originalRunReceiptHash,
        AnalysisStatus status,
        String reasonCode,
        List<FlakinessProfile> history,
        List<FailureCluster> clusters,
        Optional<RootCauseAssessment> rootCause,
        Optional<ReproductionRecipe> recipe,
        Instant analyzedAt,
        String analysisHash
    ) {
        public AnalysisBundle {
            originalRunReceiptHash = hash(originalRunReceiptHash, "originalRunReceiptHash");
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            history = boundedUniqueList(history, 20_000, FlakinessProfile::testId, "history profiles");
            clusters = boundedUniqueList(clusters, 10_000, FailureCluster::clusterId, "failure clusters");
            rootCause = safeOptional(rootCause);
            recipe = safeOptional(recipe);
            analyzedAt = instant(analyzedAt, "analyzedAt");
            analysisHash = hash(analysisHash, "analysisHash");
            if (status == AnalysisStatus.READY
                && (clusters.isEmpty() || rootCause.isEmpty() || recipe.isEmpty())) {
                throw new IllegalArgumentException("Готовый анализ требует кластер, причину и план воспроизведения");
            }
            if (status == AnalysisStatus.NOT_EVALUATED && recipe.isPresent()) {
                throw new IllegalArgumentException("Неоценённый анализ не запускает план воспроизведения");
            }
        }
    }

    public record ReproductionReceipt(
        VerifiedRunReceipt runReceipt,
        List<String> matchedClusterHashes,
        ReproductionStatus status,
        Instant createdAt,
        String receiptHash
    ) {
        public ReproductionReceipt {
            runReceipt = Objects.requireNonNull(runReceipt, "runReceipt");
            matchedClusterHashes = hashes(matchedClusterHashes, 10_000, "matchedClusterHashes");
            status = Objects.requireNonNull(status, "status");
            createdAt = instant(createdAt, "createdAt");
            receiptHash = hash(receiptHash, "receiptHash");
            if (status == ReproductionStatus.REPRODUCED && matchedClusterHashes.isEmpty()) {
                throw new IllegalArgumentException("Воспроизведение требует совпавший кластер");
            }
            if (status == ReproductionStatus.NOT_REPRODUCED && !matchedClusterHashes.isEmpty()) {
                throw new IllegalArgumentException("Невоспроизведённый результат не содержит совпадений");
            }
        }
    }

    /**
     * Черновик не содержит текст или секреты: только ссылки-хеши на защищённые артефакты.
     */
    /** Адресуемая ссылка на содержимое в доверенном хранилище артефактов. */
    public record ProtectedArtifactRef(
        String artifactId,
        String contentHash,
        String mediaType
    ) {
        public ProtectedArtifactRef {
            artifactId = token(artifactId, "artifactId", 256);
            contentHash = hash(contentHash, "contentHash");
            mediaType = token(mediaType, "mediaType", 120);
        }
    }

    public record DefectDraft(
        String scopeHash,
        String reproductionReceiptHash,
        String trackerProject,
        String issueType,
        Severity severity,
        ProtectedArtifactRef titleArtifact,
        ProtectedArtifactRef descriptionArtifact,
        List<ProtectedArtifactRef> attachmentArtifacts,
        String draftHash
    ) {
        public DefectDraft {
            scopeHash = hash(scopeHash, "scopeHash");
            reproductionReceiptHash = hash(reproductionReceiptHash, "reproductionReceiptHash");
            trackerProject = token(trackerProject, "trackerProject", 160);
            issueType = token(issueType, "issueType", 80);
            severity = Objects.requireNonNull(severity, "severity");
            titleArtifact = Objects.requireNonNull(titleArtifact, "titleArtifact");
            descriptionArtifact = Objects.requireNonNull(descriptionArtifact, "descriptionArtifact");
            attachmentArtifacts = boundedUniqueList(
                attachmentArtifacts, 256, ProtectedArtifactRef::artifactId, "attachmentArtifacts"
            );
            draftHash = hash(draftHash, "draftHash");
        }
    }

    public record DefectApproval(
        UUID approvalId,
        String scopeHash,
        UUID journeyId,
        String reproducedSnapshotHash,
        String reproductionReceiptHash,
        String defectDraftHash,
        String actorId,
        ApprovalDecision decision,
        EvidenceRef evidence,
        Instant decidedAt,
        String approvalHash
    ) {
        public DefectApproval {
            approvalId = uuid(approvalId, "approvalId");
            scopeHash = hash(scopeHash, "scopeHash");
            journeyId = uuid(journeyId, "journeyId");
            reproducedSnapshotHash = hash(reproducedSnapshotHash, "reproducedSnapshotHash");
            reproductionReceiptHash = hash(reproductionReceiptHash, "reproductionReceiptHash");
            defectDraftHash = hash(defectDraftHash, "defectDraftHash");
            actorId = token(actorId, "actorId", 160);
            decision = Objects.requireNonNull(decision, "decision");
            evidence = Objects.requireNonNull(evidence, "evidence");
            decidedAt = instant(decidedAt, "decidedAt");
            approvalHash = hash(approvalHash, "approvalHash");
        }
    }

    public record DefectCreateRequest(
        UUID requestId,
        String idempotencyKey,
        DataScope scope,
        DefectDraft draft,
        String approvalHash,
        Instant requestedAt,
        String requestHash
    ) {
        public DefectCreateRequest {
            requestId = uuid(requestId, "requestId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            scope = Objects.requireNonNull(scope, "scope");
            draft = Objects.requireNonNull(draft, "draft");
            approvalHash = hash(approvalHash, "approvalHash");
            requestedAt = instant(requestedAt, "requestedAt");
            requestHash = hash(requestHash, "requestHash");
        }
    }

    public record DefectHandle(
        String provider,
        String trackerProject,
        String externalDefectId,
        String requestHash,
        Instant createdAt
    ) {
        public DefectHandle {
            provider = token(provider, "provider", 80);
            trackerProject = token(trackerProject, "trackerProject", 160);
            externalDefectId = token(externalDefectId, "externalDefectId", 256);
            requestHash = hash(requestHash, "requestHash");
            createdAt = instant(createdAt, "createdAt");
        }
    }

    public record AuthoritativeDefect(
        DefectHandle handle,
        String scopeHash,
        String defectDraftHash,
        String approvalHash,
        ExternalDefectStatus status,
        String recordDigest,
        List<EvidenceRef> evidence,
        Instant fetchedAt
    ) {
        public AuthoritativeDefect {
            handle = Objects.requireNonNull(handle, "handle");
            scopeHash = hash(scopeHash, "scopeHash");
            defectDraftHash = hash(defectDraftHash, "defectDraftHash");
            approvalHash = hash(approvalHash, "approvalHash");
            status = Objects.requireNonNull(status, "status");
            recordDigest = hash(recordDigest, "recordDigest");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "defect evidence");
            fetchedAt = instant(fetchedAt, "fetchedAt");
            if (fetchedAt.isBefore(handle.createdAt())) {
                throw new IllegalArgumentException("Официальная запись дефекта прочитана раньше создания");
            }
        }
    }

    public record VerifiedDefectReceipt(
        UUID receiptId,
        DefectHandle handle,
        String scopeHash,
        String defectDraftHash,
        String approvalHash,
        ExternalDefectStatus status,
        String recordDigest,
        List<EvidenceRef> evidence,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedDefectReceipt {
            receiptId = uuid(receiptId, "receiptId");
            handle = Objects.requireNonNull(handle, "handle");
            scopeHash = hash(scopeHash, "scopeHash");
            defectDraftHash = hash(defectDraftHash, "defectDraftHash");
            approvalHash = hash(approvalHash, "approvalHash");
            status = Objects.requireNonNull(status, "status");
            recordDigest = hash(recordDigest, "recordDigest");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "verified defect evidence");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            receiptHash = hash(receiptHash, "receiptHash");
        }
    }

    public record RetestReceipt(
        VerifiedRunReceipt runReceipt,
        String defectReceiptHash,
        String fixedCommitHash,
        RetestStatus status,
        Instant createdAt,
        String receiptHash
    ) {
        public RetestReceipt {
            runReceipt = Objects.requireNonNull(runReceipt, "runReceipt");
            defectReceiptHash = hash(defectReceiptHash, "defectReceiptHash");
            fixedCommitHash = commit(fixedCommitHash, "fixedCommitHash");
            status = Objects.requireNonNull(status, "status");
            createdAt = instant(createdAt, "createdAt");
            receiptHash = hash(receiptHash, "receiptHash");
        }
    }

    public record JourneySnapshot(
        UUID journeyId,
        DataScope scope,
        long sequence,
        JourneyStage stage,
        String previousSnapshotHash,
        VerifiedRunReceipt originalRun,
        AnalysisBundle analysis,
        Optional<ReproductionReceipt> reproduction,
        Optional<DefectDraft> defectDraft,
        Optional<DefectApproval> approval,
        Optional<VerifiedDefectReceipt> defectReceipt,
        Optional<RetestReceipt> retestReceipt,
        String lastIdempotencyKey,
        String lastCommandHash,
        Instant createdAt,
        String snapshotHash
    ) {
        public JourneySnapshot {
            journeyId = uuid(journeyId, "journeyId");
            scope = Objects.requireNonNull(scope, "scope");
            if (sequence < 1) {
                throw new IllegalArgumentException("sequence должен быть положительным");
            }
            stage = Objects.requireNonNull(stage, "stage");
            previousSnapshotHash = hash(previousSnapshotHash, "previousSnapshotHash");
            originalRun = Objects.requireNonNull(originalRun, "originalRun");
            analysis = Objects.requireNonNull(analysis, "analysis");
            reproduction = safeOptional(reproduction);
            defectDraft = safeOptional(defectDraft);
            approval = safeOptional(approval);
            defectReceipt = safeOptional(defectReceipt);
            retestReceipt = safeOptional(retestReceipt);
            lastIdempotencyKey = token(lastIdempotencyKey, "lastIdempotencyKey", 160);
            lastCommandHash = hash(lastCommandHash, "lastCommandHash");
            createdAt = instant(createdAt, "createdAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
        }
    }

    public record AnalyzeCommand(
        UUID journeyId,
        DataScope scope,
        UUID originalRunReceiptId,
        RunLocator originalRunLocator,
        String commitHash,
        List<String> expectedTestIds,
        String configurationHash,
        String codeSnapshotHash,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public AnalyzeCommand {
            journeyId = uuid(journeyId, "journeyId");
            scope = Objects.requireNonNull(scope, "scope");
            originalRunReceiptId = uuid(originalRunReceiptId, "originalRunReceiptId");
            originalRunLocator = Objects.requireNonNull(originalRunLocator, "originalRunLocator");
            commitHash = commit(commitHash, "commitHash");
            expectedTestIds = tokens(expectedTestIds, 20_000, "expectedTestIds");
            if (expectedTestIds.isEmpty()) {
                throw new IllegalArgumentException("Анализ требует ожидаемый набор тестов");
            }
            configurationHash = hash(configurationHash, "configurationHash");
            codeSnapshotHash = hash(codeSnapshotHash, "codeSnapshotHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ReproduceCommand(
        JourneySnapshot snapshot,
        UUID requestId,
        UUID runReceiptId,
        String idempotencyKey,
        String configurationHash,
        Instant requestedAt
    ) {
        public ReproduceCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            requestId = uuid(requestId, "requestId");
            runReceiptId = uuid(runReceiptId, "runReceiptId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            configurationHash = hash(configurationHash, "configurationHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ApproveDefectCommand(
        JourneySnapshot snapshot,
        UUID approvalId,
        String idempotencyKey,
        String actorId,
        ApprovalDecision decision,
        EvidenceRef approvalEvidence,
        DefectDraft draft,
        Instant requestedAt
    ) {
        public ApproveDefectCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            approvalId = uuid(approvalId, "approvalId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            actorId = token(actorId, "actorId", 160);
            decision = Objects.requireNonNull(decision, "decision");
            approvalEvidence = Objects.requireNonNull(approvalEvidence, "approvalEvidence");
            draft = Objects.requireNonNull(draft, "draft");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record CreateDefectCommand(
        JourneySnapshot snapshot,
        UUID requestId,
        UUID defectReceiptId,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public CreateDefectCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            requestId = uuid(requestId, "requestId");
            defectReceiptId = uuid(defectReceiptId, "defectReceiptId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record RetestCommand(
        JourneySnapshot snapshot,
        UUID requestId,
        UUID runReceiptId,
        UUID retestReceiptId,
        String idempotencyKey,
        String fixedCommitHash,
        String configurationHash,
        Instant requestedAt
    ) {
        public RetestCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            requestId = uuid(requestId, "requestId");
            runReceiptId = uuid(runReceiptId, "runReceiptId");
            retestReceiptId = uuid(retestReceiptId, "retestReceiptId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            fixedCommitHash = commit(fixedCommitHash, "fixedCommitHash");
            configurationHash = hash(configurationHash, "configurationHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    static String hash(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return normalized;
    }

    static String optionalHash(String value, String field) {
        return value == null || value.isBlank() ? "" : hash(value, field);
    }

    static String commit(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!COMMIT.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-1/SHA-256 коммита");
        }
        return normalized;
    }

    static String token(String value, String field, int maximum) {
        String normalized = text(value, field, maximum);
        if (!TOKEN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " содержит неподдерживаемые символы");
        }
        return normalized;
    }

    static String optionalToken(String value, String field, int maximum) {
        return value == null || value.isBlank() ? "" : token(value, field, maximum);
    }

    static String text(String value, String field, int maximum) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isBlank() || normalized.length() > maximum || normalized.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " должен содержать 1.." + maximum + " символов");
        }
        return normalized;
    }

    static UUID uuid(UUID value, String field) {
        UUID result = Objects.requireNonNull(value, field);
        if (NIL_UUID.equals(result)) {
            throw new IllegalArgumentException(field + " не может быть нулевым UUID");
        }
        return result;
    }

    static Instant instant(Instant value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static int basisPoints(int value, String field) {
        if (value < 0 || value > 10_000) {
            throw new IllegalArgumentException(field + " должен находиться в диапазоне 0..10000");
        }
        return value;
    }

    static List<String> tokens(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> token(value, field, 256)).toList();
        unique(result, field);
        return result;
    }

    static List<String> hashes(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> hash(value, field)).toList();
        unique(result, field);
        return result;
    }

    static List<UUID> uuids(List<UUID> values, int maximum, String field) {
        List<UUID> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<UUID> result = source.stream().map(value -> uuid(value, field)).toList();
        unique(result, field);
        return result;
    }

    static <T, K> List<T> boundedUniqueList(
        List<T> values,
        int maximum,
        Function<T, K> key,
        String field
    ) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " отсутствует или превышает предел " + maximum);
        }
        Set<K> keys = new HashSet<>();
        if (result.stream().map(key).anyMatch(value -> value == null || !keys.add(value))) {
            throw new IllegalArgumentException(field + " содержит дубликаты или пустые ключи");
        }
        return result;
    }

    static <T> Optional<T> safeOptional(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }

    private static <T> void unique(List<T> values, String field) {
        if (new LinkedHashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(field + " содержит дубликаты");
        }
    }
}
