package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import java.time.Instant;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Пересчитывает все отпечатки и связи вместо доверия объектам вызывающей стороны. */
final class TestDataIntegrity {
    private final TestDataHashing hashing;

    TestDataIntegrity(TestDataHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    ReceiptVerification requireVerification(
        ReceiptVerificationRequest request,
        ReceiptVerification verification,
        Instant asOf,
        TestDataFailureCode missingCode,
        TestDataFailureCode rejectedCode
    ) {
        ReceiptVerification value = Objects.requireNonNull(verification, "verification");
        if (!value.requestId().equals(request.requestId())
            || value.kind() != request.kind()
            || !value.actionHash().equals(request.actionHash())
            || !value.claimHash().equals(request.claimHash())
            || !value.externalReceiptDigest().equals(request.externalReceiptDigest())
            || !value.receiptHash().equals(hashing.verificationHash(value))) {
            throw new TestDataJourneyException(TestDataFailureCode.RECEIPT_MISMATCH,
                "Проверенная квитанция не совпадает с точным запросом");
        }
        if (value.verifiedAt().isBefore(request.requestedAt()) || !asOf.isBefore(value.expiresAt())) {
            throw new TestDataJourneyException(TestDataFailureCode.RECEIPT_EXPIRED,
                "Проверенная квитанция создана раньше запроса или истекла");
        }
        if (value.verdict() == VerificationVerdict.UNKNOWN) {
            throw new TestDataJourneyException(missingCode, "Подлинность обязательной квитанции неизвестна");
        }
        if (value.verdict() != VerificationVerdict.VERIFIED) {
            throw new TestDataJourneyException(rejectedCode, "Обязательная квитанция отклонена");
        }
        return value;
    }

    TestDataPlan requirePlan(TestDataPlan plan) {
        TestDataPlan value = Objects.requireNonNull(plan, "plan");
        DocumentEnvelope envelope = value.envelope();
        requireEnvelope(value, DocumentKind.PLAN);
        if (!envelope.documentId().equals(envelope.planId())
            || envelope.parentDocumentId().isPresent()
            || !envelope.previousHash().equals(ZERO_SHA256)
            || envelope.cleanupStatus() != CleanupStatus.NOT_APPLICABLE
            || envelope.privacyStatus() != CheckStatus.NOT_EVALUATED
            || envelope.constraintsStatus() != CheckStatus.NOT_EVALUATED
            || envelope.qualityStatus() != CheckStatus.NOT_EVALUATED
            || envelope.state() != LifecycleState.PLANNED
                && envelope.state() != LifecycleState.APPROVAL_REQUIRED
            || envelope.approvalRequired() != (envelope.state() == LifecycleState.APPROVAL_REQUIRED)
            || !envelope.evidenceReceiptHash().equals(value.policyVerification().receiptHash())
            || !value.policyVerification().claimHash().equals(hashing.claimHash(value.policyClaim()))
            || value.policyVerification().verdict() != VerificationVerdict.VERIFIED) {
            throw corrupt("План J6 имеет несогласованную оболочку или политику");
        }
        return value;
    }

    ProvisionedDataset requireProvision(ProvisionedDataset provision, TestDataPlan plan) {
        ProvisionedDataset value = Objects.requireNonNull(provision, "provision");
        TestDataPlan parent = requirePlan(plan);
        DocumentEnvelope envelope = value.envelope();
        requireEnvelope(value, DocumentKind.PROVISION);
        if (!envelope.planId().equals(parent.envelope().planId())
            || !envelope.scope().equals(parent.envelope().scope())
            || !envelope.parentDocumentId().equals(java.util.Optional.of(parent.envelope().documentId()))
            || !envelope.previousHash().equals(parent.envelope().lifecycleHash())
            || envelope.state() != LifecycleState.AVAILABLE
            || !envelope.privacyStatus().passed()
            || !envelope.constraintsStatus().passed()
            || !envelope.qualityStatus().passed()
            || envelope.cleanupStatus() != CleanupStatus.NOT_APPLICABLE
            || envelope.approvalRequired() != parent.envelope().approvalRequired()
            || envelope.approvalRequired() != value.approval().isPresent()
            || !value.planHash().equals(parent.envelope().lifecycleHash())
            || !value.schemaHash().equals(parent.schemaHash())
            || !value.constraintsHash().equals(parent.constraintsHash())
            || !value.policyHash().equals(parent.policyClaim().policyHash())
            || !value.datasetId().equals(value.materialization().datasetId())
            || !value.datasetId().equals(value.validation().datasetId())
            || !value.datasetId().equals(value.storage().datasetId())
            || !envelope.retentionExpiresAt().equals(parent.envelope().retentionExpiresAt())) {
            throw corrupt("Документ выдачи набора не связан с точным планом");
        }
        String evidence = hashing.evidenceChainHash(
            value.materializationVerification().receiptHash(),
            value.validationVerification().receiptHash(),
            value.storageVerification().receiptHash());
        if (!envelope.evidenceReceiptHash().equals(evidence)
            || value.materializationVerification().verdict() != VerificationVerdict.VERIFIED
            || value.validationVerification().verdict() != VerificationVerdict.VERIFIED
            || value.storageVerification().verdict() != VerificationVerdict.VERIFIED) {
            throw corrupt("Цепочка квитанций подготовки набора повреждена");
        }
        return value;
    }

    IssuedDataset requireIssuance(IssuedDataset issued, ProvisionedDataset provision) {
        IssuedDataset value = Objects.requireNonNull(issued, "issued");
        ProvisionedDataset parent = Objects.requireNonNull(provision, "provision");
        DocumentEnvelope envelope = value.envelope();
        requireEnvelope(value, DocumentKind.ISSUANCE);
        if (!envelope.planId().equals(parent.envelope().planId())
            || !envelope.scope().equals(parent.envelope().scope())
            || !envelope.parentDocumentId().equals(java.util.Optional.of(parent.envelope().documentId()))
            || !envelope.previousHash().equals(parent.envelope().lifecycleHash())
            || envelope.state() != LifecycleState.ISSUED
            || !envelope.privacyStatus().passed()
            || !envelope.constraintsStatus().passed()
            || !envelope.qualityStatus().passed()
            || envelope.cleanupStatus() != CleanupStatus.NOT_APPLICABLE
            || !value.provisionDocumentId().equals(parent.envelope().documentId())
            || !value.provisionHash().equals(parent.envelope().lifecycleHash())
            || !value.datasetId().equals(parent.datasetId())
            || !value.manifestHash().equals(parent.materialization().manifestHash())
            || !value.contentHash().equals(parent.materialization().contentHash())
            || !value.storageHandleHash().equals(parent.storage().storageHandleHash())
            || !envelope.retentionExpiresAt().equals(parent.envelope().retentionExpiresAt())) {
            throw corrupt("Документ выдачи не связан с подготовленным набором");
        }
        String evidence = hashing.evidenceChainHash(
            value.bindingVerification().receiptHash(), value.issuanceVerification().receiptHash());
        if (!envelope.evidenceReceiptHash().equals(evidence)
            || value.bindingVerification().verdict() != VerificationVerdict.VERIFIED
            || value.issuanceVerification().verdict() != VerificationVerdict.VERIFIED) {
            throw corrupt("Цепочка квитанций привязки и выдачи повреждена");
        }
        return value;
    }

    CleanupRecord requireCleanup(CleanupRecord cleanup, IssuedDataset issued) {
        CleanupRecord value = Objects.requireNonNull(cleanup, "cleanup");
        IssuedDataset parent = Objects.requireNonNull(issued, "issued");
        DocumentEnvelope envelope = value.envelope();
        requireEnvelope(value, DocumentKind.CLEANUP);
        if (!envelope.planId().equals(parent.envelope().planId())
            || !envelope.scope().equals(parent.envelope().scope())
            || !envelope.parentDocumentId().equals(java.util.Optional.of(parent.envelope().documentId()))
            || !envelope.previousHash().equals(parent.envelope().lifecycleHash())
            || envelope.state() != LifecycleState.CLEANED
            || envelope.cleanupStatus() != CleanupStatus.DELETED
            || !envelope.privacyStatus().passed()
            || !envelope.constraintsStatus().passed()
            || !envelope.qualityStatus().passed()
            || !envelope.approvalRequired()
            || envelope.approvalReceiptHash().isEmpty()
            || !envelope.approvalReceiptHash().orElseThrow().equals(value.approval().verification().receiptHash())
            || !envelope.evidenceReceiptHash().equals(value.cleanupVerification().receiptHash())
            || !value.issuanceDocumentId().equals(parent.envelope().documentId())
            || !value.issuanceHash().equals(parent.envelope().lifecycleHash())
            || !value.datasetId().equals(parent.datasetId())
            || !value.manifestHash().equals(parent.manifestHash())
            || !value.contentHash().equals(parent.contentHash())
            || !value.storageHandleHash().equals(parent.storageHandleHash())
            || value.cleanup().status() != CleanupStatus.DELETED
            || !value.cleanup().residualScanStatus().passed()
            || value.cleanupVerification().verdict() != VerificationVerdict.VERIFIED) {
            throw corrupt("Документ фактической очистки повреждён или относится к другому набору");
        }
        return value;
    }

    LifecycleDecision requireDecision(LifecycleDecision decision) {
        LifecycleDecision value = Objects.requireNonNull(decision, "decision");
        requireEnvelope(value, DocumentKind.DECISION);
        LifecycleState expected = switch (value.status()) {
            case SUCCEEDED -> LifecycleState.SUCCEEDED;
            case BLOCKED -> LifecycleState.BLOCKED;
            case UNKNOWN -> LifecycleState.UNKNOWN;
        };
        if (value.envelope().state() != expected
            || !value.envelope().previousHash().equals(value.latestDocumentHash())
            || value.status() == DecisionStatus.SUCCEEDED
                && value.envelope().cleanupStatus() != CleanupStatus.DELETED) {
            throw corrupt("Решение жизненного цикла не совпадает с последним доказательством");
        }
        return value;
    }

    private void requireEnvelope(LifecycleDocument document, DocumentKind kind) {
        DocumentEnvelope envelope = document.envelope();
        if (envelope.kind() != kind || !envelope.lifecycleHash().equals(hashing.lifecycleHash(document))) {
            throw corrupt("Отпечаток или тип документа J6 не совпадает");
        }
    }

    private TestDataJourneyException corrupt(String message) {
        return new TestDataJourneyException(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED, message);
    }
}
