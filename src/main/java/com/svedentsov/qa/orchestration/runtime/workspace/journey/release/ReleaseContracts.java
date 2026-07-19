package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Типизированные документы J7 «неизменяемые доказательства → решение о выпуске». */
public final class ReleaseContracts {

    public static final String ZERO_SHA256 = "0".repeat(64);
    public static final String EMPTY_SHA256 =
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern REVISION = Pattern.compile("(?:[0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]*");

    private ReleaseContracts() {
    }

    public enum JourneySource {
        J1_REQUIREMENTS,
        J2_REGRESSION,
        J3_DEFECT_RETEST,
        J4_EXPLORATORY_UI,
        J5_SECURITY,
        J6_TEST_DATA
    }

    public enum ReadStatus {
        PRESENT,
        MISSING,
        UNAVAILABLE
    }

    public enum EvidenceIntegrity {
        VERIFIED,
        INVALID,
        UNKNOWN
    }

    public enum EvidenceEvaluation {
        PASSED,
        WARNING,
        FAILED,
        UNKNOWN
    }

    public enum EvidenceKind {
        J1_REQUIREMENT_COVERAGE(JourneySource.J1_REQUIREMENTS),
        J1_TMS_PUBLICATION(JourneySource.J1_REQUIREMENTS),
        J2_REGRESSION_ASSESSMENT(JourneySource.J2_REGRESSION),
        J2_CI_RECEIPT(JourneySource.J2_REGRESSION),
        J3_FAILURE_TRIAGE(JourneySource.J3_DEFECT_RETEST),
        J3_DEFECT_RETEST_STATUS(JourneySource.J3_DEFECT_RETEST),
        J4_EXPLORATORY_RUN(JourneySource.J4_EXPLORATORY_UI),
        J4_HUMAN_FINDING_REVIEW(JourneySource.J4_EXPLORATORY_UI),
        J5_SECURITY_ASSESSMENT(JourneySource.J5_SECURITY),
        J5_SANDBOX_RECEIPT(JourneySource.J5_SECURITY),
        J6_PRIVACY_VALIDATION(JourneySource.J6_TEST_DATA),
        J6_RETENTION_CLEANUP(JourneySource.J6_TEST_DATA);

        private final JourneySource source;

        EvidenceKind(JourneySource source) {
            this.source = source;
        }

        public JourneySource source() {
            return source;
        }
    }

    public enum QualityDimension {
        REQUIREMENTS,
        COVERAGE,
        REGRESSION,
        DEFECTS,
        EXPLORATORY,
        SECURITY,
        PERFORMANCE,
        PRIVACY
    }

    public enum SignalState {
        PASS,
        WARN,
        FAIL,
        UNKNOWN
    }

    public enum SignalSeverity {
        INFO(0),
        LOW(1),
        MEDIUM(2),
        HIGH(3),
        CRITICAL(4),
        BLOCKER(5);

        private final int rank;

        SignalSeverity(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }

    public enum ReleaseOutcome {
        GO,
        NO_GO,
        CONDITIONAL,
        NOT_EVALUATED
    }

    public enum ReasonCode {
        POLICY_UNKNOWN,
        SOURCE_MISSING,
        SOURCE_UNAVAILABLE,
        SOURCE_BINDING_MISMATCH,
        BUNDLE_HASH_INVALID,
        VERSION_HASH_INVALID,
        EVIDENCE_INTEGRITY_UNKNOWN,
        EVIDENCE_INTEGRITY_INVALID,
        EVIDENCE_STALE,
        EVIDENCE_FROM_FUTURE,
        REQUIRED_ARTIFACT_MISSING,
        REQUIRED_DIMENSION_MISSING,
        SIGNAL_UNKNOWN,
        DENOMINATOR_MISSING,
        CONTRADICTION,
        BLOCKING_FAILURE,
        NON_BLOCKING_CONCERN,
        ALL_GATES_PASSED
    }

    public enum ReviewDisposition {
        ACKNOWLEDGED,
        REJECTED
    }

    public enum AuthorityRole {
        QA_LEAD,
        RISK_OWNER
    }

    public enum ExceptionType {
        TEMPORARY_RISK_ACCEPTANCE
    }

    public enum ExceptionDisposition {
        CONDITIONALLY_AUTHORIZED
    }

