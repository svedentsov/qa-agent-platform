package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Общая проверка смысловой целостности перед выполнением и перед записью в журнал. */
public final class RegressionIntegrity {

    private RegressionIntegrity() {
    }

    public static void requireAssessment(RegressionAssessment assessment) {
        RegressionAssessment value = Objects.requireNonNull(assessment, "assessment");
        DiffSnapshot diff = value.diff();
        ChangeImpact impact = value.impact();
        AffectedTestSet affected = value.affectedTests();
        RegressionPlan plan = value.plan();
        RegressionEvaluation evaluation = value.evaluation();

        boolean hashesValid = RegressionHashing.diffSnapshotHash(diff).equals(diff.snapshotHash())
            && RegressionHashing.impactHash(impact).equals(impact.impactHash())
            && RegressionHashing.affectedTestSetHash(affected).equals(affected.testSetHash())
            && RegressionHashing.planHash(plan).equals(plan.planHash())
            && RegressionHashing.evaluationHash(evaluation).equals(evaluation.evaluationHash())
            && RegressionHashing.assessmentHash(value).equals(value.assessmentHash());
        if (!hashesValid) {
            throw new IllegalArgumentException("REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        }

        boolean bindingsValid = value.workspaceId().equals(diff.workspaceId())
            && impact.diffSnapshotHash().equals(diff.snapshotHash())
            && affected.diffSnapshotHash().equals(diff.snapshotHash())
            && affected.impactHash().equals(impact.impactHash())
            && plan.diffSnapshotHash().equals(diff.snapshotHash())
            && plan.impactHash().equals(impact.impactHash())
            && plan.affectedTestSetHash().equals(affected.testSetHash())
            && !value.createdAt().isBefore(diff.observedAt());
        if (!bindingsValid) {
            throw new IllegalArgumentException("REGRESSION_ASSESSMENT_BINDING_INVALID");
        }

        Set<String> changedPaths = new HashSet<>(diff.changedFiles().stream().map(ChangedFile::path).toList());
        boolean foreignPath = impact.targets().stream().flatMap(target -> target.changedPaths().stream())
            .anyMatch(path -> !changedPaths.contains(path));
        foreignPath = foreignPath || impact.unknownAreas().stream().flatMap(area -> area.changedPaths().stream())
            .anyMatch(path -> !changedPaths.contains(path));
        if (foreignPath) {
            throw new IllegalArgumentException("REGRESSION_IMPACT_PATH_OUTSIDE_DIFF");
        }

        Set<String> targetIds = new HashSet<>(impact.targets().stream().map(ImpactTarget::targetId).toList());
        if (affected.tests().stream().flatMap(test -> test.impactTargetIds().stream())
            .anyMatch(id -> !targetIds.contains(id))) {
            throw new IllegalArgumentException("REGRESSION_AFFECTED_TEST_TARGET_UNKNOWN");
        }
        Set<UnknownArea> impactUnknownAreas = new HashSet<>(impact.unknownAreas());
        Set<UnknownArea> affectedUnknownAreas = new HashSet<>(affected.unknownAreas());
        if (!impactUnknownAreas.equals(affectedUnknownAreas)) {
            throw new IllegalArgumentException("REGRESSION_UNKNOWN_AREA_SET_MISMATCH");
        }
        Set<String> unknownAreaCodes = new HashSet<>(
            impact.unknownAreas().stream().map(UnknownArea::code).toList()
        );
        boolean invalidUnknownAreaBinding = affected.tests().stream().anyMatch(test ->
            !unknownAreaCodes.containsAll(test.coveredUnknownAreaCodes())
                || (!test.coveredUnknownAreaCodes().isEmpty()
                    && !test.reasons().contains(SelectionReason.RISK_FALLBACK))
        );
        if (invalidUnknownAreaBinding) {
            throw new IllegalArgumentException("REGRESSION_UNKNOWN_AREA_BINDING_INVALID");
        }
        Set<String> coveredUnknownAreaCodes = new HashSet<>(affected.tests().stream()
            .filter(test -> test.reasons().contains(SelectionReason.RISK_FALLBACK))
            .flatMap(test -> test.coveredUnknownAreaCodes().stream())
            .toList());
        boolean unknownTargetWithoutFallback = impact.targets().stream()
            .anyMatch(target -> target.kind() == ImpactKind.UNKNOWN)
            && affected.tests().stream()
                .noneMatch(test -> test.reasons().contains(SelectionReason.RISK_FALLBACK));
        if (plan.status() == PlanStatus.READY
            && (!coveredUnknownAreaCodes.containsAll(unknownAreaCodes)
                || unknownTargetWithoutFallback)) {
            throw new IllegalArgumentException("REGRESSION_UNKNOWN_AREA_UNCOVERED");
        }

        Map<String, AffectedTest> testsById = new HashMap<>();
        affected.tests().forEach(test -> testsById.put(test.testId(), test));
        var ranked = plan.selectedTests().stream()
            .sorted(Comparator.comparingInt(PrioritizedTest::rank))
            .toList();
        for (int index = 0; index < ranked.size(); index++) {
            PrioritizedTest selected = ranked.get(index);
            AffectedTest source = testsById.get(selected.testId());
            if (selected.rank() != index + 1
                || source == null
                || source.mandatory() != selected.mandatory()
                || !source.reasons().equals(selected.reasons())) {
                throw new IllegalArgumentException("REGRESSION_PLAN_SELECTION_INVALID");
            }
            Set<String> verifiedEvidence = new HashSet<>(source.evidence().stream()
                .filter(EvidenceRef::verified)
                .map(EvidenceRef::contentHash)
                .toList());
            if (!verifiedEvidence.containsAll(selected.evidenceHashes())) {
                throw new IllegalArgumentException("REGRESSION_PLAN_EVIDENCE_INVALID");
            }
        }
        String selectedHash = RegressionHashing.selectedTestSetHash(
            ranked.stream().map(PrioritizedTest::testId).toList()
        );
        if (!selectedHash.equals(plan.selectedTestSetHash())) {
            throw new IllegalArgumentException("REGRESSION_SELECTED_TEST_SET_HASH_INVALID");
        }

        boolean evaluationValid = switch (evaluation.status()) {
            case PASSED -> evaluation.recall().basisPoints() >= evaluation.targetRecallBasisPoints()
                && evaluation.precision().basisPoints() >= evaluation.targetPrecisionBasisPoints();
            case FAILED -> evaluation.recall().basisPoints() < evaluation.targetRecallBasisPoints()
                || evaluation.precision().basisPoints() < evaluation.targetPrecisionBasisPoints();
            case NOT_EVALUATED -> !evaluation.recall().evaluated() && !evaluation.precision().evaluated();
        };
        if (!evaluationValid) {
            throw new IllegalArgumentException("REGRESSION_EVALUATION_SEMANTICS_INVALID");
        }
    }

    public static void requireCiReceipt(VerifiedCiReceipt receipt) {
        VerifiedCiReceipt value = Objects.requireNonNull(receipt, "receipt");
        boolean hashesValid = RegressionHashing.ciBindingHash(value.binding())
            .equals(value.binding().bindingHash())
            && RegressionHashing.ciReceiptHash(value).equals(value.receiptHash())
            && RegressionHashing.selectedTestSetHash(value.executedTestIds())
                .equals(value.binding().selectedTestSetHash())
            && !"0".repeat(64).equals(value.binding().assessmentHash())
            && !"0".repeat(64).equals(value.binding().approvalTargetHash())
            && !"0".repeat(64).equals(value.binding().approvalHash());
        if (!hashesValid || !value.handle().requestBindingHash().equals(value.binding().bindingHash())) {
            throw new IllegalArgumentException("REGRESSION_CI_RECEIPT_INTEGRITY_INVALID");
        }
        if (value.startedAt().isBefore(value.handle().acceptedAt())) {
            throw new IllegalArgumentException("REGRESSION_CI_RECEIPT_TIME_INVALID");
        }
        boolean hasEvidence = value.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.CI_RUN
            && item.contentHash().equals(value.resultDigest())
            && !item.observedAt().isBefore(value.finishedAt()));
        if (!hasEvidence) {
            throw new IllegalArgumentException("REGRESSION_CI_RECEIPT_EVIDENCE_INVALID");
        }
        boolean hasApprovalEvidence = value.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.APPROVAL
            && item.contentHash().equals(value.binding().approvalTargetHash())
            && !item.observedAt().isAfter(value.handle().acceptedAt()));
        if (!hasApprovalEvidence) {
            throw new IllegalArgumentException("REGRESSION_CI_RECEIPT_APPROVAL_EVIDENCE_INVALID");
        }
    }

