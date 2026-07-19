package com.svedentsov.qa.orchestration.runtime.improvement.canary;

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

public final class CanaryContracts {

    public static final String ZERO_SHA256 = "0".repeat(64);
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern SAFE_TOKEN = Pattern.compile("[\\p{L}\\p{N}._:/+@=-]+(?: [\\p{L}\\p{N}._:/+@=-]+)*");

    private CanaryContracts() {
    }

    public enum EvaluationReadStatus {
        PRESENT,
        MISSING,
        UNAVAILABLE
    }

    public enum EvaluationVerdict {
        PASSED,
        FAILED,
        NOT_EVALUATED
    }

    public enum ApprovalRole {
        IMPROVEMENT_OWNER,
        INDEPENDENT_QA_REVIEWER
    }

    public enum ExposureDecision {
        ADMITTED,
        NOT_IN_COHORT,
        DENIED_EMERGENCY_STOP,
        DENIED_LIMIT,
        DENIED_INACTIVE
    }

    public enum ObservationReadStatus {
        PRESENT,
        MISSING,
        UNAVAILABLE
    }

    public enum MonitoringDecision {
        CONTINUE,
        PROMOTION_READY,
        ROLLBACK_REQUIRED
    }

    public enum MonitoringReason {
        HEALTHY_WINDOW,
        SAMPLE_INCOMPLETE,
        OBSERVATION_MISSING,
        OBSERVATION_UNAVAILABLE,
        OBSERVATION_INVALID,
        OBSERVATION_LATE,
        CRITICAL_INCIDENT,
        ERROR_RATE_REGRESSION,
        LATENCY_REGRESSION,
        QUALITY_REGRESSION,
        EMERGENCY_STOP
    }

    public enum RollbackReceiptStatus {
        COMPLETED
    }

    public enum EmergencyScope {
        GLOBAL,
        TENANT,
        PROJECT,
        CANDIDATE
    }

    public enum EmergencyAuthorityRole {
        ORCHESTRATION_ADMIN
    }

    public enum JournalEventType {
        EVALUATION_BOUND,
        HUMAN_APPROVAL_VERIFIED,
        CANARY_STARTED,
        EXPOSURE_ADMITTED,
        OBSERVATION_RECORDED,
        PROMOTION_READY,
        ROLLBACK_REQUESTED,
        ROLLBACK_COMPLETED,
        ROLLBACK_FAILED
    }

    public record ImprovementScope(String tenantId, UUID projectId) {
        public ImprovementScope {
            tenantId = token(tenantId, "tenantId", 120);
            projectId = id(projectId, "projectId");
        }
    }

    public record SanitizedText(String value, String sanitizationReceiptHash) {
        public SanitizedText {
            value = text(value, "value", 1_000);
            sanitizationReceiptHash = sha256(sanitizationReceiptHash, "sanitizationReceiptHash");
        }
    }

    public record CandidateVersion(
        UUID candidateId,
        String versionRef,
        String artifactHash,
        String ownerSubject
    ) {
        public CandidateVersion {
            candidateId = id(candidateId, "candidateId");
            versionRef = immutableRef(versionRef, "versionRef");
            artifactHash = sha256(artifactHash, "artifactHash");
            ownerSubject = token(ownerSubject, "ownerSubject", 160);
        }
    }

    public record EvaluationQuery(
        ImprovementScope scope,
        CandidateVersion candidate,
        Instant asOf,
        String queryHash
    ) {
        public EvaluationQuery {
            scope = Objects.requireNonNull(scope, "scope");
            candidate = Objects.requireNonNull(candidate, "candidate");
            asOf = Objects.requireNonNull(asOf, "asOf");
            queryHash = sha256(queryHash, "queryHash");
        }
    }