    public enum SanitizationStatus {
        CLEAN,
        REDACTED
    }

    public record ReleaseScope(
        String tenantId,
        UUID projectId,
        UUID workspaceId,
        UUID taskBoardId,
        UUID taskId,
        String releaseId,
        String releaseVersion,
        String candidateId,
        String environment,
        String sourceRevision
    ) {
        public ReleaseScope {
            tenantId = token(tenantId, "tenantId", 120);
            projectId = id(projectId, "projectId");
            workspaceId = id(workspaceId, "workspaceId");
            taskBoardId = id(taskBoardId, "taskBoardId");
            taskId = id(taskId, "taskId");
            releaseId = token(releaseId, "releaseId", 160);
            releaseVersion = token(releaseVersion, "releaseVersion", 120);
            candidateId = token(candidateId, "candidateId", 160);
            environment = token(environment, "environment", 80);
            sourceRevision = sourceRevision == null ? "" : sourceRevision.strip().toLowerCase(Locale.ROOT);
            if (!REVISION.matcher(sourceRevision).matches()) {
                throw new IllegalArgumentException("sourceRevision не является точной ревизией");
            }
        }
    }

    /** Текст уже очищен; контрольная сумма квитанции очистки обязательна. */
    public record SanitizedText(String value, SanitizationStatus status, String scannerReceiptHash) {
        public SanitizedText {
            value = text(value, "value", 4_000);
            status = Objects.requireNonNull(status, "status");
            scannerReceiptHash = proofHash(scannerReceiptHash, "scannerReceiptHash");
        }
    }

    public record EvidenceQuery(
        ReleaseScope scope,
        Instant asOf,
        String policyVersion,
        String queryHash
    ) {
        public EvidenceQuery {
            scope = Objects.requireNonNull(scope, "scope");
            asOf = Objects.requireNonNull(asOf, "asOf");
            policyVersion = token(policyVersion, "policyVersion", 80);
            queryHash = sha256(queryHash, "queryHash");
        }
    }

    public record EvidenceVersion(
        int schemaVersion,
        String contractId,
        int contractVersion,
        long recordVersion,
        String contentHash,
        String versionHash
    ) {
        public EvidenceVersion {
            if (schemaVersion < 1 || schemaVersion > 10_000
                || contractVersion < 1 || contractVersion > 10_000 || recordVersion < 1) {
                throw new IllegalArgumentException("Версия доказательства вне допустимого диапазона");
            }
            contractId = token(contractId, "contractId", 160);
            contentHash = sha256(contentHash, "contentHash");
            versionHash = sha256(versionHash, "versionHash");
        }
    }

    /** UNKNOWN обязан явно показывать отсутствующий знаменатель, а не изображать идеальную метрику. */
    public record QualitySignal(
        String signalId,
        String factKey,
        QualityDimension dimension,
        SignalState state,
        SignalSeverity severity,
        long numerator,
        long denominator,
        Integer actualBasisPoints,
        Integer requiredBasisPoints,
        String observedValueHash
    ) {
        public QualitySignal {
            signalId = token(signalId, "signalId", 160);
            factKey = token(factKey, "factKey", 200);
            dimension = Objects.requireNonNull(dimension, "dimension");
            state = Objects.requireNonNull(state, "state");
            severity = Objects.requireNonNull(severity, "severity");
            if (state == SignalState.UNKNOWN) {
                if (numerator != 0 || denominator != 0
                    || actualBasisPoints != null || requiredBasisPoints != null) {
                    throw new IllegalArgumentException("UNKNOWN-сигнал не может содержать выдуманную метрику");
                }
            } else {
                if (denominator <= 0 || numerator < 0 || numerator > denominator
                    || actualBasisPoints == null || requiredBasisPoints == null
                    || actualBasisPoints < 0 || actualBasisPoints > 10_000
                    || requiredBasisPoints < 0 || requiredBasisPoints > 10_000) {
                    throw new IllegalArgumentException("Оценённый сигнал обязан иметь знаменатель и метрику");
                }
            }
            observedValueHash = sha256(observedValueHash, "observedValueHash");
        }
    }