    public static void requireCiApproval(
        CiExecutionCommand command,
        VerifiedCiApproval approval
    ) {
        CiExecutionCommand execution = Objects.requireNonNull(command, "command");
        VerifiedCiApproval value = Objects.requireNonNull(approval, "approval");
        ServerCiApprovalClaim claim = value.claim();
        CiApprovalTarget target = claim.target();

        boolean hashesValid = RegressionHashing.ciApprovalTargetHash(target).equals(target.targetHash())
            && RegressionHashing.ciApprovalHash(claim).equals(value.approvalHash());
        if (!hashesValid || !claim.equals(execution.approvalClaim())) {
            throw new IllegalArgumentException("REGRESSION_CI_APPROVAL_INTEGRITY_INVALID");
        }

        RegressionAssessment assessment = execution.assessment();
        boolean bindingsValid = target.scopeHash().equals(execution.scopeHash())
            && target.workspaceId().equals(assessment.workspaceId())
            && target.journeyId().equals(execution.journeyId())
            && target.ciStepId().equals(execution.ciStepId())
            && target.ciRequestId().equals(execution.requestId())
            && target.ciIdempotencyKey().equals(execution.idempotencyKey())
            && target.assessmentHash().equals(assessment.assessmentHash())
            && target.regressionPlanHash().equals(assessment.plan().planHash())
            && target.selectedTestSetHash().equals(assessment.plan().selectedTestSetHash())
            && target.ciConfigurationHash().equals(execution.ciConfigurationHash());
        if (!bindingsValid) {
            throw new IllegalArgumentException("REGRESSION_CI_APPROVAL_BINDING_INVALID");
        }

        EvidenceRef evidence = claim.evidence();
        boolean evidenceValid = evidence.verified()
            && evidence.kind() == EvidenceKind.APPROVAL
            && evidence.contentHash().equals(target.targetHash())
            && !evidence.observedAt().isBefore(claim.approvedAt())
            && !evidence.observedAt().isAfter(value.verifiedAt());
        if (!evidenceValid) {
            throw new IllegalArgumentException("REGRESSION_CI_APPROVAL_EVIDENCE_INVALID");
        }

        if (execution.requestedAt().isBefore(claim.approvedAt())
            || !execution.requestedAt().isBefore(claim.expiresAt())
            || value.verifiedAt().isBefore(claim.approvedAt())
            || !value.verifiedAt().isBefore(claim.expiresAt())) {
            throw new IllegalArgumentException("REGRESSION_CI_APPROVAL_TIME_INVALID");
        }
    }
}
