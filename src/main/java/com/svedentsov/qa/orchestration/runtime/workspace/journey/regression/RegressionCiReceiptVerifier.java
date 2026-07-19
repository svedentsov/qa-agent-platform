package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Строит квитанцию только после повторного чтения и точной сверки авторитетной записи CI. */
@Component
public final class RegressionCiReceiptVerifier {

    private final String verifierId;

    public RegressionCiReceiptVerifier(RegressionJourneyProperties properties) {
        RegressionJourneyProperties safe = properties == null ? new RegressionJourneyProperties() : properties;
        String configured = safe.getCiReceiptVerifierId();
        this.verifierId = configured == null || configured.isBlank()
            ? "j2-authoritative-ci-v1"
            : configured.trim();
    }

    public CiRunRequest request(CiExecutionCommand command, VerifiedCiApproval approval) {
        Objects.requireNonNull(command, "command");
        RegressionIntegrity.requireAssessment(command.assessment());
        RegressionIntegrity.requireCiApproval(command, approval);
        RegressionAssessment assessment = command.assessment();
        if (assessment.plan().status() != PlanStatus.READY) {
            throw new IllegalStateException("CI нельзя запускать для плана NOT_EVALUATED");
        }
        List<String> orderedTests = assessment.plan().selectedTests().stream()
            .sorted(java.util.Comparator.comparingInt(PrioritizedTest::rank))
            .map(PrioritizedTest::testId)
            .toList();
        String selectedHash = RegressionHashing.selectedTestSetHash(orderedTests);
        if (!selectedHash.equals(assessment.plan().selectedTestSetHash())) {
            throw new IllegalArgumentException("Хеш выбранного набора не соответствует плану");
        }
        CiRunBinding unhashed = new CiRunBinding(
            assessment.workspaceId(),
            assessment.diff().snapshotHash(),
            assessment.diff().base().commitHash(),
            assessment.diff().head().commitHash(),
            assessment.assessmentHash(),
            assessment.plan().planHash(),
            selectedHash,
            approval.claim().target().targetHash(),
            approval.approvalHash(),
            command.ciConfigurationHash(),
            "0".repeat(64)
        );
        CiRunBinding binding = new CiRunBinding(
            unhashed.workspaceId(), unhashed.diffSnapshotHash(), unhashed.baseCommit(), unhashed.headCommit(),
            unhashed.assessmentHash(), unhashed.regressionPlanHash(), unhashed.selectedTestSetHash(),
            unhashed.approvalTargetHash(), unhashed.approvalHash(), unhashed.ciConfigurationHash(),
            RegressionHashing.ciBindingHash(unhashed)
        );
        return new CiRunRequest(
            command.requestId(),
            command.idempotencyKey(),
            binding,
            orderedTests,
            command.requestedAt()
        );
    }

    public VerifiedCiReceipt verify(
        CiExecutionCommand command,
        VerifiedCiApproval approval,
        CiRunRequest request,
        CiRunHandle handle,
        AuthoritativeCiRun authoritative
    ) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(authoritative, "authoritative");
        RegressionIntegrity.requireCiApproval(command, approval);
        if (!request(command, approval).equals(request)) {
            throw mismatch("CI_REQUEST_BINDING_MISMATCH");
        }
        if (!request.binding().bindingHash().equals(handle.requestBindingHash())) {
            throw mismatch("CI_HANDLE_BINDING_MISMATCH");
        }
        if (handle.acceptedAt().isBefore(request.requestedAt())
            || handle.acceptedAt().isBefore(approval.verifiedAt())
            || authoritative.startedAt().isBefore(handle.acceptedAt())) {
            throw mismatch("CI_RUN_TIME_BINDING_MISMATCH");
        }
        if (!handle.acceptedAt().isBefore(approval.claim().expiresAt())) {
            throw mismatch("CI_APPROVAL_EXPIRED_BEFORE_ACCEPTANCE");
        }
        if (!handle.equals(authoritative.handle())) {
            throw mismatch("CI_RUN_IDENTITY_MISMATCH");
        }
        if (!request.binding().equals(authoritative.binding())
            || !RegressionHashing.ciBindingHash(authoritative.binding()).equals(authoritative.binding().bindingHash())) {
            throw mismatch("CI_AUTHORITATIVE_BINDING_MISMATCH");
        }
        String executedHash = RegressionHashing.selectedTestSetHash(authoritative.executedTestIds());
        if (!executedHash.equals(request.binding().selectedTestSetHash())
            || !executedHash.equals(RegressionHashing.selectedTestSetHash(request.orderedTestIds()))) {
            throw mismatch("CI_EXECUTED_TEST_SET_MISMATCH");
        }
        if (authoritative.evidence().stream().noneMatch(item -> item.verified()
            && item.kind() == EvidenceKind.CI_RUN
            && item.contentHash().equals(authoritative.resultDigest())
            && !item.observedAt().isBefore(authoritative.finishedAt()))) {
            throw mismatch("CI_RESULT_EVIDENCE_MISSING");
        }

        List<EvidenceRef> receiptEvidence = java.util.stream.Stream.concat(
            java.util.stream.Stream.of(approval.claim().evidence()),
            authoritative.evidence().stream()
        ).toList();
        VerifiedCiReceipt unhashed = new VerifiedCiReceipt(
            command.receiptId(),
            command.journeyId(),
            handle,
            request.binding(),
            authoritative.executedTestIds(),
            authoritative.outcome(),
            authoritative.exitCode(),
            authoritative.resultDigest(),
            receiptEvidence,
            verifierId,
            authoritative.startedAt(),
            authoritative.finishedAt(),
            authoritative.fetchedAt(),
            "0".repeat(64)
        );
        return new VerifiedCiReceipt(
            unhashed.receiptId(), unhashed.journeyId(), unhashed.handle(), unhashed.binding(),
            unhashed.executedTestIds(), unhashed.outcome(), unhashed.exitCode(), unhashed.resultDigest(),
            unhashed.evidence(), unhashed.verifierId(), unhashed.startedAt(), unhashed.finishedAt(),
            unhashed.verifiedAt(), RegressionHashing.ciReceiptHash(unhashed)
        );
    }

    private IllegalStateException mismatch(String code) {
        return new IllegalStateException(code);
    }
}
