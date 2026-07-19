package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TestDataJourneyServiceTest {

    @Test
    void successRequiresBindingIssuanceRetentionAndVerifiedActualCleanup() {
        TestDataJourneyFixture fixture = new TestDataJourneyFixture();
        TestDataJourneyService service = fixture.service();
        TestDataPlan plan = service.prepare(fixture.planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE, DataSensitivity.INTERNAL, "plan-success")).block();
        ProvisionedDataset provision = service.provision(fixture.provisionCommand(
            plan, UUID.randomUUID(), Optional.empty(), "provision-success")).block();
        IssuedDataset issued = service.issue(fixture.issueCommand(plan, provision, "issue-success")).block();

        LifecycleDecision incomplete = service.assess(new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued), Optional.empty(),
            TestDataJourneyFixture.REQUESTER, "decision-incomplete", TestDataJourneyFixture.BASE.plusSeconds(25))).block();

        assertThat(incomplete.status()).isEqualTo(DecisionStatus.UNKNOWN);
        assertThat(incomplete.reasons()).containsExactly(DecisionReason.CLEANUP_CONFIRMATION_MISSING);

        CleanupRecord cleanup = service.cleanup(fixture.cleanupCommand(
            plan, provision, issued, "cleanup-success")).block();
        LifecycleDecision completed = service.assess(new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued), Optional.of(cleanup),
            TestDataJourneyFixture.REQUESTER, "decision-success", TestDataJourneyFixture.BASE.plusSeconds(40))).block();

        assertThat(completed.status()).isEqualTo(DecisionStatus.SUCCEEDED);
        assertThat(completed.reasons()).isEmpty();
        assertThat(completed.envelope().cleanupStatus()).isEqualTo(CleanupStatus.DELETED);
        assertThat(completed.envelope().approvalReceiptHash()).isPresent();
    }

    @Test
    void maskingRealDataNeedsExactVerifiedApproval() {
        TestDataJourneyFixture fixture = new TestDataJourneyFixture();
        TestDataJourneyService service = fixture.service();
        TestDataPlan plan = service.prepare(fixture.planCommand(
            TestDataStrategy.MASKED, DataSourceClass.PRODUCTION_REAL,
            DataSensitivity.PERSONAL, "plan-masked")).block();
        UUID datasetId = UUID.randomUUID();

        Throwable missing = catchThrowable(() -> service.provision(fixture.provisionCommand(
            plan, datasetId, Optional.empty(), "provision-missing-approval")).block());

        assertFailure(missing, TestDataFailureCode.APPROVAL_REQUIRED);

        ApprovalClaim approval = fixture.provisionApproval(
            plan, datasetId, TestDataJourneyFixture.BASE.plusSeconds(10));
        fixture.verdicts.put(VerificationKind.APPROVAL, VerificationVerdict.UNKNOWN);
        Throwable unknown = catchThrowable(() -> service.provision(fixture.provisionCommand(
            plan, datasetId, Optional.of(approval), "provision-unknown-approval")).block());

        assertFailure(unknown, TestDataFailureCode.APPROVAL_UNKNOWN);

        fixture.verdicts.put(VerificationKind.APPROVAL, VerificationVerdict.VERIFIED);
        ProvisionedDataset provision = service.provision(fixture.provisionCommand(
            plan, datasetId, Optional.of(approval), "provision-approved")).block();

        assertThat(provision.approval()).isPresent();
        assertThat(provision.validation().maskingStatus()).isEqualTo(CheckStatus.PASSED);
        assertThat(provision.validation().maskedFieldCount()).isPositive();
    }

    @Test
    void personalSubsetIsRejectedEvenBeforeExternalDataRead() {
        TestDataJourneyFixture fixture = new TestDataJourneyFixture();

        Throwable error = catchThrowable(() -> fixture.service().prepare(fixture.planCommand(
            TestDataStrategy.SUBSET, DataSourceClass.PRODUCTION_REAL,
            DataSensitivity.PERSONAL, "plan-private-subset")).block());

        assertFailure(error, TestDataFailureCode.PRIVACY_FORBIDDEN);
    }

    @Test
    void unknownValidationAndUnknownCleanupNeverBecomeSuccess() {
        TestDataJourneyFixture validationFixture = new TestDataJourneyFixture();
        TestDataJourneyService validationService = validationFixture.service();
        TestDataPlan plan = validationService.prepare(validationFixture.planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "plan-validation-unknown")).block();
        validationFixture.privacyStatus = CheckStatus.UNKNOWN;

        Throwable validation = catchThrowable(() -> validationService.provision(
            validationFixture.provisionCommand(
                plan, UUID.randomUUID(), Optional.empty(), "provision-validation-unknown")).block());

        assertFailure(validation, TestDataFailureCode.VALIDATION_UNKNOWN);

        TestDataJourneyFixture cleanupFixture = new TestDataJourneyFixture();
        TestDataJourneyService cleanupService = cleanupFixture.service();
        TestDataPlan cleanupPlan = cleanupService.prepare(cleanupFixture.planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "plan-cleanup-unknown")).block();
        ProvisionedDataset provision = cleanupService.provision(cleanupFixture.provisionCommand(
            cleanupPlan, UUID.randomUUID(), Optional.empty(), "provision-cleanup-unknown")).block();
        IssuedDataset issued = cleanupService.issue(cleanupFixture.issueCommand(
            cleanupPlan, provision, "issue-cleanup-unknown")).block();
        cleanupFixture.cleanupStatus = CleanupStatus.UNKNOWN;

        Throwable cleanup = catchThrowable(() -> cleanupService.cleanup(cleanupFixture.cleanupCommand(
            cleanupPlan, provision, issued, "cleanup-unknown")).block());

        assertFailure(cleanup, TestDataFailureCode.CLEANUP_UNKNOWN);
    }

    @Test
    void changedDocumentWithOldHashIsRejectedBeforeAnySideEffect() {
        TestDataJourneyFixture fixture = new TestDataJourneyFixture();
        TestDataJourneyService service = fixture.service();
        TestDataPlan plan = service.prepare(fixture.planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "plan-tamper")).block();
        TestDataPlan changed = new TestDataPlan(
            plan.envelope(), plan.journeyId(), "Подменённая цель", plan.sourceSnapshotHash(),
            plan.schemaHash(), plan.constraintsHash(), plan.requestedRows(), plan.deterministicSeed(),
            plan.storageClass(), plan.mutationMode(), plan.retentionSeconds(), plan.policyClaim(),
            plan.policyVerification(), plan.requestedBy());

        Throwable error = catchThrowable(() -> service.provision(fixture.provisionCommand(
            changed, UUID.randomUUID(), Optional.empty(), "provision-tamper")).block());

        assertFailure(error, TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED);
    }

    @Test
    void cleanupAfterRetentionDeadlineIsRecordedButCannotProduceSuccess() {
        TestDataJourneyFixture fixture = new TestDataJourneyFixture();
        TestDataJourneyService service = fixture.service();
        PreparePlanCommand original = fixture.planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "plan-retention-breach");
        PreparePlanCommand shortRetention = new PreparePlanCommand(
            original.planId(), original.journeyId(), original.policyVerificationRequestId(), original.scope(),
            original.purpose(), original.strategy(), original.sourceClass(), original.sensitivity(),
            original.sourceSnapshotHash(), original.schemaHash(), original.constraintsHash(), original.requestedRows(),
            original.deterministicSeed(), original.storageClass(), original.mutationMode(), 25,
            original.policyClaim(), original.requestedBy(), original.idempotencyKey(), original.requestedAt());
        TestDataPlan plan = service.prepare(shortRetention).block();
        ProvisionedDataset provision = service.provision(fixture.provisionCommand(
            plan, UUID.randomUUID(), Optional.empty(), "provision-retention-breach")).block();
        IssuedDataset issued = service.issue(fixture.issueCommand(
            plan, provision, "issue-retention-breach")).block();
        CleanupRecord cleanup = service.cleanup(fixture.cleanupCommand(
            plan, provision, issued, "cleanup-retention-breach")).block();

        LifecycleDecision decision = service.assess(new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued), Optional.of(cleanup),
            TestDataJourneyFixture.REQUESTER, "decision-retention-breach",
            TestDataJourneyFixture.BASE.plusSeconds(40))).block();

        assertThat(decision.status()).isEqualTo(DecisionStatus.BLOCKED);
        assertThat(decision.reasons()).containsExactly(DecisionReason.RETENTION_BREACH);
    }

    private static void assertFailure(Throwable error, TestDataFailureCode expected) {
        assertThat(error).isInstanceOf(TestDataJourneyException.class);
        assertThat(((TestDataJourneyException) error).code()).isEqualTo(expected);
    }
}