    public record EvidenceArtifact(
        UUID artifactId,
        EvidenceKind kind,
        String immutableRef,
        EvidenceVersion version,
        EvidenceIntegrity integrity,
        EvidenceEvaluation evaluation,
        Instant capturedAt,
        Instant validUntil,
        List<QualitySignal> signals
    ) {
        public EvidenceArtifact {
            artifactId = id(artifactId, "artifactId");
            kind = Objects.requireNonNull(kind, "kind");
            immutableRef = ReleaseContracts.immutableRef(immutableRef);
            version = Objects.requireNonNull(version, "version");
            integrity = Objects.requireNonNull(integrity, "integrity");
            evaluation = Objects.requireNonNull(evaluation, "evaluation");
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            validUntil = Objects.requireNonNull(validUntil, "validUntil");
            if (!validUntil.isAfter(capturedAt)) {
                throw new IllegalArgumentException("validUntil должен быть позже capturedAt");
            }
            signals = sortedUnique(signals, 256, QualitySignal::signalId, "signals");
            if (signals.isEmpty()) {
                throw new IllegalArgumentException("Доказательство обязано содержать измеряемый сигнал");
            }
        }
    }

    public record JourneyEvidenceBundle(
        JourneySource source,
        UUID bundleId,
        String releaseBindingHash,
        String sourceWatermark,
        List<EvidenceArtifact> artifacts,
        Instant capturedAt,
        String bundleHash
    ) {
        public JourneyEvidenceBundle {
            source = Objects.requireNonNull(source, "source");
            bundleId = id(bundleId, "bundleId");
            releaseBindingHash = sha256(releaseBindingHash, "releaseBindingHash");
            sourceWatermark = token(sourceWatermark, "sourceWatermark", 200);
            artifacts = sortedUnique(artifacts, 512, EvidenceArtifact::artifactId, "artifacts");
            boolean foreignKind = false;
            for (EvidenceArtifact artifact : artifacts) {
                foreignKind = foreignKind || artifact.kind().source() != source;
            }
            if (artifacts.isEmpty() || foreignKind) {
                throw new IllegalArgumentException("Пакет пуст или содержит доказательство другого сценария");
            }
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            bundleHash = sha256(bundleHash, "bundleHash");
        }
    }

    public record EvidenceReadResult(
        JourneySource source,
        ReadStatus status,
        JourneyEvidenceBundle bundle,
        Instant observedAt,
        String reasonCode
    ) {
        public EvidenceReadResult {
            source = Objects.requireNonNull(source, "source");
            status = Objects.requireNonNull(status, "status");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            reasonCode = token(reasonCode, "reasonCode", 120);
            if ((status == ReadStatus.PRESENT) != (bundle != null)) {
                throw new IllegalArgumentException("PRESENT обязан содержать пакет, другие состояния — нет");
            }
            if (bundle != null && bundle.source() != source) {
                throw new IllegalArgumentException("Источник ответа не совпадает с пакетом");
            }
        }

        public static EvidenceReadResult missing(JourneySource source, Instant observedAt) {
            return new EvidenceReadResult(source, ReadStatus.MISSING, null, observedAt, "MISSING");
        }

        public static EvidenceReadResult unavailable(JourneySource source, Instant observedAt) {
            return new EvidenceReadResult(source, ReadStatus.UNAVAILABLE, null, observedAt, "UNAVAILABLE");
        }
    }

    public record SnapshotIssue(
        ReasonCode code,
        JourneySource source,
        UUID artifactId,
        String signalId
    ) {
        public SnapshotIssue {
            code = Objects.requireNonNull(code, "code");
            if (artifactId != null) {
                artifactId = id(artifactId, "artifactId");
            }
            if (signalId != null) {
                signalId = token(signalId, "signalId", 160);
            }
        }

        public String stableKey() {
            return code + ":" + source + ":" + artifactId + ":" + signalId;
        }
    }

    public record EvidenceContradiction(
        String factKey,
        UUID leftArtifactId,
        UUID rightArtifactId,
        String leftValueHash,
        String rightValueHash
    ) {
        public EvidenceContradiction {
            factKey = token(factKey, "factKey", 200);
            leftArtifactId = id(leftArtifactId, "leftArtifactId");
            rightArtifactId = id(rightArtifactId, "rightArtifactId");
            if (leftArtifactId.equals(rightArtifactId)) {
                throw new IllegalArgumentException("Противоречие требует два разных доказательства");
            }
            leftValueHash = sha256(leftValueHash, "leftValueHash");
            rightValueHash = sha256(rightValueHash, "rightValueHash");
            if (leftValueHash.equals(rightValueHash)) {
                throw new IllegalArgumentException("Одинаковые значения не образуют противоречие");
            }
        }

        public String stableKey() {
            return factKey + ":" + leftArtifactId + ":" + rightArtifactId;
        }
    }

