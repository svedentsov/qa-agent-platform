package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Типизированные неизменяемые контракты J2 «изменения кода → регрессия». */
public final class RegressionContracts {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,255}");
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,254}");
    private static final UUID NIL_UUID = new UUID(0L, 0L);

    private RegressionContracts() {
    }

    public enum ChangeKind {
        ADDED, MODIFIED, DELETED, RENAMED, COPIED
    }

    public enum ImpactKind {
        COMPONENT, API_CONTRACT, DATA_SCHEMA, REQUIREMENT, SECURITY_BOUNDARY, TEST_INFRASTRUCTURE, UNKNOWN
    }

    public enum RiskLevel {
        LOW(1), MEDIUM(2), HIGH(3), CRITICAL(4);

        private final int weight;

        RiskLevel(int weight) {
            this.weight = weight;
        }

        public int weight() {
            return weight;
        }
    }

    public enum TestType {
        UNIT, COMPONENT, CONTRACT, INTEGRATION, E2E, SECURITY, PERFORMANCE, UNKNOWN
    }

    public enum SelectionReason {
        DIRECT_FILE_MAPPING,
        DEPENDENCY_MAPPING,
        CONTRACT_MAPPING,
        REQUIREMENT_MAPPING,
        HISTORICAL_FAILURE,
        RISK_FALLBACK,
        MANUAL_MANDATORY
    }

    public enum EvidenceKind {
        SCM_DIFF,
        STATIC_ANALYSIS,
        DEPENDENCY_GRAPH,
        CONTRACT,
        REQUIREMENT,
        TEST_MAPPING,
        TEST_HISTORY,
        COVERAGE,
        APPROVAL,
        CI_RUN,
        ORACLE
    }

    public enum EvidenceIntegrity {
        VERIFIED, UNVERIFIED, UNKNOWN
    }

    public enum PlanStatus {
        READY, NOT_EVALUATED
    }

    public enum EvaluationStatus {
        PASSED, FAILED, NOT_EVALUATED
    }

    public enum CiOutcome {
        SUCCEEDED, FAILED, CANCELLED, TIMED_OUT
    }

    public record CommitBinding(String ref, String commitHash) {
        public CommitBinding {
            ref = RegressionContracts.ref(ref, "ref");
            commitHash = commit(commitHash, "commitHash");
        }
    }

    public record EvidenceRef(
        UUID evidenceId,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        String source,
        String subjectId,
        Instant observedAt
    ) {
        public EvidenceRef {
            evidenceId = uuid(evidenceId, "evidenceId");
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

    public record ChangedFile(
        String path,
        String previousPath,
        ChangeKind kind,
        String patchHash,
        int additions,
        int deletions
    ) {
        public ChangedFile {
            path = repositoryPath(path, "path");
            previousPath = optionalRepositoryPath(previousPath);
            kind = Objects.requireNonNull(kind, "kind");
            patchHash = hash(patchHash, "patchHash");
            if (additions < 0 || deletions < 0) {
                throw new IllegalArgumentException("additions/deletions не могут быть отрицательными");
            }
            if ((kind == ChangeKind.RENAMED || kind == ChangeKind.COPIED) && previousPath.isBlank()) {
                throw new IllegalArgumentException("Переименование и копирование требуют previousPath");
            }
        }
    }

    /** Снимок уже разрешённых SCM-ссылок; сырой пользовательский ref не считается коммитом. */
    public record DiffSnapshot(
        UUID snapshotId,
        UUID workspaceId,
        String repositoryId,
        CommitBinding base,
        CommitBinding head,
        String mergeBaseCommit,
        String diffHash,
        List<ChangedFile> changedFiles,
        List<EvidenceRef> evidence,
        Instant observedAt,
        String snapshotHash
    ) {
        public DiffSnapshot {
            snapshotId = uuid(snapshotId, "snapshotId");
            workspaceId = uuid(workspaceId, "workspaceId");
            repositoryId = token(repositoryId, "repositoryId", 256);
            base = Objects.requireNonNull(base, "base");
            head = Objects.requireNonNull(head, "head");
            mergeBaseCommit = commit(mergeBaseCommit, "mergeBaseCommit");
            diffHash = hash(diffHash, "diffHash");
            changedFiles = boundedUniqueList(changedFiles, 10_000, ChangedFile::path, "changedFiles");
            evidence = boundedUniqueList(evidence, 1_024, EvidenceRef::evidenceId, "diff evidence");
            observedAt = instant(observedAt, "observedAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
        }
    }

    public record UnknownArea(String code, String description, List<String> changedPaths) {
        public UnknownArea {
            code = token(code, "unknownArea.code", 120);
            description = text(description, "unknownArea.description", 1_000);
            changedPaths = paths(changedPaths, 1_000, "unknownArea.changedPaths");
        }
    }

    public record ImpactTarget(
        String targetId,
        ImpactKind kind,
        RiskLevel risk,
        int confidenceBasisPoints,
        List<String> changedPaths,
        List<EvidenceRef> evidence
    ) {
        public ImpactTarget {
            targetId = token(targetId, "targetId", 256);
            kind = Objects.requireNonNull(kind, "kind");
            risk = Objects.requireNonNull(risk, "risk");
            confidenceBasisPoints = basisPoints(confidenceBasisPoints, "confidenceBasisPoints");
            changedPaths = paths(changedPaths, 1_000, "impact.changedPaths");
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "impact evidence");
        }
    }

    public record ChangeImpact(
        String diffSnapshotHash,
        List<ImpactTarget> targets,
        List<UnknownArea> unknownAreas,
        String impactHash
    ) {
        public ChangeImpact {
            diffSnapshotHash = hash(diffSnapshotHash, "diffSnapshotHash");
            targets = boundedUniqueList(targets, 10_000, ImpactTarget::targetId, "impact targets");
            unknownAreas = boundedUniqueList(unknownAreas, 1_000, UnknownArea::code, "unknown areas");
            impactHash = hash(impactHash, "impactHash");
        }
    }

    public record AffectedTest(
        String testId,
        TestType type,
        String sourcePath,
        long estimatedDurationMillis,
        int historicalFailureBasisPoints,
        int flakinessBasisPoints,
        int confidenceBasisPoints,
        RiskLevel risk,
        List<String> impactTargetIds,
        List<String> coveredUnknownAreaCodes,
        Set<SelectionReason> reasons,
        List<EvidenceRef> evidence
    ) {
        public AffectedTest {
            testId = token(testId, "testId", 256);
            type = Objects.requireNonNull(type, "type");
            sourcePath = repositoryPath(sourcePath, "sourcePath");
            if (estimatedDurationMillis < 0 || estimatedDurationMillis > 86_400_000L) {
                throw new IllegalArgumentException("estimatedDurationMillis вне допустимого диапазона");
            }
            historicalFailureBasisPoints = basisPoints(
                historicalFailureBasisPoints,
                "historicalFailureBasisPoints"
            );
            flakinessBasisPoints = basisPoints(flakinessBasisPoints, "flakinessBasisPoints");
            confidenceBasisPoints = basisPoints(confidenceBasisPoints, "confidenceBasisPoints");
            risk = Objects.requireNonNull(risk, "risk");
            impactTargetIds = tokens(impactTargetIds, 1_000, "impactTargetIds");
            coveredUnknownAreaCodes = tokens(
                coveredUnknownAreaCodes,
                1_000,
                "coveredUnknownAreaCodes"
            );
            reasons = immutableEnumSet(reasons, "selection reasons");
            if (reasons.isEmpty()) {
                throw new IllegalArgumentException("Затронутый тест должен иметь причину выбора");
            }
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "test evidence");
        }

        public boolean mandatory() {
            return reasons.contains(SelectionReason.MANUAL_MANDATORY)
                || reasons.contains(SelectionReason.RISK_FALLBACK);
        }
    }

    public record AffectedTestSet(
        String diffSnapshotHash,
        String impactHash,
        List<AffectedTest> tests,
        List<UnknownArea> unknownAreas,
        String testSetHash
    ) {
        public AffectedTestSet {
            diffSnapshotHash = hash(diffSnapshotHash, "diffSnapshotHash");
            impactHash = hash(impactHash, "impactHash");
            tests = boundedUniqueList(tests, 50_000, AffectedTest::testId, "affected tests");
            unknownAreas = boundedUniqueList(unknownAreas, 1_000, UnknownArea::code, "test unknown areas");
            testSetHash = hash(testSetHash, "testSetHash");
        }
    }

    public record PrioritizedTest(
        String testId,
        int rank,
        int score,
        boolean mandatory,
        Set<SelectionReason> reasons,
        List<String> evidenceHashes
    ) {
        public PrioritizedTest {
            testId = token(testId, "testId", 256);
            if (rank < 1 || score < 0) {
                throw new IllegalArgumentException("rank должен быть положительным, score — неотрицательным");
            }
            reasons = immutableEnumSet(reasons, "prioritized reasons");
            evidenceHashes = hashes(evidenceHashes, 256, "evidenceHashes");
        }
    }

    public record RegressionPlan(
        String diffSnapshotHash,
        String impactHash,
        String affectedTestSetHash,
        String algorithmVersion,
        PlanStatus status,
        String reasonCode,
        List<PrioritizedTest> selectedTests,
        String selectedTestSetHash,
        Instant plannedAt,
        String planHash
    ) {
        public RegressionPlan {
            diffSnapshotHash = hash(diffSnapshotHash, "diffSnapshotHash");
            impactHash = hash(impactHash, "impactHash");
            affectedTestSetHash = hash(affectedTestSetHash, "affectedTestSetHash");
            algorithmVersion = token(algorithmVersion, "algorithmVersion", 80);
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            selectedTests = boundedUniqueList(selectedTests, 10_000, PrioritizedTest::testId, "selected tests");
            selectedTestSetHash = hash(selectedTestSetHash, "selectedTestSetHash");
            plannedAt = instant(plannedAt, "plannedAt");
            planHash = hash(planHash, "planHash");
            if (status == PlanStatus.READY && selectedTests.isEmpty()) {
                throw new IllegalArgumentException("READY-план обязан содержать тесты");
            }
            if (status == PlanStatus.NOT_EVALUATED && !selectedTests.isEmpty()) {
                throw new IllegalArgumentException("NOT_EVALUATED-план не запускает неподтверждённый набор");
            }
        }
    }

    public record SelectionOracle(
        String oracleId,
        String diffSnapshotHash,
        Set<String> relevantTestIds,
        Set<String> evaluatedUniverse,
        List<EvidenceRef> evidence,
        String oracleHash
    ) {
        public SelectionOracle {
            oracleId = token(oracleId, "oracleId", 160);
            diffSnapshotHash = hash(diffSnapshotHash, "diffSnapshotHash");
            relevantTestIds = immutableTokenSet(relevantTestIds, 50_000, "relevantTestIds");
            evaluatedUniverse = immutableTokenSet(evaluatedUniverse, 100_000, "evaluatedUniverse");
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "oracle evidence");
            oracleHash = hash(oracleHash, "oracleHash");
            if (!evaluatedUniverse.containsAll(relevantTestIds)) {
                throw new IllegalArgumentException("Эталонные тесты должны входить в проверенную вселенную");
            }
        }
    }

    public record MetricValue(boolean evaluated, int basisPoints) {
        public MetricValue {
            if (evaluated) {
                basisPoints = RegressionContracts.basisPoints(basisPoints, "metric basisPoints");
            } else if (basisPoints != 0) {
                throw new IllegalArgumentException("Неоценённая метрика должна иметь нулевое техническое значение");
            }
        }

        public static MetricValue notEvaluated() {
            return new MetricValue(false, 0);
        }

        public static MetricValue measured(int basisPoints) {
            return new MetricValue(true, basisPoints);
        }
    }

    public record RegressionEvaluation(
        EvaluationStatus status,
        String reasonCode,
        MetricValue recall,
        MetricValue precision,
        int truePositives,
        int falsePositives,
        int falseNegatives,
        int targetRecallBasisPoints,
        int targetPrecisionBasisPoints,
        List<EvidenceRef> evidence,
        String evaluationHash
    ) {
        public RegressionEvaluation {
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            recall = Objects.requireNonNull(recall, "recall");
            precision = Objects.requireNonNull(precision, "precision");
            if (truePositives < 0 || falsePositives < 0 || falseNegatives < 0) {
                throw new IllegalArgumentException("Счётчики оценки не могут быть отрицательными");
            }
            targetRecallBasisPoints = basisPoints(targetRecallBasisPoints, "targetRecallBasisPoints");
            targetPrecisionBasisPoints = basisPoints(targetPrecisionBasisPoints, "targetPrecisionBasisPoints");
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "evaluation evidence");
            evaluationHash = hash(evaluationHash, "evaluationHash");
            if (status == EvaluationStatus.NOT_EVALUATED && (recall.evaluated() || precision.evaluated())) {
                throw new IllegalArgumentException("NOT_EVALUATED не может содержать измеренные метрики");
            }
            if (status != EvaluationStatus.NOT_EVALUATED && (!recall.evaluated() || !precision.evaluated())) {
                throw new IllegalArgumentException("Итоговая оценка требует обе измеренные метрики");
            }
        }
    }

    public record RegressionAssessment(
        UUID journeyId,
        UUID workspaceId,
        String idempotencyKey,
        DiffSnapshot diff,
        ChangeImpact impact,
        AffectedTestSet affectedTests,
        RegressionPlan plan,
        RegressionEvaluation evaluation,
        Instant createdAt,
        String assessmentHash
    ) {
        public RegressionAssessment {
            journeyId = uuid(journeyId, "journeyId");
            workspaceId = uuid(workspaceId, "workspaceId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            diff = Objects.requireNonNull(diff, "diff");
            impact = Objects.requireNonNull(impact, "impact");
            affectedTests = Objects.requireNonNull(affectedTests, "affectedTests");
            plan = Objects.requireNonNull(plan, "plan");
            evaluation = Objects.requireNonNull(evaluation, "evaluation");
            createdAt = instant(createdAt, "createdAt");
            assessmentHash = hash(assessmentHash, "assessmentHash");
            if (!workspaceId.equals(diff.workspaceId())) {
                throw new IllegalArgumentException("Снимок diff относится к другому workspace");
            }
        }
    }

    public record PrepareCommand(
        UUID journeyId,
        UUID workspaceId,
        String repositoryId,
        String baseRef,
        String baseCommit,
        String headRef,
        String headCommit,
        String contextEvidenceHash,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public PrepareCommand {
            journeyId = uuid(journeyId, "journeyId");
            workspaceId = uuid(workspaceId, "workspaceId");
            repositoryId = token(repositoryId, "repositoryId", 256);
            baseRef = ref(baseRef, "baseRef");
            baseCommit = commit(baseCommit, "baseCommit");
            headRef = ref(headRef, "headRef");
            headCommit = commit(headCommit, "headCommit");
            contextEvidenceHash = hash(contextEvidenceHash, "contextEvidenceHash");
            if (baseCommit.equals(headCommit)) {
                throw new IllegalArgumentException("baseCommit and headCommit must differ");
            }
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ScmDiffRequest(
        UUID workspaceId,
        String repositoryId,
        String baseRef,
        String baseCommit,
        String headRef,
        String headCommit,
        String contextEvidenceHash,
        Instant requestedAt
    ) {
        public ScmDiffRequest {
            workspaceId = uuid(workspaceId, "workspaceId");
            repositoryId = token(repositoryId, "repositoryId", 256);
            baseRef = ref(baseRef, "baseRef");
            baseCommit = commit(baseCommit, "baseCommit");
            headRef = ref(headRef, "headRef");
            headCommit = commit(headCommit, "headCommit");
            contextEvidenceHash = hash(contextEvidenceHash, "contextEvidenceHash");
            if (baseCommit.equals(headCommit)) {
                throw new IllegalArgumentException("baseCommit and headCommit must differ");
            }
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    /** Exact immutable target that a trusted server must approve before a J2 CI run. */
    public record CiApprovalTarget(
        String scopeHash,
        UUID workspaceId,
        UUID journeyId,
        UUID ciStepId,
        UUID ciRequestId,
        String ciIdempotencyKey,
        String assessmentHash,
        String regressionPlanHash,
        String selectedTestSetHash,
        String ciConfigurationHash,
        String targetHash
    ) {
        public CiApprovalTarget {
            scopeHash = hash(scopeHash, "scopeHash");
            workspaceId = uuid(workspaceId, "workspaceId");
            journeyId = uuid(journeyId, "journeyId");
            ciStepId = uuid(ciStepId, "ciStepId");
            ciRequestId = uuid(ciRequestId, "ciRequestId");
            ciIdempotencyKey = token(ciIdempotencyKey, "ciIdempotencyKey", 160);
            assessmentHash = hash(assessmentHash, "assessmentHash");
            regressionPlanHash = hash(regressionPlanHash, "regressionPlanHash");
            selectedTestSetHash = hash(selectedTestSetHash, "selectedTestSetHash");
            ciConfigurationHash = hash(ciConfigurationHash, "ciConfigurationHash");
            targetHash = hash(targetHash, "targetHash");
        }
    }

    /** Raw server-issued claim. It is never trusted until the approval verifier confirms it. */
    public record ServerCiApprovalClaim(
        UUID approvalId,
        CiApprovalTarget target,
        String authorityId,
        String approvedBy,
        String approvalTokenHash,
        EvidenceRef evidence,
        Instant approvedAt,
        Instant expiresAt
    ) {
        public ServerCiApprovalClaim {
            approvalId = uuid(approvalId, "approvalId");
            target = Objects.requireNonNull(target, "target");
            authorityId = token(authorityId, "authorityId", 160);
            approvedBy = text(approvedBy, "approvedBy", 160);
            approvalTokenHash = hash(approvalTokenHash, "approvalTokenHash");
            evidence = Objects.requireNonNull(evidence, "evidence");
            approvedAt = instant(approvedAt, "approvedAt");
            expiresAt = instant(expiresAt, "expiresAt");
            if (evidence.kind() != EvidenceKind.APPROVAL) {
                throw new IllegalArgumentException("CI approval claim requires APPROVAL evidence");
            }
            if (!expiresAt.isAfter(approvedAt)) {
                throw new IllegalArgumentException("CI approval expiry must be after approval time");
            }
        }
    }

    /** Result independently re-read and verified by the trusted server-side approval adapter. */
    public record VerifiedCiApproval(
        ServerCiApprovalClaim claim,
        String verifierId,
        Instant verifiedAt,
        String approvalHash
    ) {
        public VerifiedCiApproval {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = instant(verifiedAt, "verifiedAt");
            approvalHash = hash(approvalHash, "approvalHash");
            if (verifiedAt.isBefore(claim.approvedAt()) || !verifiedAt.isBefore(claim.expiresAt())) {
                throw new IllegalArgumentException("CI approval verification time is outside its validity window");
            }
        }
    }

    public record CiRunBinding(
        UUID workspaceId,
        String diffSnapshotHash,
        String baseCommit,
        String headCommit,
        String assessmentHash,
        String regressionPlanHash,
        String selectedTestSetHash,
        String approvalTargetHash,
        String approvalHash,
        String ciConfigurationHash,
        String bindingHash
    ) {
        public CiRunBinding {
            workspaceId = uuid(workspaceId, "workspaceId");
            diffSnapshotHash = hash(diffSnapshotHash, "diffSnapshotHash");
            baseCommit = commit(baseCommit, "baseCommit");
            headCommit = commit(headCommit, "headCommit");
            assessmentHash = hash(assessmentHash, "assessmentHash");
            regressionPlanHash = hash(regressionPlanHash, "regressionPlanHash");
            selectedTestSetHash = hash(selectedTestSetHash, "selectedTestSetHash");
            approvalTargetHash = hash(approvalTargetHash, "approvalTargetHash");
            approvalHash = hash(approvalHash, "approvalHash");
            ciConfigurationHash = hash(ciConfigurationHash, "ciConfigurationHash");
            bindingHash = hash(bindingHash, "bindingHash");
        }
    }

    public record CiRunRequest(
        UUID requestId,
        String idempotencyKey,
        CiRunBinding binding,
        List<String> orderedTestIds,
        Instant requestedAt
    ) {
        public CiRunRequest {
            requestId = uuid(requestId, "requestId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            binding = Objects.requireNonNull(binding, "binding");
            orderedTestIds = tokens(orderedTestIds, 10_000, "orderedTestIds");
            if (orderedTestIds.isEmpty()) {
                throw new IllegalArgumentException("Запрос CI должен содержать точный набор тестов");
            }
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record CiRunHandle(
        String provider,
        String project,
        String pipeline,
        String externalRunId,
        int attempt,
        String requestBindingHash,
        Instant acceptedAt
    ) {
        public CiRunHandle {
            provider = token(provider, "provider", 80);
            project = token(project, "project", 256);
            pipeline = token(pipeline, "pipeline", 256);
            externalRunId = token(externalRunId, "externalRunId", 256);
            if (attempt < 1) {
                throw new IllegalArgumentException("attempt должен быть положительным");
            }
            requestBindingHash = hash(requestBindingHash, "requestBindingHash");
            acceptedAt = instant(acceptedAt, "acceptedAt");
        }
    }

    /** Запись, повторно прочитанная из авторитетного API CI, а не из ответа worker-а. */
    public record AuthoritativeCiRun(
        CiRunHandle handle,
        CiRunBinding binding,
        List<String> executedTestIds,
        CiOutcome outcome,
        int exitCode,
        Instant startedAt,
        Instant finishedAt,
        String resultDigest,
        List<EvidenceRef> evidence,
        Instant fetchedAt
    ) {
        public AuthoritativeCiRun {
            handle = Objects.requireNonNull(handle, "handle");
            binding = Objects.requireNonNull(binding, "binding");
            executedTestIds = tokens(executedTestIds, 10_000, "executedTestIds");
            outcome = Objects.requireNonNull(outcome, "outcome");
            if (outcome == CiOutcome.SUCCEEDED && exitCode != 0) {
                throw new IllegalArgumentException("Успешный CI-прогон обязан иметь exitCode 0");
            }
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            fetchedAt = instant(fetchedAt, "fetchedAt");
            if (finishedAt.isBefore(startedAt) || fetchedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Временная последовательность CI-квитанции нарушена");
            }
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "CI evidence");
        }
    }

    public record VerifiedCiReceipt(
        UUID receiptId,
        UUID journeyId,
        CiRunHandle handle,
        CiRunBinding binding,
        List<String> executedTestIds,
        CiOutcome outcome,
        int exitCode,
        String resultDigest,
        List<EvidenceRef> evidence,
        String verifierId,
        Instant startedAt,
        Instant finishedAt,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedCiReceipt {
            receiptId = uuid(receiptId, "receiptId");
            journeyId = uuid(journeyId, "journeyId");
            handle = Objects.requireNonNull(handle, "handle");
            binding = Objects.requireNonNull(binding, "binding");
            executedTestIds = tokens(executedTestIds, 10_000, "executedTestIds");
            outcome = Objects.requireNonNull(outcome, "outcome");
            if (outcome == CiOutcome.SUCCEEDED && exitCode != 0) {
                throw new IllegalArgumentException("Успешная проверенная CI-квитанция обязана иметь exitCode 0");
            }
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 256, EvidenceRef::evidenceId, "verified CI evidence");
            verifierId = token(verifierId, "verifierId", 160);
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            if (finishedAt.isBefore(startedAt) || verifiedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Временная последовательность проверенной CI-квитанции нарушена");
            }
            receiptHash = hash(receiptHash, "receiptHash");
        }
    }

    public record CiExecutionCommand(
        UUID journeyId,
        UUID requestId,
        UUID receiptId,
        UUID ciStepId,
        String idempotencyKey,
        String scopeHash,
        String ciConfigurationHash,
        RegressionAssessment assessment,
        ServerCiApprovalClaim approvalClaim,
        Instant requestedAt
    ) {
        public CiExecutionCommand {
            journeyId = uuid(journeyId, "journeyId");
            requestId = uuid(requestId, "requestId");
            receiptId = uuid(receiptId, "receiptId");
            ciStepId = uuid(ciStepId, "ciStepId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            scopeHash = hash(scopeHash, "scopeHash");
            ciConfigurationHash = hash(ciConfigurationHash, "ciConfigurationHash");
            assessment = Objects.requireNonNull(assessment, "assessment");
            approvalClaim = Objects.requireNonNull(approvalClaim, "approvalClaim");
            requestedAt = instant(requestedAt, "requestedAt");
            if (!journeyId.equals(assessment.journeyId())) {
                throw new IllegalArgumentException("CI-команда относится к другому J2 assessment");
            }
            if (requestedAt.isBefore(assessment.createdAt())) {
                throw new IllegalArgumentException("CI-команда не может предшествовать регрессионной оценке");
            }
            CiApprovalTarget target = approvalClaim.target();
            if (!scopeHash.equals(target.scopeHash())
                || !assessment.workspaceId().equals(target.workspaceId())
                || !journeyId.equals(target.journeyId())
                || !ciStepId.equals(target.ciStepId())
                || !requestId.equals(target.ciRequestId())
                || !idempotencyKey.equals(target.ciIdempotencyKey())
                || !assessment.assessmentHash().equals(target.assessmentHash())
                || !assessment.plan().planHash().equals(target.regressionPlanHash())
                || !assessment.plan().selectedTestSetHash().equals(target.selectedTestSetHash())
                || !ciConfigurationHash.equals(target.ciConfigurationHash())) {
                throw new IllegalArgumentException("CI_APPROVAL_TARGET_BINDING_MISMATCH");
            }
            if (requestedAt.isBefore(approvalClaim.approvedAt())
                || !requestedAt.isBefore(approvalClaim.expiresAt())) {
                throw new IllegalArgumentException("CI_APPROVAL_TIME_WINDOW_INVALID");
            }
        }
    }

    static String hash(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return normalized;
    }

    static String commit(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!COMMIT.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-1/SHA-256 коммитом");
        }
        return normalized;
    }

    static String token(String value, String field, int maxLength) {
        String normalized = text(value, field, maxLength);
        if (!TOKEN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " содержит неподдерживаемые символы");
        }
        return normalized;
    }

    static String ref(String value, String field) {
        String normalized = text(value, field, 255);
        if (!REF.matcher(normalized).matches()
            || normalized.startsWith("-")
            || normalized.contains("..")
            || normalized.contains("//")
            || normalized.endsWith("/")
            || normalized.endsWith(".")
            || normalized.toLowerCase(Locale.ROOT).endsWith(".lock")) {
            throw new IllegalArgumentException(field + " содержит небезопасную SCM-ссылку");
        }
        return normalized;
    }

    static int basisPoints(int value, String field) {
        if (value < 0 || value > 10_000) {
            throw new IllegalArgumentException(field + " должен находиться в диапазоне 0..10000");
        }
        return value;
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

    static String text(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isBlank() || result.length() > maxLength || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " должен содержать 1.." + maxLength + " символов");
        }
        return result;
    }

    private static String repositoryPath(String value, String field) {
        String normalized = text(value, field, 1_024).replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains(":") || normalized.contains("//")) {
            throw new IllegalArgumentException(field + " должен быть относительным путём репозитория");
        }
        for (String segment : normalized.split("/")) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException(field + " содержит небезопасный сегмент пути");
            }
        }
        return normalized;
    }

    private static String optionalRepositoryPath(String value) {
        return value == null || value.isBlank() ? "" : repositoryPath(value, "previousPath");
    }

    private static List<String> paths(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> repositoryPath(value, field)).toList();
        if (new HashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException(field + " содержит дубликаты");
        }
        return result;
    }

    private static List<String> tokens(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> token(value, field, 256)).toList();
        if (new HashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException(field + " содержит дубликаты");
        }
        return result;
    }

    private static List<String> hashes(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> hash(value, field)).toList();
        if (new HashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException(field + " содержит дубликаты");
        }
        return result;
    }

    private static Set<String> immutableTokenSet(Set<String> values, int maximum, String field) {
        Set<String> source = values == null ? Set.of() : values;
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        source.forEach(value -> result.add(token(value, field, 256)));
        return Set.copyOf(result);
    }

    private static <E extends Enum<E>> Set<E> immutableEnumSet(Set<E> values, String field) {
        Set<E> result = Set.copyOf(values == null ? Set.of() : values);
        if (result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " содержит null");
        }
        return result;
    }

    private static <T, K> List<T> boundedUniqueList(
        List<T> values,
        int maximum,
        java.util.function.Function<T, K> key,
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
}
