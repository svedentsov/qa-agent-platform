package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import java.time.Instant;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Закрытая политика выбора synthetic/masked/subset, приватности, хранения и опасных действий. */
final class TestDataSafetyPolicy {

    boolean requiresApproval(PreparePlanCommand command) {
        PreparePlanCommand value = Objects.requireNonNull(command, "command");
        PrivacyPolicyClaim policy = value.policyClaim();
        return value.sourceClass().realData()
            || value.strategy() == TestDataStrategy.MASKED
            || value.strategy() == TestDataStrategy.SUBSET
            || value.mutationMode().dangerous()
            || policy.requireApprovalForRealData() && value.sourceClass().realData();
    }

    void requireAllowed(PreparePlanCommand command, ReceiptVerification policyVerification) {
        PreparePlanCommand value = Objects.requireNonNull(command, "command");
        ReceiptVerification verification = Objects.requireNonNull(policyVerification, "policyVerification");
        PrivacyPolicyClaim policy = value.policyClaim();
        if (verification.verdict() == VerificationVerdict.UNKNOWN) {
            throw failure(TestDataFailureCode.POLICY_UNKNOWN, "Политика приватности не подтверждена");
        }
        if (verification.verdict() != VerificationVerdict.VERIFIED) {
            throw failure(TestDataFailureCode.POLICY_REJECTED, "Политика приватности отклонена проверяющим");
        }
        if (value.requestedAt().isBefore(policy.validFrom()) || !value.requestedAt().isBefore(policy.expiresAt())) {
            throw failure(TestDataFailureCode.POLICY_UNKNOWN, "Политика приватности ещё не действует или истекла");
        }
        if (!policy.allowedStrategies().contains(value.strategy())
            || !policy.allowedSources().contains(value.sourceClass())
            || !policy.allowedSensitivities().contains(value.sensitivity())
            || !policy.allowedStorageClasses().contains(value.storageClass())) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN, "Политика не разрешает выбранный источник, метод или хранение");
        }
        if (value.requestedRows() > policy.maxRows()
            || value.retentionSeconds() > policy.maxRetentionSeconds()) {
            throw failure(TestDataFailureCode.INVALID_PLAN, "Объём или срок хранения превышает политику");
        }
        if (value.sourceClass() == DataSourceClass.UNKNOWN
            || value.sensitivity() == DataSensitivity.UNKNOWN
            || value.storageClass() == StorageClass.UNKNOWN
            || value.mutationMode() == MutationMode.UNKNOWN) {
            throw failure(TestDataFailureCode.POLICY_UNKNOWN, "Класс источника, чувствительность, хранение или действие неизвестны");
        }
        if (value.sourceClass() == DataSourceClass.PRODUCTION_REAL && !policy.allowProductionRead()) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN, "Чтение производственного источника запрещено политикой");
        }
        if (value.mutationMode().dangerous() && !policy.allowSourceMutation()) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN, "Изменение источника запрещено политикой");
        }
        switch (value.strategy()) {
            case SYNTHETIC -> requireSynthetic(value);
            case MASKED -> requireMasked(value, policy);
            case SUBSET -> requireSubset(value);
        }
    }

    ApprovalOperation provisionOperation(TestDataPlan plan) {
        return plan.mutationMode().dangerous()
            ? ApprovalOperation.MUTATE_SOURCE
            : ApprovalOperation.MATERIALIZE_REAL_DATA;
    }

    void requireApproval(
        TestDataPlan plan,
        ApprovalClaim claim,
        ReceiptVerification verification,
        String expectedActionHash,
        String requester,
        Instant at,
        ApprovalOperation expectedOperation,
        TestDataHashing hashing
    ) {
        ApprovalClaim value = Objects.requireNonNull(claim, "claim");
        ReceiptVerification proof = Objects.requireNonNull(verification, "verification");
        if (!value.actionHash().equals(expectedActionHash)
            || !value.scopeHash().equals(hashing.scopeHash(plan.envelope().scope()))
            || !value.policyHash().equals(plan.policyClaim().policyHash())
            || value.operation() != expectedOperation
            || !value.requestedBy().equals(requester)) {
            throw failure(TestDataFailureCode.APPROVAL_SCOPE_MISMATCH, "Разрешение относится к другому действию или области");
        }
        if (value.approvedBy().equalsIgnoreCase(requester)) {
            throw failure(TestDataFailureCode.APPROVAL_REJECTED, "Инициатор не может сам подтвердить опасное действие");
        }
        if (at.isBefore(value.approvedAt()) || !at.isBefore(value.expiresAt())) {
            throw failure(TestDataFailureCode.APPROVAL_UNKNOWN, "Разрешение ещё не действует или истекло");
        }
        if (proof.verdict() == VerificationVerdict.UNKNOWN) {
            throw failure(TestDataFailureCode.APPROVAL_UNKNOWN, "Подлинность разрешения неизвестна");
        }
        if (proof.verdict() != VerificationVerdict.VERIFIED) {
            throw failure(TestDataFailureCode.APPROVAL_REJECTED, "Разрешение не прошло проверку");
        }
    }

    void requireMaterialization(
        MaterializationRequest request,
        TestDataPlan plan,
        MaterializationClaim claim
    ) {
        MaterializationClaim value = Objects.requireNonNull(claim, "claim");
        DocumentEnvelope envelope = plan.envelope();
        if (!value.datasetId().equals(request.datasetId())
            || !value.planId().equals(envelope.planId())
            || !value.scope().equals(envelope.scope())
            || value.strategy() != envelope.strategy()
            || !value.sourceSnapshotHash().equals(plan.sourceSnapshotHash())
            || !value.schemaHash().equals(plan.schemaHash())
            || !value.constraintsHash().equals(plan.constraintsHash())
            || !value.deterministicSeed().equals(plan.deterministicSeed())
            || value.rowCount() > plan.requestedRows()) {
            throw failure(TestDataFailureCode.MATERIALIZATION_MISMATCH, "Манифест не совпадает с планом данных");
        }
        if (envelope.strategy() == TestDataStrategy.MASKED
            && !value.maskingPolicyHash().equals(plan.policyClaim().maskingPolicyHash())) {
            throw failure(TestDataFailureCode.MATERIALIZATION_MISMATCH, "Маскирование выполнено по другой политике");
        }
        if (envelope.strategy() != TestDataStrategy.MASKED && !value.maskingPolicyHash().isEmpty()) {
            throw failure(TestDataFailureCode.MATERIALIZATION_MISMATCH, "Неприменимое маскирование указано для другого метода");
        }
    }

    void requireValidation(TestDataPlan plan, MaterializationClaim materialization, ValidationClaim validation) {
        ValidationClaim value = Objects.requireNonNull(validation, "validation");
        if (!value.datasetId().equals(materialization.datasetId())
            || !value.manifestHash().equals(materialization.manifestHash())
            || !value.schemaHash().equals(plan.schemaHash())
            || !value.constraintsHash().equals(plan.constraintsHash())
            || value.actualRows() != materialization.rowCount()
            || value.validatedAt().isBefore(materialization.producedAt())) {
            throw failure(TestDataFailureCode.VALIDATION_FAILED, "Проверка относится к другому набору или схеме");
        }
        if (unknown(value.schemaStatus(), value.constraintsStatus(), value.qualityStatus(), value.privacyStatus(),
            value.directIdentifierStatus())
            || value.maskingStatus() == CheckStatus.UNKNOWN
            || value.maskingStatus() == CheckStatus.NOT_EVALUATED
                && plan.envelope().strategy() == TestDataStrategy.MASKED) {
            throw failure(TestDataFailureCode.VALIDATION_UNKNOWN, "Хотя бы один обязательный результат проверки неизвестен");
        }
        if (!value.schemaStatus().passed()
            || !value.constraintsStatus().passed()
            || !value.qualityStatus().passed()
            || !value.privacyStatus().passed()
            || !value.directIdentifierStatus().passed()
            || value.constraintViolations() != 0
            || value.directIdentifierCount() != 0
            || value.qualityScore() < plan.policyClaim().minimumQualityScore()) {
            throw failure(TestDataFailureCode.VALIDATION_FAILED, "Набор не прошёл схему, ограничения, качество или приватность");
        }
        if (plan.envelope().strategy() == TestDataStrategy.MASKED
            && (!value.maskingStatus().passed() || value.maskedFieldCount() < 1)) {
            throw failure(TestDataFailureCode.VALIDATION_FAILED, "Маскирование реальных данных не подтверждено");
        }
    }

    void requireStorage(
        TestDataPlan plan,
        MaterializationClaim materialization,
        ValidationClaim validation,
        StorageClaim storage
    ) {
        StorageClaim value = Objects.requireNonNull(storage, "storage");
        if (!value.datasetId().equals(materialization.datasetId())
            || !value.manifestHash().equals(materialization.manifestHash())
            || !value.contentHash().equals(materialization.contentHash())
            || value.storageClass() != plan.storageClass()
            || !value.retentionExpiresAt().equals(plan.envelope().retentionExpiresAt())
            || value.storedAt().isBefore(validation.validatedAt())) {
            throw failure(TestDataFailureCode.STORAGE_MISMATCH, "Квитанция хранения не совпадает с набором или сроком");
        }
        if (value.encryptionStatus() == CheckStatus.UNKNOWN
            || value.accessPolicyStatus() == CheckStatus.UNKNOWN
            || value.encryptionStatus() == CheckStatus.NOT_EVALUATED
            || value.accessPolicyStatus() == CheckStatus.NOT_EVALUATED) {
            throw failure(TestDataFailureCode.STORAGE_UNKNOWN, "Шифрование или доступ к хранилищу не подтверждены");
        }
        if (!value.encryptionStatus().passed() || !value.accessPolicyStatus().passed()) {
            throw failure(TestDataFailureCode.STORAGE_MISMATCH, "Хранилище не прошло проверку шифрования или доступа");
        }
    }

    void requireBinding(BindingRequest request, BindingClaim claim) {
        BindingClaim value = Objects.requireNonNull(claim, "claim");
        if (!value.datasetId().equals(request.datasetId())
            || !value.manifestHash().equals(request.manifestHash())
            || !value.bindingsHash().equals(request.bindingsHash())
            || value.bindingCount() != request.bindings().size()
            || value.boundAt().isBefore(request.requestedAt())) {
            throw failure(TestDataFailureCode.BINDING_MISMATCH, "Квитанция привязки относится к другому набору тестов");
        }
        if (value.status() == CheckStatus.UNKNOWN || value.status() == CheckStatus.NOT_EVALUATED) {
            throw failure(TestDataFailureCode.BINDING_UNKNOWN, "Привязка данных не подтверждена");
        }
        if (!value.status().passed()) {
            throw failure(TestDataFailureCode.BINDING_MISMATCH, "Привязка данных завершилась ошибкой");
        }
    }

    void requireIssuance(IssuanceRequest request, BindingClaim binding, IssuanceClaim claim) {
        IssuanceClaim value = Objects.requireNonNull(claim, "claim");
        if (!value.datasetId().equals(request.datasetId())
            || !value.bindingReceiptId().equals(binding.bindingReceiptId())
            || !value.storageHandleHash().equals(request.storageHandleHash())
            || !value.audienceHash().equals(request.audienceHash())
            || value.expiresAt().isAfter(request.retentionExpiresAt())
            || value.issuedAt().isBefore(request.requestedAt())
            || value.issuedAt().isBefore(binding.boundAt())) {
            throw failure(TestDataFailureCode.ISSUANCE_MISMATCH, "Квитанция выдачи не совпадает с привязкой, аудиторией или сроком");
        }
        if (value.status() == CheckStatus.UNKNOWN || value.status() == CheckStatus.NOT_EVALUATED) {
            throw failure(TestDataFailureCode.ISSUANCE_UNKNOWN, "Выдача набора не подтверждена");
        }
        if (!value.status().passed()) {
            throw failure(TestDataFailureCode.ISSUANCE_MISMATCH, "Выдача набора завершилась ошибкой");
        }
    }

    void requireCleanup(CleanupRequest request, CleanupClaim claim) {
        CleanupClaim value = Objects.requireNonNull(claim, "claim");
        if (!value.datasetId().equals(request.datasetId())
            || !value.manifestHash().equals(request.manifestHash())
            || !value.contentHash().equals(request.contentHash())
            || !value.storageHandleHash().equals(request.storageHandleHash())
            || value.cleanedAt().isBefore(request.requestedAt())) {
            throw failure(TestDataFailureCode.CLEANUP_FAILED, "Квитанция очистки относится к другому набору или времени");
        }
        if (value.status() == CleanupStatus.UNKNOWN
            || value.residualScanStatus() == CheckStatus.UNKNOWN
            || value.residualScanStatus() == CheckStatus.NOT_EVALUATED) {
            throw failure(TestDataFailureCode.CLEANUP_UNKNOWN, "Фактическая очистка или проверка остатков неизвестна");
        }
        if (value.status() != CleanupStatus.DELETED
            || !value.residualScanStatus().passed()
            || value.deletedObjectCount() < 1) {
            throw failure(TestDataFailureCode.CLEANUP_FAILED, "Удаление данных и отсутствие остатков не подтверждены");
        }
    }

    private void requireSynthetic(PreparePlanCommand value) {
        if (value.sourceClass() != DataSourceClass.NONE && value.sourceClass() != DataSourceClass.GENERATED) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN, "Синтетический путь не должен читать реальные данные");
        }
        if (value.mutationMode().dangerous()) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN, "Синтетический путь не должен изменять исходную систему");
        }
    }

    private void requireMasked(PreparePlanCommand value, PrivacyPolicyClaim policy) {
        if (!value.sourceClass().realData()) {
            throw failure(TestDataFailureCode.INVALID_PLAN, "Маскирование требует явно классифицированный реальный источник");
        }
        if (policy.maskingPolicyHash().isEmpty()) {
            throw failure(TestDataFailureCode.POLICY_UNKNOWN, "Не указана проверенная политика маскирования");
        }
    }

    private void requireSubset(PreparePlanCommand value) {
        if (!value.sourceClass().realData()) {
            throw failure(TestDataFailureCode.INVALID_PLAN, "Подмножество требует явно классифицированный реальный источник");
        }
        if (value.sensitivity().sensitive()) {
            throw failure(TestDataFailureCode.PRIVACY_FORBIDDEN, "Немаскированное подмножество чувствительных данных запрещено");
        }
    }

    private boolean unknown(CheckStatus... statuses) {
        for (CheckStatus status : statuses) {
            if (status == CheckStatus.UNKNOWN || status == CheckStatus.NOT_EVALUATED) {
                return true;
            }
        }
        return false;
    }

    private TestDataJourneyException failure(TestDataFailureCode code, String message) {
        return new TestDataJourneyException(code, message);
    }
}
