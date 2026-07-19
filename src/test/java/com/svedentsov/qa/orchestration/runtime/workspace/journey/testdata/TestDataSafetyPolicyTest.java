package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestDataSafetyPolicyTest {

    private final TestDataSafetyPolicy safety = new TestDataSafetyPolicy();
    private final TestDataJourneyFixture fixture = new TestDataJourneyFixture();

    @Test
    void approvalRequirementFailsClosedForRealMaskedSubsetAndMutationPlans() {
        PreparePlanCommand synthetic = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);

        assertThat(safety.requiresApproval(synthetic)).isFalse();
        assertThat(safety.requiresApproval(withSource(synthetic, DataSourceClass.NON_PRODUCTION_REAL))).isTrue();
        assertThat(safety.requiresApproval(withStrategy(synthetic, TestDataStrategy.MASKED))).isTrue();
        assertThat(safety.requiresApproval(withStrategy(synthetic, TestDataStrategy.SUBSET))).isTrue();
        assertThat(safety.requiresApproval(withMutation(synthetic, MutationMode.UPDATE_SOURCE))).isTrue();
        assertThat(safety.requiresApproval(withPolicy(synthetic,
            policy(synthetic.policyClaim(), false, false, true, synthetic.policyClaim().maskingPolicyHash()))))
            .isFalse();
        assertThatNullPointerException().isThrownBy(() -> safety.requiresApproval(null));
    }

    @Test
    void acceptsAllowedSyntheticMaskedAndSubsetPlans() {
        PreparePlanCommand synthetic = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand masked = command(TestDataStrategy.MASKED, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand subset = command(TestDataStrategy.SUBSET, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.INTERNAL, StorageClass.EPHEMERAL_TEST, MutationMode.READ_ONLY);

        safety.requireAllowed(synthetic, verifiedFor(synthetic));
        safety.requireAllowed(masked, verifiedFor(masked));
        safety.requireAllowed(subset, verifiedFor(subset));
    }

    @Test
    void rejectsUnknownRejectedAndOutOfWindowPrivacyPolicyProofs() {
        PreparePlanCommand command = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        ReceiptVerification verified = verifiedFor(command);

        assertFailure(() -> safety.requireAllowed(command, withVerdict(verified, VerificationVerdict.UNKNOWN)),
            TestDataFailureCode.POLICY_UNKNOWN);
        assertFailure(() -> safety.requireAllowed(command, withVerdict(verified, VerificationVerdict.REJECTED)),
            TestDataFailureCode.POLICY_REJECTED);
        assertFailure(() -> safety.requireAllowed(withRequestedAt(command, command.policyClaim().validFrom().minusNanos(1)), verified),
            TestDataFailureCode.POLICY_UNKNOWN);
        assertFailure(() -> safety.requireAllowed(withRequestedAt(command, command.policyClaim().expiresAt()), verified),
            TestDataFailureCode.POLICY_UNKNOWN);
        assertThatNullPointerException().isThrownBy(() -> safety.requireAllowed(null, verified));
        assertThatNullPointerException().isThrownBy(() -> safety.requireAllowed(command, null));
    }

    @Test
    void rejectsEveryPolicyDimensionAndBoundIndependently() {
        PreparePlanCommand base = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        ReceiptVerification verified = verifiedFor(base);

        assertForbidden(withPolicy(base, withAllowedStrategies(base.policyClaim(), List.of(TestDataStrategy.MASKED))), verified);
        assertForbidden(withPolicy(base, withAllowedSources(base.policyClaim(), List.of(DataSourceClass.GENERATED))), verified);
        assertForbidden(withPolicy(base, withAllowedSensitivities(base.policyClaim(), List.of(DataSensitivity.PUBLIC))), verified);
        assertForbidden(withPolicy(base, withAllowedStorage(base.policyClaim(), List.of(StorageClass.QUARANTINE))), verified);
        assertFailure(() -> safety.requireAllowed(withRows(base, base.policyClaim().maxRows() + 1), verified),
            TestDataFailureCode.INVALID_PLAN);
        assertFailure(() -> safety.requireAllowed(withRetention(base, base.policyClaim().maxRetentionSeconds() + 1), verified),
            TestDataFailureCode.INVALID_PLAN);
    }

    @Test
    void rejectsUnknownClassificationEvenWhenPolicyListsIt() {
        PreparePlanCommand base = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PrivacyPolicyClaim broad = new PrivacyPolicyClaim(
            base.policyClaim().policyId(), base.policyClaim().policyVersion(), base.policyClaim().policyHash(),
            List.of(TestDataStrategy.values()), List.of(DataSourceClass.values()),
            List.of(DataSensitivity.values()), List.of(StorageClass.values()),
            base.policyClaim().maxRows(), base.policyClaim().maxRetentionSeconds(),
            base.policyClaim().minimumQualityScore(), true, true, true,
            base.policyClaim().maskingPolicyHash(), base.policyClaim().validFrom(),
            base.policyClaim().expiresAt(), base.policyClaim().receiptDigest());

        assertUnknown(withPolicy(withSource(base, DataSourceClass.UNKNOWN), broad), verifiedFor(base));
        assertUnknown(withPolicy(withSensitivity(base, DataSensitivity.UNKNOWN), broad), verifiedFor(base));
        assertUnknown(withPolicy(withStorage(base, StorageClass.UNKNOWN), broad), verifiedFor(base));
        assertUnknown(withPolicy(withMutation(base, MutationMode.UNKNOWN), broad), verifiedFor(base));
    }

    @Test
    void rejectsForbiddenProductionReadAndSourceMutation() {
        PreparePlanCommand production = command(TestDataStrategy.MASKED, DataSourceClass.PRODUCTION_REAL,
            DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand mutation = command(TestDataStrategy.MASKED, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST, MutationMode.UPDATE_SOURCE);
        production = withPolicy(production,
            policy(production.policyClaim(), false, false, true, production.policyClaim().maskingPolicyHash()));
        mutation = withPolicy(mutation,
            policy(mutation.policyClaim(), true, false, true, mutation.policyClaim().maskingPolicyHash()));
        ReceiptVerification productionProof = verifiedFor(command(TestDataStrategy.MASKED,
            DataSourceClass.PRODUCTION_REAL, DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST,
            MutationMode.READ_ONLY));
        ReceiptVerification mutationProof = verifiedFor(command(TestDataStrategy.MASKED,
            DataSourceClass.NON_PRODUCTION_REAL, DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST,
            MutationMode.READ_ONLY));

        PreparePlanCommand finalProduction = production;
        assertFailure(() -> safety.requireAllowed(finalProduction, productionProof), TestDataFailureCode.SOURCE_FORBIDDEN);
        PreparePlanCommand finalMutation = mutation;
        assertFailure(() -> safety.requireAllowed(finalMutation, mutationProof), TestDataFailureCode.SOURCE_FORBIDDEN);
    }

    @Test
    void enforcesStrategySpecificSourceAndMaskingRules() {
        PreparePlanCommand syntheticReal = command(TestDataStrategy.SYNTHETIC, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand syntheticMutation = command(TestDataStrategy.SYNTHETIC, DataSourceClass.GENERATED,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.UPDATE_SOURCE);
        syntheticMutation = withPolicy(syntheticMutation,
            policy(syntheticMutation.policyClaim(), true, true, true, syntheticMutation.policyClaim().maskingPolicyHash()));
        PreparePlanCommand maskedGenerated = command(TestDataStrategy.MASKED, DataSourceClass.GENERATED,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand maskedWithoutPolicy = command(TestDataStrategy.MASKED, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        maskedWithoutPolicy = withPolicy(maskedWithoutPolicy,
            policy(maskedWithoutPolicy.policyClaim(), true, false, true, ""));
        PreparePlanCommand subsetGenerated = command(TestDataStrategy.SUBSET, DataSourceClass.GENERATED,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);
        PreparePlanCommand subsetSensitive = command(TestDataStrategy.SUBSET, DataSourceClass.NON_PRODUCTION_REAL,
            DataSensitivity.CONFIDENTIAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY);

        ReceiptVerification syntheticProof = verifiedFor(command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY));
        ReceiptVerification maskedProof = verifiedFor(command(TestDataStrategy.MASKED,
            DataSourceClass.NON_PRODUCTION_REAL, DataSensitivity.PERSONAL, StorageClass.ENCRYPTED_TEST,
            MutationMode.READ_ONLY));
        ReceiptVerification subsetProof = verifiedFor(command(TestDataStrategy.SUBSET,
            DataSourceClass.NON_PRODUCTION_REAL, DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST,
            MutationMode.READ_ONLY));

        assertFailure(() -> safety.requireAllowed(syntheticReal, syntheticProof),
            TestDataFailureCode.SOURCE_FORBIDDEN);
        PreparePlanCommand finalSyntheticMutation = syntheticMutation;
        assertFailure(() -> safety.requireAllowed(finalSyntheticMutation, verifiedFor(command(TestDataStrategy.SYNTHETIC,
            DataSourceClass.GENERATED, DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY))),
            TestDataFailureCode.SOURCE_FORBIDDEN);
        assertFailure(() -> safety.requireAllowed(maskedGenerated, maskedProof),
            TestDataFailureCode.INVALID_PLAN);
        PreparePlanCommand finalMaskedWithoutPolicy = maskedWithoutPolicy;
        assertFailure(() -> safety.requireAllowed(finalMaskedWithoutPolicy, maskedProof),
            TestDataFailureCode.POLICY_UNKNOWN);
        assertFailure(() -> safety.requireAllowed(subsetGenerated, subsetProof),
            TestDataFailureCode.INVALID_PLAN);
        assertFailure(() -> safety.requireAllowed(subsetSensitive, subsetProof),
            TestDataFailureCode.PRIVACY_FORBIDDEN);
    }

    @Test
    void selectsProvisionApprovalOperationFromMutationMode() {
        TestDataPlan readOnly = plan(command(TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY));
        TestDataPlan mutation = new TestDataPlan(
            readOnly.envelope(), readOnly.journeyId(), readOnly.purpose(), readOnly.sourceSnapshotHash(),
            readOnly.schemaHash(), readOnly.constraintsHash(), readOnly.requestedRows(), readOnly.deterministicSeed(),
            readOnly.storageClass(), MutationMode.DELETE_SOURCE, readOnly.retentionSeconds(), readOnly.policyClaim(),
            readOnly.policyVerification(), readOnly.requestedBy());

        assertThat(safety.provisionOperation(readOnly)).isEqualTo(ApprovalOperation.MATERIALIZE_REAL_DATA);
        assertThat(safety.provisionOperation(mutation)).isEqualTo(ApprovalOperation.MUTATE_SOURCE);
    }

    private PreparePlanCommand command(
        TestDataStrategy strategy,
        DataSourceClass source,
        DataSensitivity sensitivity,
        StorageClass storage,
        MutationMode mutation
    ) {
        PreparePlanCommand base = fixture.planCommand(strategy, source, sensitivity, "policy-test-" + fixture.hash(
            strategy + ":" + source + ":" + sensitivity + ":" + storage + ":" + mutation));
        return copy(base, strategy, source, sensitivity, storage, mutation, base.requestedRows(),
            base.retentionSeconds(), base.policyClaim(), base.requestedAt());
    }

    private TestDataPlan plan(PreparePlanCommand command) {
        return fixture.service().prepare(command).block();
    }

    private ReceiptVerification verifiedFor(PreparePlanCommand command) {
        PreparePlanCommand valid = copy(command, command.strategy(), command.sourceClass(), command.sensitivity(),
            command.storageClass(), MutationMode.READ_ONLY, Math.min(command.requestedRows(), command.policyClaim().maxRows()),
            Math.min(command.retentionSeconds(), command.policyClaim().maxRetentionSeconds()),
            fixture.planCommand(command.strategy(), command.sourceClass(), command.sensitivity(),
                "proof-" + fixture.hash(command.idempotencyKey())).policyClaim(), TestDataJourneyFixture.BASE);
        return plan(valid).policyVerification();
    }

    private PreparePlanCommand withStrategy(PreparePlanCommand value, TestDataStrategy strategy) {
        return copy(value, strategy, value.sourceClass(), value.sensitivity(), value.storageClass(), value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withSource(PreparePlanCommand value, DataSourceClass source) {
        return copy(value, value.strategy(), source, value.sensitivity(), value.storageClass(), value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withSensitivity(PreparePlanCommand value, DataSensitivity sensitivity) {
        return copy(value, value.strategy(), value.sourceClass(), sensitivity, value.storageClass(), value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withStorage(PreparePlanCommand value, StorageClass storage) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), storage, value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withMutation(PreparePlanCommand value, MutationMode mutation) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), value.storageClass(), mutation,
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withRows(PreparePlanCommand value, long rows) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), value.storageClass(), value.mutationMode(),
            rows, value.retentionSeconds(), value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withRetention(PreparePlanCommand value, long retention) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), value.storageClass(), value.mutationMode(),
            value.requestedRows(), retention, value.policyClaim(), value.requestedAt());
    }

    private PreparePlanCommand withPolicy(PreparePlanCommand value, PrivacyPolicyClaim policy) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), value.storageClass(), value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), policy, value.requestedAt());
    }

    private PreparePlanCommand withRequestedAt(PreparePlanCommand value, Instant requestedAt) {
        return copy(value, value.strategy(), value.sourceClass(), value.sensitivity(), value.storageClass(), value.mutationMode(),
            value.requestedRows(), value.retentionSeconds(), value.policyClaim(), requestedAt);
    }

    private PreparePlanCommand copy(
        PreparePlanCommand value,
        TestDataStrategy strategy,
        DataSourceClass source,
        DataSensitivity sensitivity,
        StorageClass storage,
        MutationMode mutation,
        long rows,
        long retention,
        PrivacyPolicyClaim policy,
        Instant requestedAt
    ) {
        return new PreparePlanCommand(
            value.planId(), value.journeyId(), value.policyVerificationRequestId(), value.scope(), value.purpose(),
            strategy, source, sensitivity, value.sourceSnapshotHash(), value.schemaHash(), value.constraintsHash(),
            rows, value.deterministicSeed(), storage, mutation, retention, policy, value.requestedBy(),
            value.idempotencyKey(), requestedAt);
    }

    private PrivacyPolicyClaim policy(
        PrivacyPolicyClaim value,
        boolean allowProductionRead,
        boolean allowSourceMutation,
        boolean requireApproval,
        String maskingPolicyHash
    ) {
        return new PrivacyPolicyClaim(
            value.policyId(), value.policyVersion(), value.policyHash(), value.allowedStrategies(), value.allowedSources(),
            value.allowedSensitivities(), value.allowedStorageClasses(), value.maxRows(), value.maxRetentionSeconds(),
            value.minimumQualityScore(), allowProductionRead, allowSourceMutation, requireApproval, maskingPolicyHash,
            value.validFrom(), value.expiresAt(), value.receiptDigest());
    }

    private PrivacyPolicyClaim withAllowedStrategies(PrivacyPolicyClaim value, List<TestDataStrategy> allowed) {
        return new PrivacyPolicyClaim(value.policyId(), value.policyVersion(), value.policyHash(), allowed,
            value.allowedSources(), value.allowedSensitivities(), value.allowedStorageClasses(), value.maxRows(),
            value.maxRetentionSeconds(), value.minimumQualityScore(), value.allowProductionRead(),
            value.allowSourceMutation(), value.requireApprovalForRealData(), value.maskingPolicyHash(),
            value.validFrom(), value.expiresAt(), value.receiptDigest());
    }

    private PrivacyPolicyClaim withAllowedSources(PrivacyPolicyClaim value, List<DataSourceClass> allowed) {
        return new PrivacyPolicyClaim(value.policyId(), value.policyVersion(), value.policyHash(), value.allowedStrategies(),
            allowed, value.allowedSensitivities(), value.allowedStorageClasses(), value.maxRows(),
            value.maxRetentionSeconds(), value.minimumQualityScore(), value.allowProductionRead(),
            value.allowSourceMutation(), value.requireApprovalForRealData(), value.maskingPolicyHash(),
            value.validFrom(), value.expiresAt(), value.receiptDigest());
    }

    private PrivacyPolicyClaim withAllowedSensitivities(PrivacyPolicyClaim value, List<DataSensitivity> allowed) {
        return new PrivacyPolicyClaim(value.policyId(), value.policyVersion(), value.policyHash(), value.allowedStrategies(),
            value.allowedSources(), allowed, value.allowedStorageClasses(), value.maxRows(), value.maxRetentionSeconds(),
            value.minimumQualityScore(), value.allowProductionRead(), value.allowSourceMutation(),
            value.requireApprovalForRealData(), value.maskingPolicyHash(), value.validFrom(), value.expiresAt(),
            value.receiptDigest());
    }

    private PrivacyPolicyClaim withAllowedStorage(PrivacyPolicyClaim value, List<StorageClass> allowed) {
        return new PrivacyPolicyClaim(value.policyId(), value.policyVersion(), value.policyHash(), value.allowedStrategies(),
            value.allowedSources(), value.allowedSensitivities(), allowed, value.maxRows(), value.maxRetentionSeconds(),
            value.minimumQualityScore(), value.allowProductionRead(), value.allowSourceMutation(),
            value.requireApprovalForRealData(), value.maskingPolicyHash(), value.validFrom(), value.expiresAt(),
            value.receiptDigest());
    }

    private ReceiptVerification withVerdict(ReceiptVerification value, VerificationVerdict verdict) {
        return new ReceiptVerification(
            value.requestId(), value.kind(), value.actionHash(), value.claimHash(), value.externalReceiptDigest(), verdict,
            value.verifierId(), value.verificationEvidenceHash(), value.verifiedAt(), value.expiresAt(), value.receiptHash());
    }

    private void assertForbidden(PreparePlanCommand command, ReceiptVerification verification) {
        assertFailure(() -> safety.requireAllowed(command, verification), TestDataFailureCode.SOURCE_FORBIDDEN);
    }

    private void assertUnknown(PreparePlanCommand command, ReceiptVerification verification) {
        assertFailure(() -> safety.requireAllowed(command, verification), TestDataFailureCode.POLICY_UNKNOWN);
    }

    private void assertFailure(Runnable action, TestDataFailureCode code) {
        assertThatThrownBy(action::run)
            .isInstanceOf(TestDataJourneyException.class)
            .satisfies(error -> assertThat(((TestDataJourneyException) error).code()).isEqualTo(code));
    }
}
