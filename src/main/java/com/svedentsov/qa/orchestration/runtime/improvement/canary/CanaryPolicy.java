package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Закрытые правила: неполные сведения никогда не открывают пробный запуск. */
public final class CanaryPolicy {

    public static final String POLICY_VERSION = "reviewed-canary-v1";

    private final CanaryHashing hashing;

    public CanaryPolicy(CanaryHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public EvaluationSnapshot requireUsableEvaluation(
        StartCanaryCommand command,
        EvaluationQuery query,
        EvaluationReadResult read
    ) {
        if (read.status() == EvaluationReadStatus.MISSING) {
            throw new CanaryException(CanaryFailureCode.EVALUATION_MISSING,
                "Результат независимой оценки отсутствует");
        }
        if (read.status() == EvaluationReadStatus.UNAVAILABLE) {
            throw new CanaryException(CanaryFailureCode.EVALUATION_UNAVAILABLE,
                "Результат независимой оценки сейчас недоступен");
        }
        EvaluationSnapshot snapshot = read.snapshot();
        if (!hashing.evaluationQueryHash(query).equals(query.queryHash())
            || !hashing.evaluationSnapshotHash(snapshot).equals(snapshot.snapshotHash())
            || !snapshot.scope().equals(command.scope())
            || !snapshot.candidate().equals(command.candidate())
            || snapshot.verdict() != EvaluationVerdict.PASSED
            || snapshot.evaluatedAt().isAfter(command.asOf())
            || read.observedAt().isAfter(command.asOf())
            || !snapshot.validUntil().isAfter(command.cohort().endsAt())) {
            throw new CanaryException(CanaryFailureCode.EVALUATION_REJECTED,
                "Результат оценки повреждён, устарел, не пройден или относится к другому кандидату");
        }
        return snapshot;
    }

    public CanaryPlan plan(
        StartCanaryCommand command,
        EvaluationSnapshot evaluation,
        VerifiedHumanApproval approval
    ) {
        requireApproval(command, evaluation, approval);
        if (!hashing.cohortHash(command.cohort()).equals(command.cohort().cohortHash())
            || !hashing.rollbackPolicyHash(command.rollbackPolicy()).equals(command.rollbackPolicy().policyHash())
            || command.asOf().isBefore(command.cohort().startsAt())
            || !command.asOf().isBefore(command.cohort().endsAt())) {
            throw new CanaryException(CanaryFailureCode.INTEGRITY_MISMATCH,
                "Группа или правила отката повреждены либо пробный запуск находится вне своего срока");
        }
        CanaryPlan draft = new CanaryPlan(
            command.planId(), command.scope(), command.candidate(), evaluation,
            command.cohort(), command.rollbackPolicy(), approval, command.asOf(),
            ZERO_SHA256, "pending");
        String planHash = hashing.planHash(draft);
        return new CanaryPlan(
            draft.planId(), draft.scope(), draft.candidate(), draft.evaluation(), draft.cohort(),
            draft.rollbackPolicy(), draft.approval(), draft.createdAt(), planHash,
            CanaryHashing.planKey(draft.planId(), planHash));
    }

    public ExposureReceipt exposure(CanaryPlan plan, ExposureCommand command) {
        if (!command.planId().equals(plan.planId()) || !command.scope().equals(plan.scope())) {
            throw new CanaryException(CanaryFailureCode.EXPOSURE_REJECTED,
                "Запрос использования относится к другой области или плану");
        }
        int bucket = hashing.routingBucket(plan.cohort(), command.subjectStableHash());
        ExposureDecision decision;
        String reason;
        if (command.requestedAt().isBefore(plan.cohort().startsAt())
            || !command.requestedAt().isBefore(plan.cohort().endsAt())) {
            decision = ExposureDecision.DENIED_INACTIVE;
            reason = "OUTSIDE_CANARY_WINDOW";
        } else if (bucket < plan.cohort().bucketStartInclusive()
            || bucket >= plan.cohort().bucketEndExclusive()) {
            decision = ExposureDecision.NOT_IN_COHORT;
            reason = "OUTSIDE_COHORT_BUCKET";
        } else {
            decision = ExposureDecision.ADMITTED;
            reason = "COHORT_MATCH";
        }
        return exposureReceipt(plan, command, bucket, decision, reason);
    }

    public ExposureReceipt stoppedExposure(CanaryPlan plan, ExposureCommand command) {
        int bucket = hashing.routingBucket(plan.cohort(), command.subjectStableHash());
        return exposureReceipt(
            plan, command, bucket, ExposureDecision.DENIED_EMERGENCY_STOP, "EMERGENCY_STOP_ACTIVE");
    }

    public ExposureReceipt inactiveExposure(CanaryPlan plan, ExposureCommand command) {
        int bucket = hashing.routingBucket(plan.cohort(), command.subjectStableHash());
        return exposureReceipt(
            plan, command, bucket, ExposureDecision.DENIED_INACTIVE, "CANARY_PLAN_INACTIVE");
    }

    public MonitoringRecord monitoring(
        CanaryPlan plan,
        MonitorCommand command,
        ObservationReadResult read
    ) {
        MonitoringDecision decision;
        MonitoringReason reason;
        CanaryObservation observation = read.observation();
        if (read.status() == ObservationReadStatus.MISSING) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.OBSERVATION_MISSING;
        } else if (read.status() == ObservationReadStatus.UNAVAILABLE) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.OBSERVATION_UNAVAILABLE;
        } else if (!validObservation(plan, command, read)) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.OBSERVATION_INVALID;
        } else if (observation.criticalIncidentCount() > 0) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.CRITICAL_INCIDENT;
        } else if (observation.canaryErrorRateBasisPoints() - observation.controlErrorRateBasisPoints()
            > plan.rollbackPolicy().maxErrorRateIncreaseBasisPoints()) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.ERROR_RATE_REGRESSION;
        } else if (latencyIncreaseBasisPoints(observation)
            > plan.rollbackPolicy().maxLatencyIncreaseBasisPoints()) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.LATENCY_REGRESSION;
        } else if (observation.qualityDeltaBasisPoints()
            < plan.rollbackPolicy().minimumQualityDeltaBasisPoints()) {
            decision = MonitoringDecision.ROLLBACK_REQUIRED;
            reason = MonitoringReason.QUALITY_REGRESSION;
        } else if (observation.controlSamples() < plan.rollbackPolicy().minimumSamplesPerArm()
            || observation.canarySamples() < plan.rollbackPolicy().minimumSamplesPerArm()) {
            boolean late = !command.asOf().isBefore(plan.cohort().endsAt().plusSeconds(
                plan.rollbackPolicy().monitoringGraceSeconds()));
            decision = late ? MonitoringDecision.ROLLBACK_REQUIRED : MonitoringDecision.CONTINUE;
            reason = late ? MonitoringReason.OBSERVATION_LATE : MonitoringReason.SAMPLE_INCOMPLETE;
        } else {
            decision = MonitoringDecision.PROMOTION_READY;
            reason = MonitoringReason.HEALTHY_WINDOW;
        }

        MonitoringRecord draft = new MonitoringRecord(
            command.monitoringId(), plan.planId(), plan.planHash(), read.status(), observation,
            decision, reason, command.asOf(), ZERO_SHA256, "pending");
        String hash = hashing.monitoringRecordHash(draft);
        return new MonitoringRecord(
            draft.monitoringId(), draft.planId(), draft.planHash(), draft.readStatus(),
            draft.observation(), draft.decision(), draft.reason(), draft.evaluatedAt(), hash,
            CanaryHashing.monitoringKey(plan.planId(), draft.monitoringId(), plan.planHash()));
    }

    public RollbackCommand rollbackCommand(
        CanaryPlan plan,
        UUID rollbackId,
        MonitoringReason reason,
        String triggerRecordHash,
        Instant requestedAt
    ) {
        RollbackCommand draft = new RollbackCommand(
            rollbackId, plan.planId(), plan.planHash(), plan.candidate().candidateId(),
            plan.candidate().versionRef(), plan.evaluation().baselineVersionRef(), reason,
            triggerRecordHash, requestedAt, ZERO_SHA256, "pending");
        String hash = hashing.rollbackCommandHash(draft);
        return new RollbackCommand(
            draft.rollbackId(), draft.planId(), draft.planHash(), draft.candidateId(),
            draft.candidateVersionRef(), draft.baselineVersionRef(), draft.reason(),
            draft.triggerRecordHash(), draft.requestedAt(), hash,
            CanaryHashing.rollbackKey(plan.planId(), draft.rollbackId(), plan.planHash()));
    }

    public EmergencyStopRecord emergencyStop(
        EmergencyStopClaim claim,
        VerifiedEmergencyStop verified
    ) {
        if (!verified.claim().equals(claim)
            || claim.authorityRole() != EmergencyAuthorityRole.ORCHESTRATION_ADMIN
            || !hashing.emergencyPayloadHash(claim).equals(claim.payloadHash())
            || !hashing.emergencyVerificationHash(verified).equals(verified.verificationHash())
            || !CanaryHashing.emergencyVerificationKey(claim).equals(verified.idempotencyKey())) {
            throw new CanaryException(CanaryFailureCode.APPROVAL_REJECTED,
                "Аварийное отключение не подтверждено доверенным администратором");
        }
        EmergencyStopRecord draft = new EmergencyStopRecord(
            verified, verified.verifiedAt(), ZERO_SHA256, "pending");
        String hash = hashing.emergencyRecordHash(draft);
        return new EmergencyStopRecord(
            verified, verified.verifiedAt(), hash, CanaryHashing.emergencyRecordKey(claim));
    }

    public RollbackFailureRecord rollbackFailure(RollbackCommand command, Throwable error, Instant at) {
        String failureHash = hashing.failureEvidenceHash(error);
        UUID failureId = UUID.nameUUIDFromBytes(
            (command.rollbackId() + ":" + failureHash).getBytes(StandardCharsets.UTF_8));
        RollbackFailureRecord draft = new RollbackFailureRecord(
            failureId, command, "ROLLBACK_EXECUTOR_FAILED", failureHash, at,
            ZERO_SHA256, "pending");
        String hash = hashing.rollbackFailureHash(draft);
        return new RollbackFailureRecord(
            draft.failureId(), draft.command(), draft.failureCode(), draft.failureHash(), draft.failedAt(),
            hash, CanaryHashing.rollbackFailureKey(
            command.rollbackId(), draft.failureId(), command.commandHash()));
    }

    public static UUID automaticRollbackId(UUID sourceId, UUID planId) {
        return UUID.nameUUIDFromBytes(("canary-auto-rollback:" + sourceId + ":" + planId)
            .getBytes(StandardCharsets.UTF_8));
    }

    private void requireApproval(
        StartCanaryCommand command,
        EvaluationSnapshot evaluation,
        VerifiedHumanApproval approval
    ) {
        PromotionApprovalClaim claim = command.approvalClaim();
        ApprovalSignature owner = claim.signatures().stream()
            .filter(value -> value.role() == ApprovalRole.IMPROVEMENT_OWNER)
            .findFirst().orElseThrow();
        ApprovalSignature reviewer = claim.signatures().stream()
            .filter(value -> value.role() == ApprovalRole.INDEPENDENT_QA_REVIEWER)
            .findFirst().orElseThrow();
        if (!approval.claim().equals(claim)
            || !claim.candidateId().equals(command.candidate().candidateId())
            || !claim.evaluationHash().equals(evaluation.snapshotHash())
            || !claim.cohortHash().equals(command.cohort().cohortHash())
            || !claim.rollbackPolicyHash().equals(command.rollbackPolicy().policyHash())
            || !owner.subject().equals(command.candidate().ownerSubject())
            || owner.subject().equals(reviewer.subject())
            || command.asOf().isBefore(claim.issuedAt())
            || !command.asOf().isBefore(claim.expiresAt())
            || approval.verifiedAt().isAfter(command.asOf())
            || !hashing.approvalPayloadHash(claim).equals(claim.payloadHash())
            || !hashing.approvalVerificationHash(approval).equals(approval.verificationHash())
            || !CanaryHashing.approvalKey(claim).equals(approval.idempotencyKey())) {
            throw new CanaryException(CanaryFailureCode.APPROVAL_REJECTED,
                "Подтверждение людей не связано с точной оценкой, группой и правилами отката");
        }
    }

    private ExposureReceipt exposureReceipt(
        CanaryPlan plan,
        ExposureCommand command,
        int bucket,
        ExposureDecision decision,
        String reason
    ) {
        String requestHash = hashing.exposureRequestHash(command);
        ExposureReceipt draft = new ExposureReceipt(
            command.exposureId(), plan.planId(), plan.planHash(), plan.scope(),
            command.subjectStableHash(), bucket, decision, reason, command.requestedAt(),
            requestHash, ZERO_SHA256, "pending");
        String receiptHash = hashing.exposureReceiptHash(draft);
        return new ExposureReceipt(
            draft.exposureId(), draft.planId(), draft.planHash(), draft.scope(),
            draft.subjectStableHash(), draft.routingBucket(), draft.decision(), draft.reasonCode(),
            draft.recordedAt(), draft.requestHash(), receiptHash,
            CanaryHashing.exposureKey(plan.planId(), draft.exposureId(), requestHash));
    }

    private boolean validObservation(
        CanaryPlan plan,
        MonitorCommand command,
        ObservationReadResult read
    ) {
        CanaryObservation observation = read.observation();
        ObservationQuery draft = new ObservationQuery(
            plan.planId(), plan.planHash(), command.asOf(), ZERO_SHA256);
        ObservationQuery query = new ObservationQuery(
            draft.planId(), draft.planHash(), draft.asOf(), hashing.observationQueryHash(draft));
        return observation != null
            && hashing.observationQueryHash(query).equals(query.queryHash())
            && hashing.observationHash(observation).equals(observation.observationHash())
            && observation.planId().equals(plan.planId())
            && !observation.observedFrom().isBefore(plan.cohort().startsAt())
            && !observation.observedUntil().isAfter(plan.cohort().endsAt())
            && !observation.observedUntil().isAfter(command.asOf())
            && !read.observedAt().isAfter(command.asOf());
    }

    private long latencyIncreaseBasisPoints(CanaryObservation observation) {
        if (observation.controlLatencyMillis() == 0) {
            return observation.canaryLatencyMillis() == 0 ? 0 : Long.MAX_VALUE;
        }
        long delta = observation.canaryLatencyMillis() - observation.controlLatencyMillis();
        return delta <= 0 ? 0 : Math.multiplyExact(delta, 10_000L) / observation.controlLatencyMillis();
    }
}
