package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

final class CanaryOperationalRecords {

    private CanaryOperationalRecords() {
    }

    enum AuthorityReceiptKind {
        HUMAN_APPROVAL,
        EMERGENCY_STOP
    }

    enum RouteArm {
        CONTROL,
        CANARY
    }

    record AuthorityReceipt(
            String receiptId,
            AuthorityReceiptKind kind,
            UUID operationId,
            UUID candidateId,
            String tenantId,
            UUID projectId,
            String authorityRole,
            String subject,
            String payloadHash,
            Instant issuedAt,
            Instant expiresAt,
            String receiptHash
    ) {
        AuthorityReceipt {
            receiptId = CanaryContracts.token(receiptId, "receiptId", 200);
            kind = Objects.requireNonNull(kind, "kind");
            operationId = Objects.requireNonNull(operationId, "operationId");
            authorityRole = CanaryContracts.token(authorityRole, "authorityRole", 80);
            subject = CanaryContracts.token(subject, "subject", 160);
            payloadHash = CanaryContracts.sha256(payloadHash, "payloadHash");
            issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
            if (expiresAt != null && !expiresAt.isAfter(issuedAt)) {
                throw new IllegalArgumentException("expiresAt must be after issuedAt");
            }
            receiptHash = CanaryContracts.sha256(receiptHash, "receiptHash");
        }
    }

    record RouteOutcome(
            UUID outcomeId,
            UUID exposureId,
            UUID planId,
            String planHash,
            RouteArm arm,
            ExposureDecision admissionDecision,
            String selectedVersionRef,
            boolean successful,
            long latencyMillis,
            int qualityBasisPoints,
            boolean criticalIncident,
            Instant startedAt,
            Instant completedAt,
            Instant recordedAt,
            String outcomeHash
    ) {
        RouteOutcome {
            outcomeId = Objects.requireNonNull(outcomeId, "outcomeId");
            exposureId = Objects.requireNonNull(exposureId, "exposureId");
            planId = Objects.requireNonNull(planId, "planId");
            planHash = CanaryContracts.sha256(planHash, "planHash");
            arm = Objects.requireNonNull(arm, "arm");
            admissionDecision = Objects.requireNonNull(admissionDecision, "admissionDecision");
            selectedVersionRef = CanaryContracts.immutableRef(selectedVersionRef, "selectedVersionRef");
            if (latencyMillis < 0 || latencyMillis > 86_400_000L
                    || qualityBasisPoints < 0 || qualityBasisPoints > 10_000) {
                throw new IllegalArgumentException("Route outcome metrics are outside the safe range");
            }
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
            if (completedAt.isBefore(startedAt) || recordedAt.isBefore(completedAt)) {
                throw new IllegalArgumentException("Route outcome timestamps are inconsistent");
            }
            outcomeHash = CanaryContracts.sha256(outcomeHash, "outcomeHash");
        }
    }
}
