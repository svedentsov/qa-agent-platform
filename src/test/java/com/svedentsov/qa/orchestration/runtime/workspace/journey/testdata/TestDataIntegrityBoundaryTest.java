package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class TestDataIntegrityBoundaryTest {
    private static final String H1 = "1".repeat(64);
    private static final String H2 = "2".repeat(64);
    private static final String H3 = "3".repeat(64);
    private static final Instant REQUESTED_AT = Instant.parse("2026-07-14T10:00:00Z");
    private static final Instant VERIFIED_AT = REQUESTED_AT.plusSeconds(1);
    private static final Instant EXPIRES_AT = REQUESTED_AT.plusSeconds(60);

    private final TestDataHashing hashing = new TestDataHashing(new ObjectMapper().findAndRegisterModules());
    private final TestDataIntegrity integrity = new TestDataIntegrity(hashing);
    private final ReceiptVerificationRequest request = new ReceiptVerificationRequest(
        uuid(1),
        VerificationKind.PRIVACY_POLICY,
        new Scope(uuid(2), uuid(3), uuid(4), "tenant", uuid(5), uuid(6)),
        H1,
        H2,
        H3,
        REQUESTED_AT);

    @Test
    void acceptsAnExactCurrentVerifiedReceipt() {
        ReceiptVerification verification = verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT);

        assertThat(integrity.requireVerification(
            request,
            verification,
            VERIFIED_AT,
            TestDataFailureCode.POLICY_UNKNOWN,
            TestDataFailureCode.POLICY_REJECTED))
            .isSameAs(verification);
    }

    @Test
    void rejectsEveryReceiptIdentityMismatch() {
        assertFailure(verification(
            uuid(99), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);
        assertFailure(verification(
            request.requestId(), VerificationKind.APPROVAL, request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);
        assertFailure(verification(
            request.requestId(), request.kind(), H2, request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), H1,
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            H1, VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);

        ReceiptVerification valid = verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT);
        ReceiptVerification badHash = new ReceiptVerification(
            valid.requestId(), valid.kind(), valid.actionHash(), valid.claimHash(), valid.externalReceiptDigest(),
            valid.verdict(), valid.verifierId(), valid.verificationEvidenceHash(), valid.verifiedAt(),
            valid.expiresAt(), H1);
        assertFailure(badHash, VERIFIED_AT, TestDataFailureCode.RECEIPT_MISMATCH);
    }

    @Test
    void rejectsPrematureAndExpiredReceipts() {
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED,
            REQUESTED_AT.minusSeconds(1), EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.RECEIPT_EXPIRED);
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIED_AT, EXPIRES_AT),
            EXPIRES_AT, TestDataFailureCode.RECEIPT_EXPIRED);
    }

    @Test
    void distinguishesMissingAndRejectedEvidence() {
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.UNKNOWN, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.POLICY_UNKNOWN);
        assertFailure(verification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), VerificationVerdict.REJECTED, VERIFIED_AT, EXPIRES_AT),
            VERIFIED_AT, TestDataFailureCode.POLICY_REJECTED);
    }

    @Test
    void rejectsNullReceiptBeforeUsingItsFields() {
        assertThatThrownBy(() -> integrity.requireVerification(
            request,
            null,
            VERIFIED_AT,
            TestDataFailureCode.POLICY_UNKNOWN,
            TestDataFailureCode.POLICY_REJECTED))
            .isInstanceOf(NullPointerException.class)
            .hasMessage("verification");
    }

    @Test
    void acceptsEveryDecisionStatusWhenEnvelopeStateMatches() {
        LifecycleDecision success = successfulDecision();

        assertThat(integrity.requireDecision(success)).isSameAs(success);
        for (DecisionStatus status : List.of(DecisionStatus.BLOCKED, DecisionStatus.UNKNOWN)) {
            LifecycleState state = status == DecisionStatus.BLOCKED
                ? LifecycleState.BLOCKED
                : LifecycleState.UNKNOWN;
            LifecycleDecision decision = decision(
                success, status, state, success.envelope().cleanupStatus(),
                success.latestDocumentHash(), success.latestDocumentHash(), DocumentKind.DECISION);
            assertThat(integrity.requireDecision(decision)).isSameAs(decision);
        }
    }

    @Test
    void rejectsDecisionStatePreviousHashAndCleanupMismatches() {
        LifecycleDecision success = successfulDecision();

        assertCorrupt(decision(
            success, DecisionStatus.BLOCKED, LifecycleState.UNKNOWN, success.envelope().cleanupStatus(),
            success.latestDocumentHash(), success.latestDocumentHash(), DocumentKind.DECISION));
        assertCorrupt(decision(
            success, DecisionStatus.BLOCKED, LifecycleState.BLOCKED, success.envelope().cleanupStatus(),
            H1, H2, DocumentKind.DECISION));
        assertCorrupt(decision(
            success, DecisionStatus.SUCCEEDED, LifecycleState.SUCCEEDED, CleanupStatus.NOT_APPLICABLE,
            success.latestDocumentHash(), success.latestDocumentHash(), DocumentKind.DECISION));
    }

    @Test
    void rejectsDecisionWithWrongKindOrHash() {
        LifecycleDecision success = successfulDecision();
        assertCorrupt(decision(
            success, DecisionStatus.SUCCEEDED, LifecycleState.SUCCEEDED, CleanupStatus.DELETED,
            success.latestDocumentHash(), success.latestDocumentHash(), DocumentKind.CLEANUP));

        DocumentEnvelope badEnvelope = envelope(
            success.envelope(), DocumentKind.DECISION, LifecycleState.SUCCEEDED, CleanupStatus.DELETED,
            success.latestDocumentHash(), H1);
        LifecycleDecision badHash = new LifecycleDecision(
            badEnvelope,
            success.status(),
            success.reasons(),
            success.latestDocumentId(),
            success.latestDocumentHash(),
            success.evaluatedAt(),
            success.requestedBy());
        assertCorrupt(badHash);
    }

    @Test
    void planIntegrityRejectsEveryEnvelopePolicyAndApprovalStateMismatch() {
        TestDataPlan plan = new TestDataJourneyFixture().fullSyntheticLifecycle().plan();
        TestDataIntegrity target = permissiveIntegrity(plan, plan.envelope().evidenceReceiptHash());
        assertThat(target.requirePlan(plan)).isSameAs(plan);

        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(UUID.randomUUID()).when(envelope).documentId()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(Optional.of(UUID.randomUUID())).when(envelope).parentDocumentId()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(H1).when(envelope).previousHash()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(CleanupStatus.DELETED).when(envelope).cleanupStatus()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(CheckStatus.PASSED).when(envelope).privacyStatus()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(CheckStatus.PASSED).when(envelope).constraintsStatus()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(CheckStatus.PASSED).when(envelope).qualityStatus()));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(LifecycleState.AVAILABLE).when(envelope).state()));
        assertPlanCorrupt(target, planEnvelope(plan, envelope -> {
            doReturn(LifecycleState.APPROVAL_REQUIRED).when(envelope).state();
            doReturn(false).when(envelope).approvalRequired();
        }));
        assertPlanCorrupt(target, planEnvelope(plan,
            envelope -> doReturn(H1).when(envelope).evidenceReceiptHash()));
        assertPlanCorrupt(target, planMutation(plan, changed -> {
            ReceiptVerification verification = spy(changed.policyVerification());
            doReturn(H1).when(verification).claimHash();
            doReturn(verification).when(changed).policyVerification();
        }));
        assertPlanCorrupt(target, planMutation(plan, changed -> {
            ReceiptVerification verification = spy(changed.policyVerification());
            doReturn(VerificationVerdict.REJECTED).when(verification).verdict();
            doReturn(verification).when(changed).policyVerification();
        }));
    }

    @Test
    void provisionIntegrityRejectsEveryParentDatasetAndEvidenceChainMismatch() {
        TestDataJourneyFixture.Lifecycle lifecycle = new TestDataJourneyFixture().fullSyntheticLifecycle();
        TestDataPlan plan = lifecycle.plan();
        ProvisionedDataset provision = lifecycle.provision();
        TestDataIntegrity target = permissiveIntegrity(plan, provision.envelope().evidenceReceiptHash());
        assertThat(target.requireProvision(provision, plan)).isSameAs(provision);

        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(UUID.randomUUID()).when(envelope).planId()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(otherScope()).when(envelope).scope()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(Optional.of(UUID.randomUUID())).when(envelope).parentDocumentId()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(H1).when(envelope).previousHash()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(LifecycleState.ISSUED).when(envelope).state()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).privacyStatus()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).constraintsStatus()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).qualityStatus()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(CleanupStatus.DELETED).when(envelope).cleanupStatus()));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(true).when(envelope).approvalRequired()));

        TestDataPlan approvalPlan = planEnvelope(plan, envelope -> {
            doReturn(LifecycleState.APPROVAL_REQUIRED).when(envelope).state();
            doReturn(true).when(envelope).approvalRequired();
        });
        ProvisionedDataset missingApproval = provisionEnvelope(provision,
            envelope -> doReturn(true).when(envelope).approvalRequired());
        assertProvisionCorrupt(target, approvalPlan, missingApproval);

        assertProvisionCorrupt(target, plan, provisionMutation(provision,
            changed -> doReturn(H1).when(changed).planHash()));
        assertProvisionCorrupt(target, plan, provisionMutation(provision,
            changed -> doReturn(H1).when(changed).schemaHash()));
        assertProvisionCorrupt(target, plan, provisionMutation(provision,
            changed -> doReturn(H1).when(changed).constraintsHash()));
        assertProvisionCorrupt(target, plan, provisionMutation(provision,
            changed -> doReturn(H1).when(changed).policyHash()));
        assertProvisionCorrupt(target, plan, provisionMutation(provision, changed -> {
            MaterializationClaim materialization = spy(changed.materialization());
            doReturn(UUID.randomUUID()).when(materialization).datasetId();
            doReturn(materialization).when(changed).materialization();
        }));
        assertProvisionCorrupt(target, plan, provisionMutation(provision, changed -> {
            ValidationClaim validation = spy(changed.validation());
            doReturn(UUID.randomUUID()).when(validation).datasetId();
            doReturn(validation).when(changed).validation();
        }));
        assertProvisionCorrupt(target, plan, provisionMutation(provision, changed -> {
            StorageClaim storage = spy(changed.storage());
            doReturn(UUID.randomUUID()).when(storage).datasetId();
            doReturn(storage).when(changed).storage();
        }));
        assertProvisionCorrupt(target, plan, provisionEnvelope(provision,
            envelope -> doReturn(envelope.retentionExpiresAt().plusSeconds(1))
                .when(envelope).retentionExpiresAt()));
        assertProvisionCorrupt(
            permissiveIntegrity(plan, H1), plan, provision);
        for (VerificationSlot slot : VerificationSlot.values()) {
            assertProvisionCorrupt(target, plan, provisionMutation(provision,
                changed -> rejectVerification(changed, slot)));
        }
    }

    @Test
    void issuanceIntegrityRejectsEveryProvisionBindingAndEvidenceMismatch() {
        TestDataJourneyFixture.Lifecycle lifecycle = new TestDataJourneyFixture().fullSyntheticLifecycle();
        TestDataPlan plan = lifecycle.plan();
        ProvisionedDataset provision = lifecycle.provision();
        IssuedDataset issued = lifecycle.issued();
        TestDataIntegrity target = permissiveIntegrity(plan, issued.envelope().evidenceReceiptHash());
        assertThat(target.requireIssuance(issued, provision)).isSameAs(issued);

        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(UUID.randomUUID()).when(envelope).planId()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(otherScope()).when(envelope).scope()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(Optional.of(UUID.randomUUID())).when(envelope).parentDocumentId()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(H1).when(envelope).previousHash()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(LifecycleState.AVAILABLE).when(envelope).state()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).privacyStatus()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).constraintsStatus()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).qualityStatus()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(CleanupStatus.DELETED).when(envelope).cleanupStatus()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(UUID.randomUUID()).when(changed).provisionDocumentId()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(H1).when(changed).provisionHash()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(UUID.randomUUID()).when(changed).datasetId()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(H1).when(changed).manifestHash()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(H1).when(changed).contentHash()));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued,
            changed -> doReturn(H1).when(changed).storageHandleHash()));
        assertIssuanceCorrupt(target, provision, issuanceEnvelope(issued,
            envelope -> doReturn(envelope.retentionExpiresAt().plusSeconds(1))
                .when(envelope).retentionExpiresAt()));
        assertIssuanceCorrupt(permissiveIntegrity(plan, H1), provision, issued);
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued, changed -> {
            ReceiptVerification rejected = spy(changed.bindingVerification());
            doReturn(VerificationVerdict.REJECTED).when(rejected).verdict();
            doReturn(rejected).when(changed).bindingVerification();
        }));
        assertIssuanceCorrupt(target, provision, issuanceMutation(issued, changed -> {
            ReceiptVerification rejected = spy(changed.issuanceVerification());
            doReturn(VerificationVerdict.REJECTED).when(rejected).verdict();
            doReturn(rejected).when(changed).issuanceVerification();
        }));
    }

    @Test
    void cleanupIntegrityRejectsEveryIssuanceApprovalAndDeletionMismatch() {
        TestDataJourneyFixture.Lifecycle lifecycle = new TestDataJourneyFixture().fullSyntheticLifecycle();
        TestDataPlan plan = lifecycle.plan();
        IssuedDataset issued = lifecycle.issued();
        CleanupRecord cleanup = lifecycle.cleanup();
        TestDataIntegrity target = permissiveIntegrity(plan, cleanup.envelope().evidenceReceiptHash());
        assertThat(target.requireCleanup(cleanup, issued)).isSameAs(cleanup);

        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(UUID.randomUUID()).when(envelope).planId()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(otherScope()).when(envelope).scope()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(Optional.of(UUID.randomUUID())).when(envelope).parentDocumentId()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(H1).when(envelope).previousHash()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(LifecycleState.ISSUED).when(envelope).state()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(CleanupStatus.NOT_APPLICABLE).when(envelope).cleanupStatus()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).privacyStatus()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).constraintsStatus()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(CheckStatus.NOT_EVALUATED).when(envelope).qualityStatus()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(false).when(envelope).approvalRequired()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(Optional.empty()).when(envelope).approvalReceiptHash()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(Optional.of(H1)).when(envelope).approvalReceiptHash()));
        assertCleanupCorrupt(target, issued, cleanupEnvelope(cleanup,
            envelope -> doReturn(H1).when(envelope).evidenceReceiptHash()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(UUID.randomUUID()).when(changed).issuanceDocumentId()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(H1).when(changed).issuanceHash()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(UUID.randomUUID()).when(changed).datasetId()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(H1).when(changed).manifestHash()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(H1).when(changed).contentHash()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup,
            changed -> doReturn(H1).when(changed).storageHandleHash()));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup, changed -> {
            CleanupClaim claim = spy(changed.cleanup());
            doReturn(CleanupStatus.FAILED).when(claim).status();
            doReturn(claim).when(changed).cleanup();
        }));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup, changed -> {
            CleanupClaim claim = spy(changed.cleanup());
            doReturn(CheckStatus.FAILED).when(claim).residualScanStatus();
            doReturn(claim).when(changed).cleanup();
        }));
        assertCleanupCorrupt(target, issued, cleanupMutation(cleanup, changed -> {
            ReceiptVerification rejected = spy(changed.cleanupVerification());
            doReturn(VerificationVerdict.REJECTED).when(rejected).verdict();
            doReturn(rejected).when(changed).cleanupVerification();
        }));
    }

    private ReceiptVerification verification(
        UUID requestId,
        VerificationKind kind,
        String actionHash,
        String claimHash,
        String externalReceiptDigest,
        VerificationVerdict verdict,
        Instant verifiedAt,
        Instant expiresAt
    ) {
        ReceiptVerification draft = new ReceiptVerification(
            requestId,
            kind,
            actionHash,
            claimHash,
            externalReceiptDigest,
            verdict,
            "verifier",
            H1,
            verifiedAt,
            expiresAt,
            ZERO_SHA256);
        return new ReceiptVerification(
            draft.requestId(), draft.kind(), draft.actionHash(), draft.claimHash(), draft.externalReceiptDigest(),
            draft.verdict(), draft.verifierId(), draft.verificationEvidenceHash(), draft.verifiedAt(),
            draft.expiresAt(), hashing.verificationHash(draft));
    }

    private void assertFailure(
        ReceiptVerification verification,
        Instant asOf,
        TestDataFailureCode expected
    ) {
        assertThatThrownBy(() -> integrity.requireVerification(
            request,
            verification,
            asOf,
            TestDataFailureCode.POLICY_UNKNOWN,
            TestDataFailureCode.POLICY_REJECTED))
            .isInstanceOf(TestDataJourneyException.class)
            .satisfies(error -> assertThat(((TestDataJourneyException) error).code()).isEqualTo(expected));
    }

    private LifecycleDecision successfulDecision() {
        TestDataJourneyFixture.Lifecycle lifecycle = new TestDataJourneyFixture().fullSyntheticLifecycle();
        return lifecycle.service().assess(new AssessCommand(
            uuid(200),
            lifecycle.plan(),
            Optional.of(lifecycle.provision()),
            Optional.of(lifecycle.issued()),
            Optional.of(lifecycle.cleanup()),
            TestDataJourneyFixture.REQUESTER,
            "boundary-success",
            TestDataJourneyFixture.BASE.plusSeconds(40))).block();
    }

    private LifecycleDecision decision(
        LifecycleDecision base,
        DecisionStatus status,
        LifecycleState state,
        CleanupStatus cleanupStatus,
        String previousHash,
        String latestHash,
        DocumentKind kind
    ) {
        List<DecisionReason> reasons = status == DecisionStatus.SUCCEEDED
            ? List.of()
            : List.of(DecisionReason.CLEANUP_CONFIRMATION_MISSING);
        DocumentEnvelope draftEnvelope = envelope(
            base.envelope(), kind, state, cleanupStatus, previousHash, ZERO_SHA256);
        LifecycleDecision draft = new LifecycleDecision(
            draftEnvelope,
            status,
            reasons,
            base.latestDocumentId(),
            latestHash,
            base.evaluatedAt(),
            base.requestedBy());
        DocumentEnvelope finalEnvelope = envelope(
            draftEnvelope, kind, state, cleanupStatus, previousHash, hashing.lifecycleHash(draft));
        return new LifecycleDecision(
            finalEnvelope,
            status,
            reasons,
            base.latestDocumentId(),
            latestHash,
            base.evaluatedAt(),
            base.requestedBy());
    }

    private static DocumentEnvelope envelope(
        DocumentEnvelope base,
        DocumentKind kind,
        LifecycleState state,
        CleanupStatus cleanupStatus,
        String previousHash,
        String lifecycleHash
    ) {
        return new DocumentEnvelope(
            base.documentId(),
            base.planId(),
            base.parentDocumentId(),
            base.scope(),
            kind,
            state,
            base.strategy(),
            base.sourceClass(),
            base.sensitivity(),
            base.approvalRequired(),
            lifecycleHash,
            previousHash,
            base.evidenceReceiptHash(),
            base.approvalReceiptHash(),
            base.retentionExpiresAt(),
            base.privacyStatus(),
            base.constraintsStatus(),
            base.qualityStatus(),
            cleanupStatus,
            base.idempotencyKey(),
            base.createdAt());
    }

    private void assertCorrupt(LifecycleDecision decision) {
        assertDocumentCorrupt(() -> integrity.requireDecision(decision));
    }

    private TestDataIntegrity permissiveIntegrity(TestDataPlan plan, String evidenceHash) {
        TestDataHashing permissive = mock(TestDataHashing.class);
        when(permissive.lifecycleHash(any(LifecycleDocument.class)))
            .thenAnswer(invocation -> ((LifecycleDocument) invocation.getArgument(0))
                .envelope().lifecycleHash());
        when(permissive.claimHash(any())).thenReturn(plan.policyVerification().claimHash());
        when(permissive.evidenceChainHash(any(String[].class))).thenReturn(evidenceHash);
        return new TestDataIntegrity(permissive);
    }

    private TestDataPlan planEnvelope(TestDataPlan base, Consumer<DocumentEnvelope> mutation) {
        return planMutation(base, changed -> {
            DocumentEnvelope envelope = spy(changed.envelope());
            mutation.accept(envelope);
            doReturn(envelope).when(changed).envelope();
        });
    }

    private TestDataPlan planMutation(TestDataPlan base, Consumer<TestDataPlan> mutation) {
        TestDataPlan changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private ProvisionedDataset provisionEnvelope(
        ProvisionedDataset base,
        Consumer<DocumentEnvelope> mutation
    ) {
        return provisionMutation(base, changed -> {
            DocumentEnvelope envelope = spy(changed.envelope());
            mutation.accept(envelope);
            doReturn(envelope).when(changed).envelope();
        });
    }

    private ProvisionedDataset provisionMutation(
        ProvisionedDataset base,
        Consumer<ProvisionedDataset> mutation
    ) {
        ProvisionedDataset changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private IssuedDataset issuanceEnvelope(IssuedDataset base, Consumer<DocumentEnvelope> mutation) {
        return issuanceMutation(base, changed -> {
            DocumentEnvelope envelope = spy(changed.envelope());
            mutation.accept(envelope);
            doReturn(envelope).when(changed).envelope();
        });
    }

    private IssuedDataset issuanceMutation(IssuedDataset base, Consumer<IssuedDataset> mutation) {
        IssuedDataset changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private CleanupRecord cleanupEnvelope(CleanupRecord base, Consumer<DocumentEnvelope> mutation) {
        return cleanupMutation(base, changed -> {
            DocumentEnvelope envelope = spy(changed.envelope());
            mutation.accept(envelope);
            doReturn(envelope).when(changed).envelope();
        });
    }

    private CleanupRecord cleanupMutation(CleanupRecord base, Consumer<CleanupRecord> mutation) {
        CleanupRecord changed = spy(base);
        mutation.accept(changed);
        return changed;
    }

    private void rejectVerification(ProvisionedDataset changed, VerificationSlot slot) {
        ReceiptVerification rejected = switch (slot) {
            case MATERIALIZATION -> spy(changed.materializationVerification());
            case VALIDATION -> spy(changed.validationVerification());
            case STORAGE -> spy(changed.storageVerification());
        };
        doReturn(VerificationVerdict.REJECTED).when(rejected).verdict();
        switch (slot) {
            case MATERIALIZATION -> doReturn(rejected).when(changed).materializationVerification();
            case VALIDATION -> doReturn(rejected).when(changed).validationVerification();
            case STORAGE -> doReturn(rejected).when(changed).storageVerification();
        }
    }

    private void assertPlanCorrupt(TestDataIntegrity target, TestDataPlan plan) {
        assertDocumentCorrupt(() -> target.requirePlan(plan));
    }

    private void assertProvisionCorrupt(
        TestDataIntegrity target,
        TestDataPlan plan,
        ProvisionedDataset provision
    ) {
        assertDocumentCorrupt(() -> target.requireProvision(provision, plan));
    }

    private void assertIssuanceCorrupt(
        TestDataIntegrity target,
        ProvisionedDataset provision,
        IssuedDataset issued
    ) {
        assertDocumentCorrupt(() -> target.requireIssuance(issued, provision));
    }

    private void assertCleanupCorrupt(
        TestDataIntegrity target,
        IssuedDataset issued,
        CleanupRecord cleanup
    ) {
        assertDocumentCorrupt(() -> target.requireCleanup(cleanup, issued));
    }

    private void assertDocumentCorrupt(Runnable action) {
        assertThatThrownBy(action::run)
            .isInstanceOf(TestDataJourneyException.class)
            .satisfies(error -> assertThat(((TestDataJourneyException) error).code())
                .isEqualTo(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED));
    }

    private Scope otherScope() {
        return new Scope(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "other-tenant",
            UUID.randomUUID(), UUID.randomUUID());
    }

    private enum VerificationSlot {
        MATERIALIZATION,
        VALIDATION,
        STORAGE
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }
}