    public record EvaluationSnapshot(
        UUID evaluationId,
        String evaluationVersion,
        ImprovementScope scope,
        CandidateVersion candidate,
        EvaluationVerdict verdict,
        String baselineVersionRef,
        String immutableResultRef,
        String sourceResultHash,
        Instant evaluatedAt,
        Instant validUntil,
        String snapshotHash
    ) {
        public EvaluationSnapshot {
            evaluationId = id(evaluationId, "evaluationId");
            evaluationVersion = token(evaluationVersion, "evaluationVersion", 80);
            scope = Objects.requireNonNull(scope, "scope");
            candidate = Objects.requireNonNull(candidate, "candidate");
            verdict = Objects.requireNonNull(verdict, "verdict");
            baselineVersionRef = immutableRef(baselineVersionRef, "baselineVersionRef");
            immutableResultRef = immutableRef(immutableResultRef, "immutableResultRef");
            sourceResultHash = sha256(sourceResultHash, "sourceResultHash");
            evaluatedAt = Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            validUntil = Objects.requireNonNull(validUntil, "validUntil");
            if (!validUntil.isAfter(evaluatedAt)) {
                throw new IllegalArgumentException("Срок результата оценки должен быть позже времени оценки");
            }
            snapshotHash = sha256(snapshotHash, "snapshotHash");
        }
    }

    public record EvaluationReadResult(
        EvaluationReadStatus status,
        EvaluationSnapshot snapshot,
        Instant observedAt,
        String reasonCode
    ) {
        public EvaluationReadResult {
            status = Objects.requireNonNull(status, "status");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            reasonCode = token(reasonCode, "reasonCode", 120);
            if ((status == EvaluationReadStatus.PRESENT) != (snapshot != null)) {
                throw new IllegalArgumentException("Только PRESENT может содержать результат оценки");
            }
        }

        public static EvaluationReadResult missing(Instant at) {
            return new EvaluationReadResult(EvaluationReadStatus.MISSING, null, at, "MISSING");
        }

        public static EvaluationReadResult unavailable(Instant at) {
            return new EvaluationReadResult(EvaluationReadStatus.UNAVAILABLE, null, at, "UNAVAILABLE");
        }
    }

    public record CohortDefinition(
        UUID cohortId,
        int bucketStartInclusive,
        int bucketEndExclusive,
        int maxSubjects,
        String routingSeedHash,
        Instant startsAt,
        Instant endsAt,
        String cohortHash
    ) {
        public CohortDefinition {
            cohortId = id(cohortId, "cohortId");
            int width = bucketEndExclusive - bucketStartInclusive;
            if (bucketStartInclusive < 0 || bucketEndExclusive > 10_000
                || width < 1 || width > 1_000) {
                throw new IllegalArgumentException("Пробная группа должна занимать от 0,01% до 10% устойчивых корзин");
            }
            if (maxSubjects < 1 || maxSubjects > 5_000) {
                throw new IllegalArgumentException("Размер пробной группы должен быть от 1 до 5000 участников");
            }
            routingSeedHash = sha256(routingSeedHash, "routingSeedHash");
            startsAt = Objects.requireNonNull(startsAt, "startsAt");
            endsAt = Objects.requireNonNull(endsAt, "endsAt");
            if (!endsAt.isAfter(startsAt)
                || Duration.between(startsAt, endsAt).compareTo(Duration.ofDays(7)) > 0) {
                throw new IllegalArgumentException("Пробный запуск ограничен семью днями");
            }
            cohortHash = sha256(cohortHash, "cohortHash");
        }
    }

    public record RollbackPolicy(
        String policyVersion,
        int minimumSamplesPerArm,
        int maxErrorRateIncreaseBasisPoints,
        int maxLatencyIncreaseBasisPoints,
        int minimumQualityDeltaBasisPoints,
        long monitoringGraceSeconds,
        String policyHash
    ) {
        public RollbackPolicy {
            policyVersion = token(policyVersion, "policyVersion", 80);
            if (minimumSamplesPerArm < 10 || minimumSamplesPerArm > 1_000_000
                || maxErrorRateIncreaseBasisPoints < 0 || maxErrorRateIncreaseBasisPoints > 10_000
                || maxLatencyIncreaseBasisPoints < 0 || maxLatencyIncreaseBasisPoints > 100_000
                || minimumQualityDeltaBasisPoints < -10_000 || minimumQualityDeltaBasisPoints > 10_000
                || monitoringGraceSeconds < 60 || monitoringGraceSeconds > 86_400) {
                throw new IllegalArgumentException("Порог автоматического отката находится вне безопасного диапазона");
            }
            policyHash = sha256(policyHash, "policyHash");
        }
    }

