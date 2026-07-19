package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Повторная проверка данных на границе хранилища и внешних исполнителей. */
public final class CanaryIntegrity {

    private final CanaryHashing hashing;

    public CanaryIntegrity(CanaryHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public void requirePlan(CanaryPlan plan) {
        PromotionApprovalClaim claim = plan.approval().claim();
        ApprovalSignature owner = claim.signatures().stream()
            .filter(signature -> signature.role() == ApprovalRole.IMPROVEMENT_OWNER)
            .findFirst().orElseThrow(() -> mismatch("В плане нет подписи владельца улучшения"));
        if (!hashing.evaluationSnapshotHash(plan.evaluation()).equals(plan.evaluation().snapshotHash())
            || !hashing.cohortHash(plan.cohort()).equals(plan.cohort().cohortHash())
            || !hashing.rollbackPolicyHash(plan.rollbackPolicy()).equals(plan.rollbackPolicy().policyHash())
            || !hashing.approvalPayloadHash(claim).equals(claim.payloadHash())
            || !hashing.approvalVerificationHash(plan.approval()).equals(plan.approval().verificationHash())
            || !CanaryHashing.approvalKey(claim).equals(plan.approval().idempotencyKey())
            || !hashing.planHash(plan).equals(plan.planHash())
            || !CanaryHashing.planKey(plan.planId(), plan.planHash()).equals(plan.idempotencyKey())
            || !plan.scope().equals(plan.evaluation().scope())
            || !plan.candidate().equals(plan.evaluation().candidate())
            || !claim.candidateId().equals(plan.candidate().candidateId())
            || !claim.evaluationHash().equals(plan.evaluation().snapshotHash())
            || !claim.cohortHash().equals(plan.cohort().cohortHash())
            || !claim.rollbackPolicyHash().equals(plan.rollbackPolicy().policyHash())
            || !owner.subject().equals(plan.candidate().ownerSubject())
            || plan.approval().verifiedAt().isAfter(plan.createdAt())
            || plan.createdAt().isBefore(claim.issuedAt())
            || !plan.createdAt().isBefore(claim.expiresAt())
            || plan.evaluation().verdict() != EvaluationVerdict.PASSED
            || !plan.evaluation().validUntil().isAfter(plan.cohort().endsAt())) {
            throw mismatch("План пробного запуска повреждён или потерял привязку");
        }
    }

    public void requireExposure(CanaryPlan plan, ExposureReceipt receipt) {
        requirePlan(plan);
        if (!receipt.planId().equals(plan.planId())
            || !receipt.planHash().equals(plan.planHash())
            || !receipt.scope().equals(plan.scope())
            || !hashing.exposureReceiptHash(receipt).equals(receipt.receiptHash())
            || !CanaryHashing.exposureKey(
                plan.planId(), receipt.exposureId(), receipt.requestHash()).equals(receipt.idempotencyKey())) {
            throw mismatch("Квитанция использования не относится к точному плану");
        }
    }

    public void requireMonitoring(CanaryPlan plan, MonitoringRecord record) {
        requirePlan(plan);
        if (!record.planId().equals(plan.planId())
            || !record.planHash().equals(plan.planHash())
            || !hashing.monitoringRecordHash(record).equals(record.recordHash())
            || !CanaryHashing.monitoringKey(
                plan.planId(), record.monitoringId(), plan.planHash()).equals(record.idempotencyKey())
            || record.observation() != null
                && !hashing.observationHash(record.observation()).equals(record.observation().observationHash())) {
            throw mismatch("Решение наблюдения повреждено или относится к другому плану");
        }
    }

    public void requireRollback(CanaryPlan plan, RollbackCommand command, RollbackReceipt receipt) {
        requireRollbackCommand(plan, command);
        if (!receipt.rollbackId().equals(command.rollbackId())
            || !receipt.planId().equals(plan.planId())
            || !receipt.candidateId().equals(plan.candidate().candidateId())
            || !receipt.commandHash().equals(command.commandHash())
            || !receipt.restoredVersionRef().equals(plan.evaluation().baselineVersionRef())
            || receipt.status() != RollbackReceiptStatus.COMPLETED
            || receipt.completedAt().isBefore(command.requestedAt())
            || !hashing.rollbackReceiptHash(receipt).equals(receipt.receiptHash())
            || !CanaryHashing.rollbackReceiptKey(
                command.rollbackId(), command.commandHash()).equals(receipt.idempotencyKey())) {
            throw new CanaryException(CanaryFailureCode.ROLLBACK_REJECTED,
                "Исполнитель не подтвердил точное восстановление базовой версии");
        }
    }

    public void requireRollbackCommand(CanaryPlan plan, RollbackCommand command) {
        requirePlan(plan);
        if (!command.planId().equals(plan.planId())
            || !command.planHash().equals(plan.planHash())
            || !command.candidateId().equals(plan.candidate().candidateId())
            || !command.candidateVersionRef().equals(plan.candidate().versionRef())
            || !command.baselineVersionRef().equals(plan.evaluation().baselineVersionRef())
            || !hashing.rollbackCommandHash(command).equals(command.commandHash())
            || !CanaryHashing.rollbackKey(
                plan.planId(), command.rollbackId(), plan.planHash()).equals(command.idempotencyKey())) {
            throw new CanaryException(CanaryFailureCode.ROLLBACK_REJECTED,
                "Команда отката не относится к точному плану");
        }
    }

    public void requireEmergencyStop(EmergencyStopRecord stop) {
        EmergencyStopClaim claim = stop.verified().claim();
        if (!hashing.emergencyPayloadHash(claim).equals(claim.payloadHash())
            || !hashing.emergencyVerificationHash(stop.verified()).equals(stop.verified().verificationHash())
            || !hashing.emergencyRecordHash(stop).equals(stop.recordHash())
            || !CanaryHashing.emergencyRecordKey(claim).equals(stop.idempotencyKey())) {
            throw mismatch("Аварийное отключение повреждено");
        }
    }

    private CanaryException mismatch(String message) {
        return new CanaryException(CanaryFailureCode.INTEGRITY_MISMATCH, message);
    }
}