    public record ReleaseEvidenceSnapshot(
        UUID snapshotId,
        ReleaseScope scope,
        String policyVersion,
        Instant asOf,
        List<EvidenceReadResult> reads,
        List<SnapshotIssue> issues,
        List<EvidenceContradiction> contradictions,
        String snapshotHash,
        String idempotencyKey
    ) {
        public ReleaseEvidenceSnapshot {
            snapshotId = id(snapshotId, "snapshotId");
            scope = Objects.requireNonNull(scope, "scope");
            policyVersion = token(policyVersion, "policyVersion", 80);
            asOf = Objects.requireNonNull(asOf, "asOf");
            reads = sortedUnique(reads, JourneySource.values().length, value -> value.source().name(), "reads");
            issues = sortedUnique(issues, 4_096, SnapshotIssue::stableKey, "issues");
            contradictions = sortedUnique(
                contradictions, 2_048, EvidenceContradiction::stableKey, "contradictions");
            snapshotHash = sha256(snapshotHash, "snapshotHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record DimensionSummary(
        QualityDimension dimension,
        int passed,
        int warned,
        int failed,
        int unknown
    ) {
        public DimensionSummary {
            dimension = Objects.requireNonNull(dimension, "dimension");
            if (passed < 0 || warned < 0 || failed < 0 || unknown < 0
                || passed + warned + failed + unknown == 0) {
                throw new IllegalArgumentException("Сводка измерения пуста или отрицательна");
            }
        }
    }

    public record DecisionReason(
        ReasonCode code,
        JourneySource source,
        UUID artifactId,
        String signalId
    ) {
        public DecisionReason {
            code = Objects.requireNonNull(code, "code");
            if (artifactId != null) {
                artifactId = id(artifactId, "artifactId");
            }
            if (signalId != null) {
                signalId = token(signalId, "signalId", 160);
            }
        }

        public String stableKey() {
            return code + ":" + source + ":" + artifactId + ":" + signalId;
        }
    }

    public record ReleaseGateDecision(
        UUID decisionId,
        UUID snapshotId,
        String snapshotHash,
        ReleaseScope scope,
        String policyVersion,
        ReleaseOutcome outcome,
        List<DecisionReason> reasons,
        List<DimensionSummary> dimensions,
        List<String> blockingSignalIds,
        List<String> waivableBlockingSignalIds,
        Instant decidedAt,
        String decisionHash,
        String idempotencyKey
    ) {
        public ReleaseGateDecision {
            decisionId = id(decisionId, "decisionId");
            snapshotId = id(snapshotId, "snapshotId");
            snapshotHash = sha256(snapshotHash, "snapshotHash");
            scope = Objects.requireNonNull(scope, "scope");
            policyVersion = token(policyVersion, "policyVersion", 80);
            outcome = Objects.requireNonNull(outcome, "outcome");
            reasons = sortedUnique(reasons, 8_192, DecisionReason::stableKey, "reasons");
            if (reasons.isEmpty()) {
                throw new IllegalArgumentException("Решение обязано объяснить результат");
            }
            dimensions = sortedUnique(dimensions, QualityDimension.values().length,
                value -> value.dimension().name(), "dimensions");
            blockingSignalIds = sortedUniqueStrings(blockingSignalIds, 2_048, "blockingSignalIds");
            waivableBlockingSignalIds = sortedUniqueStrings(
                waivableBlockingSignalIds, 2_048, "waivableBlockingSignalIds");
            if (!blockingSignalIds.containsAll(waivableBlockingSignalIds)) {
                throw new IllegalArgumentException("Временно разрешаемые сигналы должны быть блокирующими");
            }
            decidedAt = Objects.requireNonNull(decidedAt, "decidedAt");
            decisionHash = sha256(decisionHash, "decisionHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record ReleaseGateAssessment(
        ReleaseEvidenceSnapshot snapshot,
        ReleaseGateDecision decision
    ) {
        public ReleaseGateAssessment {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            decision = Objects.requireNonNull(decision, "decision");
            if (!decision.snapshotId().equals(snapshot.snapshotId())
                || !decision.snapshotHash().equals(snapshot.snapshotHash())
                || !decision.scope().equals(snapshot.scope())
                || !decision.policyVersion().equals(snapshot.policyVersion())) {
                throw new IllegalArgumentException("Решение не связано с точным снимком");
            }
        }
    }

    public record AssessCommand(
        UUID snapshotId,
        UUID decisionId,
        ReleaseScope scope,
        Instant asOf,
        String policyVersion
    ) {
        public AssessCommand {
            snapshotId = id(snapshotId, "snapshotId");
            decisionId = id(decisionId, "decisionId");
            scope = Objects.requireNonNull(scope, "scope");
            asOf = Objects.requireNonNull(asOf, "asOf");
            policyVersion = token(policyVersion, "policyVersion", 80);
        }
    }

    public record DecisionReviewClaim(
        UUID reviewId,
        UUID decisionId,
        String decisionHash,
        String snapshotHash,
        ReleaseScope scope,
        ReleaseOutcome reviewedOutcome,
        ReviewDisposition disposition,
        String reviewerSubject,
        AuthorityRole authorityRole,
        Instant reviewedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public DecisionReviewClaim {
            reviewId = id(reviewId, "reviewId");
            decisionId = id(decisionId, "decisionId");
            decisionHash = sha256(decisionHash, "decisionHash");
            snapshotHash = sha256(snapshotHash, "snapshotHash");
            scope = Objects.requireNonNull(scope, "scope");
            reviewedOutcome = Objects.requireNonNull(reviewedOutcome, "reviewedOutcome");
            disposition = Objects.requireNonNull(disposition, "disposition");
            reviewerSubject = token(reviewerSubject, "reviewerSubject", 160);
            authorityRole = Objects.requireNonNull(authorityRole, "authorityRole");
            if (authorityRole != AuthorityRole.QA_LEAD) {
                throw new IllegalArgumentException("Базовое решение проверяет QA lead");
            }
            reviewedAt = Objects.requireNonNull(reviewedAt, "reviewedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record VerifiedDecisionReview(
        DecisionReviewClaim claim,
        String verifierId,
        Instant verifiedAt,
        String reviewHash,
        String idempotencyKey
    ) {
        public VerifiedDecisionReview {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.reviewedAt())) {
                throw new IllegalArgumentException("verifiedAt раньше серверной проверки");
            }
            reviewHash = sha256(reviewHash, "reviewHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record ReleaseExceptionRequest(
        UUID exceptionId,
        UUID decisionId,
        UUID snapshotId,
        String decisionHash,
        String snapshotHash,
        ReleaseScope scope,
        ReleaseOutcome originalOutcome,
        ExceptionType type,
        List<String> targetedSignalIds,
        SanitizedText reason,
        List<SanitizedText> conditions,
        String mitigationOwner,
        Instant validFrom,
        Instant expiresAt,
        Instant issuedAt,
        String payloadHash
    ) {
        public ReleaseExceptionRequest {
            exceptionId = id(exceptionId, "exceptionId");
            decisionId = id(decisionId, "decisionId");
            snapshotId = id(snapshotId, "snapshotId");
            decisionHash = sha256(decisionHash, "decisionHash");
            snapshotHash = sha256(snapshotHash, "snapshotHash");
            scope = Objects.requireNonNull(scope, "scope");
            originalOutcome = Objects.requireNonNull(originalOutcome, "originalOutcome");
            type = Objects.requireNonNull(type, "type");
            targetedSignalIds = sortedUniqueStrings(targetedSignalIds, 2_048, "targetedSignalIds");
            if (targetedSignalIds.isEmpty()) {
                throw new IllegalArgumentException("Временное разрешение обязано назвать блокирующие сигналы");
            }
            reason = Objects.requireNonNull(reason, "reason");
            conditions = uniqueList(conditions, 64, SanitizedText::value, "conditions");
            if (conditions.isEmpty()) {
                throw new IllegalArgumentException("Временное разрешение обязано содержать условия");
            }
            mitigationOwner = token(mitigationOwner, "mitigationOwner", 160);
            validFrom = Objects.requireNonNull(validFrom, "validFrom");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
            if (validFrom.isBefore(issuedAt) || !expiresAt.isAfter(validFrom)
                || Duration.between(validFrom, expiresAt).compareTo(Duration.ofHours(72)) > 0) {
                throw new IllegalArgumentException("Временное разрешение ограничено 72 часами и не действует задним числом");
            }
            payloadHash = sha256(payloadHash, "payloadHash");
        }
    }

    public record ApprovalSignature(
        AuthorityRole role,
        String signerSubject,
        String payloadHash,
        Instant signedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public ApprovalSignature {
            role = Objects.requireNonNull(role, "role");
            signerSubject = token(signerSubject, "signerSubject", 160);
            payloadHash = sha256(payloadHash, "payloadHash");
            signedAt = Objects.requireNonNull(signedAt, "signedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record ReleaseExceptionClaim(
        ReleaseExceptionRequest request,
        List<ApprovalSignature> signatures
    ) {
        public ReleaseExceptionClaim {
            request = Objects.requireNonNull(request, "request");
            signatures = sortedUnique(signatures, 8, value -> value.role().name(), "signatures");
            Set<AuthorityRole> roles = signatures.stream().map(ApprovalSignature::role)
                .collect(java.util.stream.Collectors.toSet());
            boolean invalidSignature = false;
            for (ApprovalSignature signature : signatures) {
                invalidSignature = invalidSignature
                    || !signature.payloadHash().equals(request.payloadHash())
                    || signature.signedAt().isBefore(request.issuedAt())
                    || signature.signedAt().isAfter(request.validFrom());
            }
            if (!roles.equals(Set.of(AuthorityRole.QA_LEAD, AuthorityRole.RISK_OWNER))
                || invalidSignature) {
                throw new IllegalArgumentException("Нужны две точные серверные подписи до начала действия разрешения");
            }
        }
    }

    public record VerifiedReleaseException(
        ReleaseExceptionClaim claim,
        ExceptionDisposition disposition,
        String verifierId,
        Instant verifiedAt,
        String verificationHash,
        String idempotencyKey
    ) {
        public VerifiedReleaseException {
            claim = Objects.requireNonNull(claim, "claim");
            disposition = Objects.requireNonNull(disposition, "disposition");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.request().validFrom())
                || !verifiedAt.isBefore(claim.request().expiresAt())) {
                throw new IllegalArgumentException("Проверка разрешения должна попасть в срок действия");
            }
            verificationHash = sha256(verificationHash, "verificationHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    static UUID id(UUID value, String field) {
        if (value == null || value.getMostSignificantBits() == 0L && value.getLeastSignificantBits() == 0L) {
            throw new IllegalArgumentException(field + " отсутствует");
        }
        return value;
    }

    static String text(String value, String field, int maximum) {
        String result = value == null ? "" : value.strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " отсутствует или превышает предел " + maximum);
        }
        return result;
    }

    static String token(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " содержит запрещённые знаки");
        }
        return result;
    }

    static String sha256(String value, String field) {
        String result = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!SHA256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " не является SHA-256");
        }
        return result;
    }

    static String proofHash(String value, String field) {
        String result = sha256(value, field);
        if (ZERO_SHA256.equals(result) || EMPTY_SHA256.equals(result)) {
            throw new IllegalArgumentException(field + " не доказывает внешнее подтверждение");
        }
        return result;
    }

    private static String immutableRef(String value) {
        String result = token(value, "immutableRef", 500);
        if (!result.startsWith("evidence://immutable/") || result.contains("..") || result.contains("@")) {
            throw new IllegalArgumentException("Допустима только непрозрачная неизменяемая ссылка");
        }
        return result;
    }

    private static List<String> sortedUniqueStrings(List<String> values, int maximum, String field) {
        List<String> normalized = (values == null ? List.<String>of() : values).stream()
            .map(value -> token(value, field, 200))
            .toList();
        return sortedUnique(normalized, maximum, Function.identity(), field);
    }

    private static <T, K extends Comparable<? super K>> List<T> sortedUnique(
        List<T> values,
        int maximum,
        Function<T, K> key,
        String field
    ) {
        List<T> result = uniqueList(values, maximum, key, field);
        List<T> sorted = new ArrayList<>(result);
        sorted.sort(Comparator.comparing(key));
        return List.copyOf(sorted);
    }

    private static <T, K> List<T> uniqueList(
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
}