    public record ApprovalSignature(
        ApprovalRole role,
        String subject,
        String payloadHash,
        Instant signedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public ApprovalSignature {
            role = Objects.requireNonNull(role, "role");
            subject = token(subject, "subject", 160);
            payloadHash = sha256(payloadHash, "payloadHash");
            signedAt = Objects.requireNonNull(signedAt, "signedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = sha256(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record PromotionApprovalClaim(
        UUID approvalId,
        UUID candidateId,
        String evaluationHash,
        String cohortHash,
        String rollbackPolicyHash,
        SanitizedText reason,
        Instant issuedAt,
        Instant expiresAt,
        String payloadHash,
        List<ApprovalSignature> signatures
    ) {
        public PromotionApprovalClaim {
            approvalId = id(approvalId, "approvalId");
            candidateId = id(candidateId, "candidateId");
            evaluationHash = sha256(evaluationHash, "evaluationHash");
            cohortHash = sha256(cohortHash, "cohortHash");
            rollbackPolicyHash = sha256(rollbackPolicyHash, "rollbackPolicyHash");
            reason = Objects.requireNonNull(reason, "reason");
            issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(issuedAt)
                || Duration.between(issuedAt, expiresAt).compareTo(Duration.ofHours(24)) > 0) {
                throw new IllegalArgumentException("Подтверждение действует не более 24 часов");
            }
            payloadHash = sha256(payloadHash, "payloadHash");
            signatures = sortedUnique(signatures, 2, value -> value.role().name(), "signatures");
            Set<ApprovalRole> roles = signatures.stream().map(ApprovalSignature::role).collect(java.util.stream.Collectors.toSet());
            Set<String> subjects = signatures.stream().map(ApprovalSignature::subject).collect(java.util.stream.Collectors.toSet());
            boolean wrongPayloadOrTime = false;
            for (ApprovalSignature signature : signatures) {
                wrongPayloadOrTime = wrongPayloadOrTime
                    || !signature.payloadHash().equals(payloadHash)
                    || signature.signedAt().isBefore(issuedAt)
                    || signature.signedAt().isAfter(expiresAt);
            }
            if (!roles.equals(Set.of(ApprovalRole.IMPROVEMENT_OWNER, ApprovalRole.INDEPENDENT_QA_REVIEWER))
                || subjects.size() != 2 || wrongPayloadOrTime) {
                throw new IllegalArgumentException("Нужны две независимые серверные подписи владельца и проверяющего QA");
            }
        }
    }

    public record VerifiedHumanApproval(
        PromotionApprovalClaim claim,
        String verifierId,
        Instant verifiedAt,
        String verificationHash,
        String idempotencyKey
    ) {
        public VerifiedHumanApproval {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.issuedAt()) || !verifiedAt.isBefore(claim.expiresAt())) {
                throw new IllegalArgumentException("Серверная проверка должна попасть в срок подтверждения");
            }
            verificationHash = sha256(verificationHash, "verificationHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record StartCanaryCommand(
        UUID planId,
        ImprovementScope scope,
        CandidateVersion candidate,
        CohortDefinition cohort,
        RollbackPolicy rollbackPolicy,
        PromotionApprovalClaim approvalClaim,
        Instant asOf
    ) {
        public StartCanaryCommand {
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            candidate = Objects.requireNonNull(candidate, "candidate");
            cohort = Objects.requireNonNull(cohort, "cohort");
            rollbackPolicy = Objects.requireNonNull(rollbackPolicy, "rollbackPolicy");
            approvalClaim = Objects.requireNonNull(approvalClaim, "approvalClaim");
            asOf = Objects.requireNonNull(asOf, "asOf");
        }
    }

    public record CanaryPlan(
        UUID planId,
        ImprovementScope scope,
        CandidateVersion candidate,
        EvaluationSnapshot evaluation,
        CohortDefinition cohort,
        RollbackPolicy rollbackPolicy,
        VerifiedHumanApproval approval,
        Instant createdAt,
        String planHash,
        String idempotencyKey
    ) {
        public CanaryPlan {
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            candidate = Objects.requireNonNull(candidate, "candidate");
            evaluation = Objects.requireNonNull(evaluation, "evaluation");
            cohort = Objects.requireNonNull(cohort, "cohort");
            rollbackPolicy = Objects.requireNonNull(rollbackPolicy, "rollbackPolicy");
            approval = Objects.requireNonNull(approval, "approval");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            planHash = sha256(planHash, "planHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record ExposureCommand(
        UUID exposureId,
        UUID planId,
        ImprovementScope scope,
        String subjectStableHash,
        Instant requestedAt
    ) {
        public ExposureCommand {
            exposureId = id(exposureId, "exposureId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            subjectStableHash = sha256(subjectStableHash, "subjectStableHash");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
        }
    }

    public record ExposureReceipt(
        UUID exposureId,
        UUID planId,
        String planHash,
        ImprovementScope scope,
        String subjectStableHash,
        int routingBucket,
        ExposureDecision decision,
        String reasonCode,
        Instant recordedAt,
        String requestHash,
        String receiptHash,
        String idempotencyKey
    ) {
        public ExposureReceipt {
            exposureId = id(exposureId, "exposureId");
            planId = id(planId, "planId");
            planHash = sha256(planHash, "planHash");
            scope = Objects.requireNonNull(scope, "scope");
            subjectStableHash = sha256(subjectStableHash, "subjectStableHash");
            if (routingBucket < 0 || routingBucket >= 10_000) {
                throw new IllegalArgumentException("routingBucket вне диапазона");
            }
            decision = Objects.requireNonNull(decision, "decision");
            reasonCode = token(reasonCode, "reasonCode", 120);
            recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
            requestHash = sha256(requestHash, "requestHash");
            receiptHash = sha256(receiptHash, "receiptHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record ObservationQuery(UUID planId, String planHash, Instant asOf, String queryHash) {
        public ObservationQuery {
            planId = id(planId, "planId");
            planHash = sha256(planHash, "planHash");
            asOf = Objects.requireNonNull(asOf, "asOf");
            queryHash = sha256(queryHash, "queryHash");
        }
    }

    public record CanaryObservation(
        UUID observationId,
        UUID planId,
        String windowRef,
        String sourceRef,
        String sourceHash,
        long controlSamples,
        long canarySamples,
        int controlErrorRateBasisPoints,
        int canaryErrorRateBasisPoints,
        long controlLatencyMillis,
        long canaryLatencyMillis,
        int qualityDeltaBasisPoints,
        int criticalIncidentCount,
        Instant observedFrom,
        Instant observedUntil,
        String observationHash
    ) {
        public CanaryObservation {
            observationId = id(observationId, "observationId");
            planId = id(planId, "planId");
            windowRef = token(windowRef, "windowRef", 200);
            sourceRef = immutableRef(sourceRef, "sourceRef");
            sourceHash = sha256(sourceHash, "sourceHash");
            if (controlSamples < 0 || canarySamples < 0
                || controlErrorRateBasisPoints < 0 || controlErrorRateBasisPoints > 10_000
                || canaryErrorRateBasisPoints < 0 || canaryErrorRateBasisPoints > 10_000
                || controlLatencyMillis < 0 || controlLatencyMillis > 86_400_000
                || canaryLatencyMillis < 0 || canaryLatencyMillis > 86_400_000
                || qualityDeltaBasisPoints < -10_000 || qualityDeltaBasisPoints > 10_000
                || criticalIncidentCount < 0) {
                throw new IllegalArgumentException("Метрики наблюдения находятся вне допустимого диапазона");
            }
            observedFrom = Objects.requireNonNull(observedFrom, "observedFrom");
            observedUntil = Objects.requireNonNull(observedUntil, "observedUntil");
            if (!observedUntil.isAfter(observedFrom)) {
                throw new IllegalArgumentException("Окно наблюдения должно иметь положительную длительность");
            }
            observationHash = sha256(observationHash, "observationHash");
        }
    }

    public record ObservationReadResult(
        ObservationReadStatus status,
        CanaryObservation observation,
        Instant observedAt,
        String reasonCode
    ) {
        public ObservationReadResult {
            status = Objects.requireNonNull(status, "status");
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            reasonCode = token(reasonCode, "reasonCode", 120);
            if ((status == ObservationReadStatus.PRESENT) != (observation != null)) {
                throw new IllegalArgumentException("Только PRESENT может содержать наблюдение");
            }
        }

        public static ObservationReadResult missing(Instant at) {
            return new ObservationReadResult(ObservationReadStatus.MISSING, null, at, "MISSING");
        }

        public static ObservationReadResult unavailable(Instant at) {
            return new ObservationReadResult(ObservationReadStatus.UNAVAILABLE, null, at, "UNAVAILABLE");
        }
    }

    public record MonitorCommand(UUID monitoringId, UUID planId, Instant asOf) {
        public MonitorCommand {
            monitoringId = id(monitoringId, "monitoringId");
            planId = id(planId, "planId");
            asOf = Objects.requireNonNull(asOf, "asOf");
        }
    }

    public record MonitoringRecord(
        UUID monitoringId,
        UUID planId,
        String planHash,
        ObservationReadStatus readStatus,
        CanaryObservation observation,
        MonitoringDecision decision,
        MonitoringReason reason,
        Instant evaluatedAt,
        String recordHash,
        String idempotencyKey
    ) {
        public MonitoringRecord {
            monitoringId = id(monitoringId, "monitoringId");
            planId = id(planId, "planId");
            planHash = sha256(planHash, "planHash");
            readStatus = Objects.requireNonNull(readStatus, "readStatus");
            if ((readStatus == ObservationReadStatus.PRESENT) != (observation != null)) {
                throw new IllegalArgumentException("Запись наблюдения не соответствует состоянию чтения");
            }
            decision = Objects.requireNonNull(decision, "decision");
            reason = Objects.requireNonNull(reason, "reason");
            evaluatedAt = Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            recordHash = sha256(recordHash, "recordHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record RollbackCommand(
        UUID rollbackId,
        UUID planId,
        String planHash,
        UUID candidateId,
        String candidateVersionRef,
        String baselineVersionRef,
        MonitoringReason reason,
        String triggerRecordHash,
        Instant requestedAt,
        String commandHash,
        String idempotencyKey
    ) {
        public RollbackCommand {
            rollbackId = id(rollbackId, "rollbackId");
            planId = id(planId, "planId");
            planHash = sha256(planHash, "planHash");
            candidateId = id(candidateId, "candidateId");
            candidateVersionRef = immutableRef(candidateVersionRef, "candidateVersionRef");
            baselineVersionRef = immutableRef(baselineVersionRef, "baselineVersionRef");
            reason = Objects.requireNonNull(reason, "reason");
            triggerRecordHash = sha256(triggerRecordHash, "triggerRecordHash");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            commandHash = sha256(commandHash, "commandHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record RollbackReservation(
        RollbackCommand command,
        long journalSequence,
        String journalEventHash,
        boolean createdNew
    ) {
        public RollbackReservation {
            command = Objects.requireNonNull(command, "command");
            if (journalSequence < 1) {
                throw new IllegalArgumentException("journalSequence должен быть положительным");
            }
            journalEventHash = sha256(journalEventHash, "journalEventHash");
        }
    }

    public record RollbackReceipt(
        UUID rollbackId,
        UUID planId,
        UUID candidateId,
        String commandHash,
        String restoredVersionRef,
        RollbackReceiptStatus status,
        String executorReceiptRef,
        String executorReceiptHash,
        Instant completedAt,
        String receiptHash,
        String idempotencyKey
    ) {
        public RollbackReceipt {
            rollbackId = id(rollbackId, "rollbackId");
            planId = id(planId, "planId");
            candidateId = id(candidateId, "candidateId");
            commandHash = sha256(commandHash, "commandHash");
            restoredVersionRef = immutableRef(restoredVersionRef, "restoredVersionRef");
            status = Objects.requireNonNull(status, "status");
            executorReceiptRef = immutableRef(executorReceiptRef, "executorReceiptRef");
            executorReceiptHash = sha256(executorReceiptHash, "executorReceiptHash");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            receiptHash = sha256(receiptHash, "receiptHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record RollbackFailureRecord(
        UUID failureId,
        RollbackCommand command,
        String failureCode,
        String failureHash,
        Instant failedAt,
        String recordHash,
        String idempotencyKey
    ) {
        public RollbackFailureRecord {
            failureId = id(failureId, "failureId");
            command = Objects.requireNonNull(command, "command");
            failureCode = token(failureCode, "failureCode", 120);
            failureHash = sha256(failureHash, "failureHash");
            failedAt = Objects.requireNonNull(failedAt, "failedAt");
            recordHash = sha256(recordHash, "recordHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record EmergencyTarget(
        EmergencyScope scope,
        String tenantId,
        UUID projectId,
        UUID candidateId
    ) {
        public EmergencyTarget {
            scope = Objects.requireNonNull(scope, "scope");
            tenantId = tenantId == null ? null : token(tenantId, "tenantId", 120);
            if (scope == EmergencyScope.GLOBAL && (tenantId != null || projectId != null || candidateId != null)
                || scope == EmergencyScope.TENANT && (tenantId == null || projectId != null || candidateId != null)
                || scope == EmergencyScope.PROJECT && (tenantId == null || projectId == null || candidateId != null)
                || scope == EmergencyScope.CANDIDATE && (tenantId == null || projectId == null || candidateId == null)) {
                throw new IllegalArgumentException("Область аварийного отключения задана непоследовательно");
            }
        }

        public boolean matches(CanaryPlan plan) {
            return switch (scope) {
                case GLOBAL -> true;
                case TENANT -> tenantId.equals(plan.scope().tenantId());
                case PROJECT -> tenantId.equals(plan.scope().tenantId()) && projectId.equals(plan.scope().projectId());
                case CANDIDATE -> tenantId.equals(plan.scope().tenantId())
                    && projectId.equals(plan.scope().projectId())
                    && candidateId.equals(plan.candidate().candidateId());
            };
        }
    }

    public record EmergencyStopClaim(
        UUID stopId,
        EmergencyTarget target,
        EmergencyAuthorityRole authorityRole,
        String adminSubject,
        SanitizedText reason,
        Instant requestedAt,
        String serverReceiptId,
        String serverReceiptHash,
        String payloadHash
    ) {
        public EmergencyStopClaim {
            stopId = id(stopId, "stopId");
            target = Objects.requireNonNull(target, "target");
            authorityRole = Objects.requireNonNull(authorityRole, "authorityRole");
            adminSubject = token(adminSubject, "adminSubject", 160);
            reason = Objects.requireNonNull(reason, "reason");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = sha256(serverReceiptHash, "serverReceiptHash");
            payloadHash = sha256(payloadHash, "payloadHash");
        }
    }

    public record VerifiedEmergencyStop(
        EmergencyStopClaim claim,
        String verifierId,
        Instant verifiedAt,
        String verificationHash,
        String idempotencyKey
    ) {
        public VerifiedEmergencyStop {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.requestedAt())) {
                throw new IllegalArgumentException("Аварийная проверка не может предшествовать запросу");
            }
            verificationHash = sha256(verificationHash, "verificationHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record EmergencyStopRecord(
        VerifiedEmergencyStop verified,
        Instant effectiveAt,
        String recordHash,
        String idempotencyKey
    ) {
        public EmergencyStopRecord {
            verified = Objects.requireNonNull(verified, "verified");
            effectiveAt = Objects.requireNonNull(effectiveAt, "effectiveAt");
            if (effectiveAt.isBefore(verified.verifiedAt())) {
                throw new IllegalArgumentException("Отключение не может начаться раньше проверки");
            }
            recordHash = sha256(recordHash, "recordHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    public record EmergencyStopResult(
        EmergencyStopRecord stop,
        List<RollbackReceipt> rollbacks,
        List<RollbackFailureRecord> failures
    ) {
        public EmergencyStopResult {
            stop = Objects.requireNonNull(stop, "stop");
            rollbacks = List.copyOf(rollbacks == null ? List.of() : rollbacks);
            failures = List.copyOf(failures == null ? List.of() : failures);
        }

        public EmergencyStopResult(EmergencyStopRecord stop, List<RollbackReceipt> rollbacks) {
            this(stop, rollbacks, List.of());
        }
    }

    public record MonitoringResult(MonitoringRecord record, RollbackReceipt rollbackReceipt) {
        public MonitoringResult {
            record = Objects.requireNonNull(record, "record");
            if ((record.decision() == MonitoringDecision.ROLLBACK_REQUIRED) != (rollbackReceipt != null)) {
                throw new IllegalArgumentException("Решение об откате должно иметь квитанцию отката");
            }
        }
    }

    public record CanaryJournalEvent(
        UUID eventId,
        UUID planId,
        long sequenceNo,
        JournalEventType eventType,
        String reasonCode,
        String sourceRef,
        String sourceHash,
        String previousEventHash,
        String eventHash,
        Instant occurredAt,
        String idempotencyKey
    ) {
        public CanaryJournalEvent {
            eventId = id(eventId, "eventId");
            planId = id(planId, "planId");
            if (sequenceNo < 1) {
                throw new IllegalArgumentException("sequenceNo должен быть положительным");
            }
            eventType = Objects.requireNonNull(eventType, "eventType");
            reasonCode = token(reasonCode, "reasonCode", 120);
            sourceRef = token(sourceRef, "sourceRef", 300);
            sourceHash = sha256(sourceHash, "sourceHash");
            previousEventHash = sha256(previousEventHash, "previousEventHash");
            eventHash = sha256(eventHash, "eventHash");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 220);
        }
    }

    static UUID id(UUID value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static String sha256(String value, String field) {
        String normalized = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!SHA256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return normalized;
    }

    static String token(String value, String field, int maxLength) {
        String normalized = value == null ? "" : value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength
            || !SAFE_TOKEN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " имеет недопустимое значение");
        }
        return normalized;
    }

    static String text(String value, String field, int maxLength) {
        String normalized = value == null ? "" : value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength
            || normalized.chars().anyMatch(character -> Character.isISOControl(character))) {
            throw new IllegalArgumentException(field + " имеет недопустимый текст");
        }
        return normalized;
    }

    static String immutableRef(String value, String field) {
        String normalized = token(value, field, 300);
        if (!normalized.matches("[a-z][a-z0-9+.-]*://[^\\s]+")) {
            throw new IllegalArgumentException(field + " должен быть неизменяемой ссылкой со схемой");
        }
        return normalized;
    }

    private static <T, K extends Comparable<? super K>> List<T> sortedUnique(
        List<T> supplied,
        int maxSize,
        Function<T, K> key,
        String field
    ) {
        List<T> values = new ArrayList<>(supplied == null ? List.of() : supplied);
        if (values.size() > maxSize || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " содержит недопустимое число элементов");
        }
        values.sort(Comparator.comparing(key));
        Set<K> keys = new HashSet<>();
        for (T value : values) {
            if (!keys.add(key.apply(value))) {
                throw new IllegalArgumentException(field + " содержит повтор");
            }
        }
        return List.copyOf(values);
    }
}
