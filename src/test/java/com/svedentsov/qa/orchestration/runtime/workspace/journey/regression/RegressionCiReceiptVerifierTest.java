package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegressionCiReceiptVerifierTest {

    @Test
    void createsAReceiptOnlyFromAnExactlyBoundAuthoritativeCiRun() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);

        VerifiedCiReceipt receipt = context.verifier().verify(
            context.command(), context.approval(), context.request(), context.handle(), context.authoritative()
        );

        assertThat(receipt.binding()).isEqualTo(context.request().binding());
        assertThat(receipt.executedTestIds()).containsExactlyInAnyOrderElementsOf(context.request().orderedTestIds());
        assertThat(receipt.outcome()).isEqualTo(CiOutcome.SUCCEEDED);
        assertThat(receipt.receiptHash()).isEqualTo(RegressionHashing.ciReceiptHash(receipt));
        assertThat(receipt.verifiedAt()).isEqualTo(context.authoritative().fetchedAt());
        assertThat(receipt.binding().assessmentHash())
            .isEqualTo(context.command().assessment().assessmentHash());
        assertThat(receipt.binding().approvalHash()).isEqualTo(context.approval().approvalHash());
        assertThat(context.approval().approvalHash())
            .isEqualTo(RegressionHashing.ciApprovalHash(context.approval().claim()))
            .isNotEqualTo(context.approval().claim().target().targetHash());
        assertThat(receipt.evidence()).anyMatch(item -> item.kind() == EvidenceKind.APPROVAL
            && item.contentHash().equals(context.approval().claim().target().targetHash()));
    }

    @Test
    void rejectsAWorkerRequestThatWasNotBuiltFromTheCommand() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);
        CiRunRequest altered = new CiRunRequest(
            UUID.fromString("70000000-0000-0000-0000-000000000099"),
            context.request().idempotencyKey(),
            context.request().binding(),
            context.request().orderedTestIds(),
            context.request().requestedAt()
        );

        assertThatThrownBy(() -> context.verifier().verify(
            context.command(), context.approval(), altered, context.handle(), context.authoritative()
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CI_REQUEST_BINDING_MISMATCH");
    }

    @Test
    void rejectsAnAuthoritativeRunThatExecutedAnotherTestSet() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);
        AuthoritativeCiRun altered = new AuthoritativeCiRun(
            context.authoritative().handle(),
            context.authoritative().binding(),
            List.of("test:other"),
            context.authoritative().outcome(),
            context.authoritative().exitCode(),
            context.authoritative().startedAt(),
            context.authoritative().finishedAt(),
            context.authoritative().resultDigest(),
            context.authoritative().evidence(),
            context.authoritative().fetchedAt()
        );

        assertThatThrownBy(() -> context.verifier().verify(
            context.command(), context.approval(), context.request(), context.handle(), altered
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CI_EXECUTED_TEST_SET_MISMATCH");
    }

    @Test
    void rejectsAResultWithoutFreshVerifiedCiEvidence() {
        VerificationContext context = context(EvidenceIntegrity.UNVERIFIED);

        assertThatThrownBy(() -> context.verifier().verify(
            context.command(), context.approval(), context.request(), context.handle(), context.authoritative()
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CI_RESULT_EVIDENCE_MISSING");
    }

    @Test
    void rejectsAHandleAcceptedBeforeTheApprovalWasVerified() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);
        VerifiedCiApproval lateApproval = new VerifiedCiApproval(
            context.approval().claim(), context.approval().verifierId(),
            context.request().requestedAt().plusSeconds(1), context.approval().approvalHash());
        CiRunHandle earlyHandle = new CiRunHandle(
            context.handle().provider(), context.handle().project(), context.handle().pipeline(),
            context.handle().externalRunId(), context.handle().attempt(),
            context.handle().requestBindingHash(), context.request().requestedAt().plusMillis(500));
        AuthoritativeCiRun altered = new AuthoritativeCiRun(
            earlyHandle, context.authoritative().binding(), context.authoritative().executedTestIds(),
            context.authoritative().outcome(), context.authoritative().exitCode(),
            context.authoritative().startedAt(), context.authoritative().finishedAt(),
            context.authoritative().resultDigest(), context.authoritative().evidence(),
            context.authoritative().fetchedAt());

        assertThatThrownBy(() -> context.verifier().verify(
            context.command(), lateApproval, context.request(), earlyHandle, altered
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CI_RUN_TIME_BINDING_MISMATCH");
    }

    @Test
    void receiptIntegrityRequiresTheExactApprovalEvidence() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);
        VerifiedCiReceipt original = context.verifier().verify(
            context.command(), context.approval(), context.request(), context.handle(), context.authoritative());
        List<EvidenceRef> ciOnly = original.evidence().stream()
            .filter(item -> item.kind() != EvidenceKind.APPROVAL)
            .toList();
        VerifiedCiReceipt unhashed = new VerifiedCiReceipt(
            original.receiptId(), original.journeyId(), original.handle(), original.binding(),
            original.executedTestIds(), original.outcome(), original.exitCode(), original.resultDigest(),
            ciOnly, original.verifierId(), original.startedAt(), original.finishedAt(),
            original.verifiedAt(), "0".repeat(64));
        VerifiedCiReceipt altered = new VerifiedCiReceipt(
            unhashed.receiptId(), unhashed.journeyId(), unhashed.handle(), unhashed.binding(),
            unhashed.executedTestIds(), unhashed.outcome(), unhashed.exitCode(), unhashed.resultDigest(),
            unhashed.evidence(), unhashed.verifierId(), unhashed.startedAt(), unhashed.finishedAt(),
            unhashed.verifiedAt(), RegressionHashing.ciReceiptHash(unhashed));

        assertThatThrownBy(() -> RegressionIntegrity.requireCiReceipt(altered))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("REGRESSION_CI_RECEIPT_APPROVAL_EVIDENCE_INVALID");
    }

    @Test
    void requestRejectsAnApprovalWithATamperedTargetHash() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);
        ServerCiApprovalClaim original = context.command().approvalClaim();
        CiApprovalTarget target = original.target();
        String tamperedTargetHash = RegressionTestFixtures.sha("tampered-ci-approval-target");
        CiApprovalTarget tamperedTarget = new CiApprovalTarget(
            target.scopeHash(), target.workspaceId(), target.journeyId(), target.ciStepId(),
            target.ciRequestId(), target.ciIdempotencyKey(), target.assessmentHash(),
            target.regressionPlanHash(), target.selectedTestSetHash(), target.ciConfigurationHash(),
            tamperedTargetHash);
        EvidenceRef evidence = new EvidenceRef(
            original.evidence().evidenceId(), EvidenceKind.APPROVAL, tamperedTargetHash,
            EvidenceIntegrity.VERIFIED, original.evidence().source(), original.evidence().subjectId(),
            original.evidence().observedAt());
        ServerCiApprovalClaim tamperedClaim = new ServerCiApprovalClaim(
            original.approvalId(), tamperedTarget, original.authorityId(), original.approvedBy(),
            original.approvalTokenHash(), evidence, original.approvedAt(), original.expiresAt());
        CiExecutionCommand tamperedCommand = new CiExecutionCommand(
            context.command().journeyId(), context.command().requestId(), context.command().receiptId(),
            context.command().ciStepId(), context.command().idempotencyKey(), context.command().scopeHash(),
            context.command().ciConfigurationHash(), context.command().assessment(), tamperedClaim,
            context.command().requestedAt());
        VerifiedCiApproval tamperedApproval = RegressionTestFixtures.verifiedCiApproval(tamperedClaim);

        assertThatThrownBy(() -> context.verifier().request(tamperedCommand, tamperedApproval))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("REGRESSION_CI_APPROVAL_INTEGRITY_INVALID");
    }

    @Test
    void commandCannotBeRequestedBeforeTheServerApproval() {
        VerificationContext context = context(EvidenceIntegrity.VERIFIED);

        assertThatThrownBy(() -> new CiExecutionCommand(
            context.command().journeyId(), context.command().requestId(), context.command().receiptId(),
            context.command().ciStepId(), context.command().idempotencyKey(), context.command().scopeHash(),
            context.command().ciConfigurationHash(), context.command().assessment(),
            context.command().approvalClaim(), context.command().approvalClaim().approvedAt().minusMillis(1)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("CI_APPROVAL_TIME_WINDOW_INVALID");
    }

    private VerificationContext context(EvidenceIntegrity integrity) {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        RegressionCiReceiptVerifier verifier = new RegressionCiReceiptVerifier(properties);
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = RegressionTestFixtures.affected(
            diff,
            impact,
            List.of(
                RegressionTestFixtures.test(
                    "test:a", RiskLevel.CRITICAL, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
                ),
                RegressionTestFixtures.test(
                    "test:b", RiskLevel.HIGH, Set.of(SelectionReason.DEPENDENCY_MAPPING), true
                )
            ),
            List.of()
        );
        RegressionPlan plan = new RegressionSuitePrioritizer(properties).prioritize(diff, impact, affected);
        RegressionAssessment assessment = RegressionTestFixtures.assessment(plan, diff, impact, affected);
        Instant requestedAt = RegressionTestFixtures.NOW.plusSeconds(10);
        String scopeHash = RegressionTestFixtures.sha("workspace-scope");
        String ciConfigurationHash = RegressionTestFixtures.sha("ci-config");
        UUID ciStepId = UUID.fromString("60000000-0000-0000-0000-000000000006");
        UUID ciRequestId = UUID.fromString("70000000-0000-0000-0000-000000000007");
        String ciIdempotencyKey = "ci:j2:1";
        ServerCiApprovalClaim approvalClaim = RegressionTestFixtures.ciApprovalClaim(
            assessment, scopeHash, ciConfigurationHash, ciStepId, ciRequestId, ciIdempotencyKey);
        VerifiedCiApproval approval = RegressionTestFixtures.verifiedCiApproval(approvalClaim);
        CiExecutionCommand command = new CiExecutionCommand(
            RegressionTestFixtures.JOURNEY_ID,
            ciRequestId,
            UUID.fromString("80000000-0000-0000-0000-000000000008"),
            ciStepId,
            ciIdempotencyKey,
            scopeHash,
            ciConfigurationHash,
            assessment,
            approvalClaim,
            requestedAt
        );
        CiRunRequest request = verifier.request(command, approval);
        CiRunHandle handle = new CiRunHandle(
            "github-actions",
            "svedentsov/qa-agent-platform",
            "regression.yml",
            "9001",
            1,
            request.binding().bindingHash(),
            requestedAt.plusSeconds(1)
        );
        Instant startedAt = requestedAt.plusSeconds(2);
        Instant finishedAt = requestedAt.plusSeconds(20);
        Instant fetchedAt = requestedAt.plusSeconds(21);
        String resultDigest = RegressionTestFixtures.sha("ci-result-9001");
        EvidenceRef evidence = new EvidenceRef(
            UUID.fromString("90000000-0000-0000-0000-000000000009"),
            EvidenceKind.CI_RUN,
            resultDigest,
            integrity,
            "github-api",
            "run:9001",
            fetchedAt
        );
        AuthoritativeCiRun authoritative = new AuthoritativeCiRun(
            handle,
            request.binding(),
            request.orderedTestIds(),
            CiOutcome.SUCCEEDED,
            0,
            startedAt,
            finishedAt,
            resultDigest,
            List.of(evidence),
            fetchedAt
        );
        return new VerificationContext(verifier, command, approval, request, handle, authoritative);
    }

    private record VerificationContext(
        RegressionCiReceiptVerifier verifier,
        CiExecutionCommand command,
        VerifiedCiApproval approval,
        CiRunRequest request,
        CiRunHandle handle,
        AuthoritativeCiRun authoritative
    ) {
    }
}
