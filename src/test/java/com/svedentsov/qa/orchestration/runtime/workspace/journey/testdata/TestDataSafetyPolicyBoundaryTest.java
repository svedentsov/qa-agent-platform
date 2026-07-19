package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TestDataSafetyPolicyBoundaryTest {

    private static final String OTHER_HASH = "f".repeat(64);
    private static final String SECOND_HASH = "e".repeat(64);
    private final TestDataSafetyPolicy safety = new TestDataSafetyPolicy();
    private TestDataJourneyFixture.Lifecycle lifecycle;
    private TestDataPlan plan;
    private ProvisionedDataset provision;
    private IssuedDataset issued;

    @BeforeEach
    void setUp() {
        lifecycle = new TestDataJourneyFixture().fullSyntheticLifecycle();
        plan = lifecycle.plan();
        provision = lifecycle.provision();
        issued = lifecycle.issued();
    }

    @Test
    void materializationRejectsEveryCoordinateAndStrategySpecificMutation() {
        MaterializationRequest request = materializationRequest();
        MaterializationClaim base = provision.materialization();
        assertThatCode(() -> safety.requireMaterialization(request, plan, base)).doesNotThrowAnyException();

        List<Consumer<MaterializationClaim>> mutations = List.of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.planId()).thenReturn(UUID.randomUUID()),
            value -> when(value.scope()).thenReturn(otherScope()),
            value -> when(value.strategy()).thenReturn(TestDataStrategy.SUBSET),
            value -> when(value.sourceSnapshotHash()).thenReturn(OTHER_HASH),
            value -> when(value.schemaHash()).thenReturn(OTHER_HASH),
            value -> when(value.constraintsHash()).thenReturn(OTHER_HASH),
            value -> when(value.deterministicSeed()).thenReturn("other-seed"),
            value -> when(value.rowCount()).thenReturn(plan.requestedRows() + 1)
        );
        for (Consumer<MaterializationClaim> mutation : mutations) {
            MaterializationClaim changed = view(base, MaterializationClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireMaterialization(request, plan, changed));
        }

        TestDataPlan maskedPlan = maskedPlan();
        MaterializationClaim masked = view(base, MaterializationClaim.class);
        when(masked.strategy()).thenReturn(TestDataStrategy.MASKED);
        String maskingPolicyHash = maskedPlan.policyClaim().maskingPolicyHash();
        when(masked.maskingPolicyHash()).thenReturn(maskingPolicyHash);
        assertThatCode(() -> safety.requireMaterialization(request, maskedPlan, masked)).doesNotThrowAnyException();
        when(masked.maskingPolicyHash()).thenReturn(SECOND_HASH);
        rejected(() -> safety.requireMaterialization(request, maskedPlan, masked));

        MaterializationClaim inapplicableMask = view(base, MaterializationClaim.class);
        when(inapplicableMask.maskingPolicyHash()).thenReturn(OTHER_HASH);
        rejected(() -> safety.requireMaterialization(request, plan, inapplicableMask));
    }

    @Test
    void validationRejectsEveryBindingUnknownFailureAndMaskedMutation() {
        MaterializationClaim materialization = provision.materialization();
        ValidationClaim base = provision.validation();
        assertThatCode(() -> safety.requireValidation(plan, materialization, base)).doesNotThrowAnyException();

        List<Consumer<ValidationClaim>> bindingMutations = List.of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.manifestHash()).thenReturn(OTHER_HASH),
            value -> when(value.schemaHash()).thenReturn(OTHER_HASH),
            value -> when(value.constraintsHash()).thenReturn(OTHER_HASH),
            value -> when(value.actualRows()).thenReturn(materialization.rowCount() + 1),
            value -> when(value.validatedAt()).thenReturn(materialization.producedAt().minusNanos(1))
        );
        for (Consumer<ValidationClaim> mutation : bindingMutations) {
            ValidationClaim changed = view(base, ValidationClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireValidation(plan, materialization, changed));
        }

        for (Consumer<ValidationClaim> mutation : List.<Consumer<ValidationClaim>>of(
            value -> when(value.schemaStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.constraintsStatus()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.qualityStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.privacyStatus()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.directIdentifierStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.maskingStatus()).thenReturn(CheckStatus.UNKNOWN)
        )) {
            ValidationClaim changed = view(base, ValidationClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireValidation(plan, materialization, changed));
        }

        for (Consumer<ValidationClaim> mutation : List.<Consumer<ValidationClaim>>of(
            value -> when(value.schemaStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.constraintsStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.qualityStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.privacyStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.directIdentifierStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.constraintViolations()).thenReturn(1L),
            value -> when(value.directIdentifierCount()).thenReturn(1L),
            value -> when(value.qualityScore()).thenReturn(0.1)
        )) {
            ValidationClaim changed = view(base, ValidationClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireValidation(plan, materialization, changed));
        }

        TestDataPlan maskedPlan = maskedPlan();
        ValidationClaim masked = view(base, ValidationClaim.class);
        when(masked.maskingStatus()).thenReturn(CheckStatus.PASSED);
        when(masked.maskedFieldCount()).thenReturn(1L);
        assertThatCode(() -> safety.requireValidation(maskedPlan, materialization, masked)).doesNotThrowAnyException();
        when(masked.maskingStatus()).thenReturn(CheckStatus.NOT_EVALUATED);
        rejected(() -> safety.requireValidation(maskedPlan, materialization, masked));
        when(masked.maskingStatus()).thenReturn(CheckStatus.FAILED);
        rejected(() -> safety.requireValidation(maskedPlan, materialization, masked));
        when(masked.maskingStatus()).thenReturn(CheckStatus.PASSED);
        when(masked.maskedFieldCount()).thenReturn(0L);
        rejected(() -> safety.requireValidation(maskedPlan, materialization, masked));

        assertThat(unknown(CheckStatus.PASSED, CheckStatus.PASSED)).isFalse();
        assertThat(unknown(CheckStatus.UNKNOWN)).isTrue();
        assertThat(unknown(CheckStatus.NOT_EVALUATED)).isTrue();
    }

    @Test
    void storageRejectsEveryCoordinateUnknownAndFailedControl() {
        MaterializationClaim materialization = provision.materialization();
        ValidationClaim validation = provision.validation();
        StorageClaim base = provision.storage();
        assertThatCode(() -> safety.requireStorage(plan, materialization, validation, base))
            .doesNotThrowAnyException();

        for (Consumer<StorageClaim> mutation : List.<Consumer<StorageClaim>>of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.manifestHash()).thenReturn(OTHER_HASH),
            value -> when(value.contentHash()).thenReturn(OTHER_HASH),
            value -> when(value.storageClass()).thenReturn(StorageClass.QUARANTINE),
            value -> when(value.retentionExpiresAt()).thenReturn(plan.envelope().retentionExpiresAt().minusSeconds(1)),
            value -> when(value.storedAt()).thenReturn(validation.validatedAt().minusNanos(1)),
            value -> when(value.encryptionStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.accessPolicyStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.encryptionStatus()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.accessPolicyStatus()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.encryptionStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.accessPolicyStatus()).thenReturn(CheckStatus.FAILED)
        )) {
            StorageClaim changed = view(base, StorageClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireStorage(plan, materialization, validation, changed));
        }
    }

    @Test
    void bindingRejectsEveryCoordinateUnknownAndFailedStatus() {
        BindingRequest request = bindingRequest();
        BindingClaim base = issued.binding();
        long bindingCount = request.bindings().size();
        Instant bindingRequestedAt = request.requestedAt();
        assertThatCode(() -> safety.requireBinding(request, base)).doesNotThrowAnyException();

        for (Consumer<BindingClaim> mutation : List.<Consumer<BindingClaim>>of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.manifestHash()).thenReturn(OTHER_HASH),
            value -> when(value.bindingsHash()).thenReturn(OTHER_HASH),
            value -> when(value.bindingCount()).thenReturn(bindingCount + 1L),
            value -> when(value.boundAt()).thenReturn(bindingRequestedAt.minusNanos(1)),
            value -> when(value.status()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.status()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.status()).thenReturn(CheckStatus.FAILED)
        )) {
            BindingClaim changed = view(base, BindingClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireBinding(request, changed));
        }
    }

    @Test
    void issuanceRejectsEveryCoordinateTimeUnknownAndFailedStatus() {
        IssuanceRequest request = issuanceRequest();
        BindingClaim binding = issued.binding();
        IssuanceClaim base = issued.issuance();
        Instant retentionExpiresAt = request.retentionExpiresAt();
        Instant issuanceRequestedAt = request.requestedAt();
        Instant boundAt = binding.boundAt();
        assertThatCode(() -> safety.requireIssuance(request, binding, base)).doesNotThrowAnyException();

        for (Consumer<IssuanceClaim> mutation : List.<Consumer<IssuanceClaim>>of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.bindingReceiptId()).thenReturn(UUID.randomUUID()),
            value -> when(value.storageHandleHash()).thenReturn(OTHER_HASH),
            value -> when(value.audienceHash()).thenReturn(OTHER_HASH),
            value -> when(value.expiresAt()).thenReturn(retentionExpiresAt.plusSeconds(1)),
            value -> when(value.issuedAt()).thenReturn(issuanceRequestedAt.minusNanos(1)),
            value -> when(value.issuedAt()).thenReturn(boundAt.minusNanos(1)),
            value -> when(value.status()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.status()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.status()).thenReturn(CheckStatus.FAILED)
        )) {
            IssuanceClaim changed = view(base, IssuanceClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireIssuance(request, binding, changed));
        }
    }

    @Test
    void cleanupRejectsEveryCoordinateUnknownAndIncompleteDeletion() {
        CleanupRequest request = cleanupRequest();
        CleanupClaim base = lifecycle.cleanup().cleanup();
        Instant cleanupRequestedAt = request.requestedAt();
        assertThatCode(() -> safety.requireCleanup(request, base)).doesNotThrowAnyException();

        for (Consumer<CleanupClaim> mutation : List.<Consumer<CleanupClaim>>of(
            value -> when(value.datasetId()).thenReturn(UUID.randomUUID()),
            value -> when(value.manifestHash()).thenReturn(OTHER_HASH),
            value -> when(value.contentHash()).thenReturn(OTHER_HASH),
            value -> when(value.storageHandleHash()).thenReturn(OTHER_HASH),
            value -> when(value.cleanedAt()).thenReturn(cleanupRequestedAt.minusNanos(1)),
            value -> when(value.status()).thenReturn(CleanupStatus.UNKNOWN),
            value -> when(value.residualScanStatus()).thenReturn(CheckStatus.UNKNOWN),
            value -> when(value.residualScanStatus()).thenReturn(CheckStatus.NOT_EVALUATED),
            value -> when(value.status()).thenReturn(CleanupStatus.FAILED),
            value -> when(value.residualScanStatus()).thenReturn(CheckStatus.FAILED),
            value -> when(value.deletedObjectCount()).thenReturn(0L)
        )) {
            CleanupClaim changed = view(base, CleanupClaim.class);
            mutation.accept(changed);
            rejected(() -> safety.requireCleanup(request, changed));
        }
    }

    private TestDataPlan maskedPlan() {
        TestDataPlan masked = view(plan, TestDataPlan.class);
        DocumentEnvelope envelope = view(plan.envelope(), DocumentEnvelope.class);
        when(envelope.strategy()).thenReturn(TestDataStrategy.MASKED);
        when(masked.envelope()).thenReturn(envelope);
        PrivacyPolicyClaim policy = view(plan.policyClaim(), PrivacyPolicyClaim.class);
        when(policy.maskingPolicyHash()).thenReturn(OTHER_HASH);
        when(masked.policyClaim()).thenReturn(policy);
        return masked;
    }

    private MaterializationRequest materializationRequest() {
        MaterializationRequest request = mock(MaterializationRequest.class);
        when(request.datasetId()).thenReturn(provision.datasetId());
        return request;
    }

    private BindingRequest bindingRequest() {
        BindingRequest request = mock(BindingRequest.class);
        when(request.datasetId()).thenReturn(issued.datasetId());
        when(request.manifestHash()).thenReturn(issued.manifestHash());
        when(request.bindingsHash()).thenReturn(issued.binding().bindingsHash());
        when(request.bindings()).thenReturn(issued.bindings());
        when(request.requestedAt()).thenReturn(issued.binding().boundAt().minusSeconds(1));
        return request;
    }

    private IssuanceRequest issuanceRequest() {
        IssuanceRequest request = mock(IssuanceRequest.class);
        when(request.datasetId()).thenReturn(issued.datasetId());
        when(request.bindingReceiptId()).thenReturn(issued.binding().bindingReceiptId());
        when(request.storageHandleHash()).thenReturn(issued.storageHandleHash());
        when(request.audienceHash()).thenReturn(issued.issuance().audienceHash());
        when(request.retentionExpiresAt()).thenReturn(issued.issuance().expiresAt());
        Instant requestedAt = issued.binding().boundAt().isAfter(issued.issuance().issuedAt().minusSeconds(1))
            ? issued.binding().boundAt() : issued.issuance().issuedAt().minusSeconds(1);
        when(request.requestedAt()).thenReturn(requestedAt);
        return request;
    }

    private CleanupRequest cleanupRequest() {
        CleanupClaim claim = lifecycle.cleanup().cleanup();
        CleanupRequest request = mock(CleanupRequest.class);
        when(request.datasetId()).thenReturn(claim.datasetId());
        when(request.manifestHash()).thenReturn(claim.manifestHash());
        when(request.contentHash()).thenReturn(claim.contentHash());
        when(request.storageHandleHash()).thenReturn(claim.storageHandleHash());
        when(request.requestedAt()).thenReturn(claim.cleanedAt().minusSeconds(1));
        return request;
    }

    private Scope otherScope() {
        return new Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "other",
            UUID.randomUUID(), UUID.randomUUID());
    }

    private boolean unknown(CheckStatus... statuses) {
        try {
            Method method = TestDataSafetyPolicy.class.getDeclaredMethod("unknown", CheckStatus[].class);
            method.setAccessible(true);
            return (boolean) method.invoke(safety, (Object) statuses);
        } catch (InvocationTargetException error) {
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private <T> T view(T value, Class<T> type) {
        return mock(type, delegatesTo(value));
    }

    private void rejected(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(TestDataJourneyException.class);
    }
}
