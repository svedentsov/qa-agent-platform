package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RegressionIntegrityBoundaryTest {
    private static final String H1 = "1".repeat(64);

    private RegressionAssessment assessment;
    private ServerCiApprovalClaim claim;
    private VerifiedCiApproval approval;

    @BeforeEach
    void setUp() {
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = RegressionTestFixtures.affected(
            diff,
            impact,
            List.of(RegressionTestFixtures.test(
                "test:a", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true)),
            List.of());
        RegressionPlan plan = new RegressionSuitePrioritizer(new RegressionJourneyProperties())
            .prioritize(diff, impact, affected);
        assessment = RegressionTestFixtures.assessment(plan, diff, impact, affected);
        claim = RegressionTestFixtures.ciApprovalClaim(
            assessment,
            RegressionTestFixtures.sha("scope"),
            RegressionTestFixtures.sha("ci-config"),
            uuid(1),
            uuid(2),
            "ci-boundary");
        approval = RegressionTestFixtures.verifiedCiApproval(claim);
    }

    @Test
    void acceptsExactVerifiedApprovalAndRejectsNullInputs() {
        RegressionIntegrity.requireCiApproval(command(claim), approval);
        assertThatThrownBy(() -> RegressionIntegrity.requireCiApproval(null, approval))
            .isInstanceOf(NullPointerException.class).hasMessage("command");
        assertThatThrownBy(() -> RegressionIntegrity.requireCiApproval(command(claim), null))
            .isInstanceOf(NullPointerException.class).hasMessage("approval");
    }

    @Test
    void rejectsTargetApprovalHashAndClaimSubstitution() {
        CiApprovalTarget target = claim.target();
        CiApprovalTarget wrongTargetHash = new CiApprovalTarget(
            target.scopeHash(), target.workspaceId(), target.journeyId(), target.ciStepId(),
            target.ciRequestId(), target.ciIdempotencyKey(), target.assessmentHash(),
            target.regressionPlanHash(), target.selectedTestSetHash(), target.ciConfigurationHash(), H1);
        ServerCiApprovalClaim wrongTargetClaim = claim(wrongTargetHash, claim.evidence());
        VerifiedCiApproval wrongTarget = verified(wrongTargetClaim);
        assertInvalid(command(wrongTargetClaim), wrongTarget, "REGRESSION_CI_APPROVAL_INTEGRITY_INVALID");

        VerifiedCiApproval wrongApprovalHash = new VerifiedCiApproval(
            claim, approval.verifierId(), approval.verifiedAt(), H1);
        assertInvalid(command(claim), wrongApprovalHash, "REGRESSION_CI_APPROVAL_INTEGRITY_INVALID");

        CiExecutionCommand substituted = command(claim);
        when(substituted.approvalClaim()).thenReturn(wrongTargetClaim);
        assertInvalid(substituted, approval, "REGRESSION_CI_APPROVAL_INTEGRITY_INVALID");
    }

    @Test
    void rejectsEveryApprovalTargetCoordinateMismatch() {
        assertBindingMismatch(commandWith(command -> when(command.scopeHash()).thenReturn(H1)));
        assertBindingTargetMismatch(targetWithWorkspace(uuid(100)));
        assertBindingMismatch(commandWith(command -> when(command.journeyId()).thenReturn(uuid(101))));
        assertBindingMismatch(commandWith(command -> when(command.ciStepId()).thenReturn(uuid(102))));
        assertBindingMismatch(commandWith(command -> when(command.requestId()).thenReturn(uuid(103))));
        assertBindingMismatch(commandWith(command -> when(command.idempotencyKey()).thenReturn("other-key")));
        assertBindingMismatch(commandWith(command -> when(command.assessment()).thenReturn(
            assessmentWithHash(H1))));
        assertBindingMismatch(commandWith(command -> when(command.assessment()).thenReturn(
            assessmentWithPlanHash(H1))));
        assertBindingMismatch(commandWith(command -> when(command.assessment()).thenReturn(
            assessmentWithSelectedHash(H1))));
        assertBindingMismatch(commandWith(command -> when(command.ciConfigurationHash()).thenReturn(H1)));
    }

    @Test
    void rejectsUnverifiedMisboundAndMistimedApprovalEvidence() {
        EvidenceRef evidence = claim.evidence();
        assertEvidenceInvalid(evidence(
            evidence.contentHash(), EvidenceIntegrity.UNVERIFIED, evidence.observedAt()));
        assertEvidenceInvalid(evidence(H1, EvidenceIntegrity.VERIFIED, evidence.observedAt()));
        assertEvidenceInvalid(evidence(
            evidence.contentHash(), EvidenceIntegrity.VERIFIED, claim.approvedAt().minusSeconds(1)));
        assertEvidenceInvalid(evidence(
            evidence.contentHash(), EvidenceIntegrity.VERIFIED, approval.verifiedAt().plusSeconds(1)));
    }

    @Test
    void rejectsExecutionOutsideApprovedTimeWindow() {
        CiExecutionCommand premature = command(claim);
        when(premature.requestedAt()).thenReturn(claim.approvedAt().minusSeconds(1));
        assertInvalid(premature, approval, "REGRESSION_CI_APPROVAL_TIME_INVALID");

        CiExecutionCommand expired = command(claim);
        when(expired.requestedAt()).thenReturn(claim.expiresAt());
        assertInvalid(expired, approval, "REGRESSION_CI_APPROVAL_TIME_INVALID");
    }

    @Test
    void assessmentRejectsEveryIndependentHashAndArtifactBindingMismatch() {
        assertThatCode(() -> RegressionIntegrity.requireAssessment(assessment)).doesNotThrowAnyException();

        assertAssessmentInvalid(assessmentWith(
                diffWithHash(H1), assessment.impact(), assessment.affectedTests(),
                assessment.plan(), assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), impactWith(assessment.impact().diffSnapshotHash(), H1),
                assessment.affectedTests(), assessment.plan(), assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(),
                affectedWith(assessment.affectedTests().diffSnapshotHash(),
                        assessment.affectedTests().impactHash(), H1),
                assessment.plan(), assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(),
                planWith(assessment.plan(), assessment.plan().diffSnapshotHash(),
                        assessment.plan().impactHash(), assessment.plan().affectedTestSetHash(),
                        assessment.plan().selectedTests(), assessment.plan().selectedTestSetHash(), H1),
                assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), assessment.plan(),
                evaluationWithHash(assessment.evaluation(), H1), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");
        assertAssessmentInvalid(new RegressionAssessment(
                assessment.journeyId(), assessment.workspaceId(), assessment.idempotencyKey(),
                assessment.diff(), assessment.impact(), assessment.affectedTests(), assessment.plan(),
                assessment.evaluation(), assessment.createdAt(), H1),
                "REGRESSION_ASSESSMENT_INTEGRITY_INVALID");

        ChangeImpact reboundImpact = impactWith(H1, null);
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), reboundImpact, assessment.affectedTests(), assessment.plan(),
                assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_BINDING_INVALID");
        AffectedTestSet reboundAffectedDiff = affectedWith(H1,
                assessment.affectedTests().impactHash(), null);
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), reboundAffectedDiff, assessment.plan(),
                assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_BINDING_INVALID");
        AffectedTestSet reboundAffectedImpact = affectedWith(
                assessment.affectedTests().diffSnapshotHash(), H1, null);
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), reboundAffectedImpact, assessment.plan(),
                assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_ASSESSMENT_BINDING_INVALID");
        for (int coordinate = 0; coordinate < 3; coordinate++) {
            String diffHash = coordinate == 0 ? H1 : assessment.plan().diffSnapshotHash();
            String impactHash = coordinate == 1 ? H1 : assessment.plan().impactHash();
            String affectedHash = coordinate == 2 ? H1 : assessment.plan().affectedTestSetHash();
            RegressionPlan reboundPlan = planWith(
                    assessment.plan(), diffHash, impactHash, affectedHash,
                    assessment.plan().selectedTests(), assessment.plan().selectedTestSetHash(), null);
            assertAssessmentInvalid(assessmentWith(
                    assessment.diff(), assessment.impact(), assessment.affectedTests(), reboundPlan,
                    assessment.evaluation(), assessment.createdAt()),
                    "REGRESSION_ASSESSMENT_BINDING_INVALID");
        }
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), assessment.plan(),
                assessment.evaluation(), assessment.diff().observedAt().minusSeconds(1)),
                "REGRESSION_ASSESSMENT_BINDING_INVALID");
    }

    @Test
    void assessmentEvaluationSemanticsExerciseEveryPassedAndFailedMetricBoundary() {
        assertEvaluationAccepted(EvaluationStatus.PASSED, 9_000, 9_000, 8_000, 8_000);
        assertEvaluationRejected(EvaluationStatus.PASSED, 7_999, 9_000, 8_000, 8_000);
        assertEvaluationRejected(EvaluationStatus.PASSED, 9_000, 7_999, 8_000, 8_000);
        assertEvaluationAccepted(EvaluationStatus.FAILED, 7_999, 9_000, 8_000, 8_000);
        assertEvaluationAccepted(EvaluationStatus.FAILED, 9_000, 7_999, 8_000, 8_000);
        assertEvaluationRejected(EvaluationStatus.FAILED, 9_000, 9_000, 8_000, 8_000);
    }

    @Test
    void assessmentPlanSelectionRejectsRankSourceMandatoryReasonsEvidenceAndSetHashIndependently() {
        PrioritizedTest selected = assessment.plan().selectedTests().getFirst();
        assertSelectionInvalid(selectedWith(selected, selected.testId(), 2,
                selected.mandatory(), selected.reasons(), selected.evidenceHashes()));
        assertSelectionInvalid(selectedWith(selected, "missing:test", 1,
                selected.mandatory(), selected.reasons(), selected.evidenceHashes()));
        assertSelectionInvalid(selectedWith(selected, selected.testId(), 1,
                !selected.mandatory(), selected.reasons(), selected.evidenceHashes()));
        assertSelectionInvalid(selectedWith(selected, selected.testId(), 1,
                selected.mandatory(), Set.of(SelectionReason.MANUAL_MANDATORY), selected.evidenceHashes()));
        assertSelectionInvalid(selectedWith(selected, selected.testId(), 1,
                selected.mandatory(), selected.reasons(), List.of(H1)),
                "REGRESSION_PLAN_EVIDENCE_INVALID");

        RegressionPlan wrongSelectedHash = planWith(
                assessment.plan(), assessment.plan().diffSnapshotHash(), assessment.plan().impactHash(),
                assessment.plan().affectedTestSetHash(), assessment.plan().selectedTests(), H1, null);
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), wrongSelectedHash,
                assessment.evaluation(), assessment.createdAt()),
                "REGRESSION_SELECTED_TEST_SET_HASH_INVALID");
    }

    private DiffSnapshot diffWithHash(String hash) {
        DiffSnapshot source = assessment.diff();
        return new DiffSnapshot(
                source.snapshotId(), source.workspaceId(), source.repositoryId(), source.base(), source.head(),
                source.mergeBaseCommit(), source.diffHash(), source.changedFiles(), source.evidence(),
                source.observedAt(), hash);
    }

    private ChangeImpact impactWith(String diffHash, String explicitHash) {
        ChangeImpact source = assessment.impact();
        ChangeImpact draft = new ChangeImpact(diffHash, source.targets(), source.unknownAreas(), H1);
        return new ChangeImpact(draft.diffSnapshotHash(), draft.targets(), draft.unknownAreas(),
                explicitHash == null ? RegressionHashing.impactHash(draft) : explicitHash);
    }

    private AffectedTestSet affectedWith(String diffHash, String impactHash, String explicitHash) {
        AffectedTestSet source = assessment.affectedTests();
        AffectedTestSet draft = new AffectedTestSet(
                diffHash, impactHash, source.tests(), source.unknownAreas(), H1);
        return new AffectedTestSet(
                draft.diffSnapshotHash(), draft.impactHash(), draft.tests(), draft.unknownAreas(),
                explicitHash == null ? RegressionHashing.affectedTestSetHash(draft) : explicitHash);
    }

    private RegressionPlan planWith(RegressionPlan source, String diffHash, String impactHash,
                                    String affectedHash, List<PrioritizedTest> selected,
                                    String selectedHash, String explicitHash) {
        RegressionPlan draft = new RegressionPlan(
                diffHash, impactHash, affectedHash, source.algorithmVersion(), source.status(),
                source.reasonCode(), selected, selectedHash, source.plannedAt(), H1);
        return new RegressionPlan(
                draft.diffSnapshotHash(), draft.impactHash(), draft.affectedTestSetHash(),
                draft.algorithmVersion(), draft.status(), draft.reasonCode(), draft.selectedTests(),
                draft.selectedTestSetHash(), draft.plannedAt(),
                explicitHash == null ? RegressionHashing.planHash(draft) : explicitHash);
    }

    private RegressionEvaluation evaluationWithHash(RegressionEvaluation source, String hash) {
        return new RegressionEvaluation(
                source.status(), source.reasonCode(), source.recall(), source.precision(),
                source.truePositives(), source.falsePositives(), source.falseNegatives(),
                source.targetRecallBasisPoints(), source.targetPrecisionBasisPoints(),
                source.evidence(), hash);
    }

    private RegressionAssessment assessmentWith(
            DiffSnapshot diff, ChangeImpact impact, AffectedTestSet affected,
            RegressionPlan plan, RegressionEvaluation evaluation, Instant createdAt
    ) {
        RegressionAssessment draft = new RegressionAssessment(
                assessment.journeyId(), diff.workspaceId(), assessment.idempotencyKey(), diff, impact,
                affected, plan, evaluation, createdAt, H1);
        return new RegressionAssessment(
                draft.journeyId(), draft.workspaceId(), draft.idempotencyKey(), draft.diff(), draft.impact(),
                draft.affectedTests(), draft.plan(), draft.evaluation(), draft.createdAt(),
                RegressionHashing.assessmentHash(draft));
    }

    private RegressionEvaluation evaluation(EvaluationStatus status, int recall, int precision,
                                            int targetRecall, int targetPrecision) {
        RegressionEvaluation draft = new RegressionEvaluation(
                status, "boundary-evaluation", MetricValue.measured(recall), MetricValue.measured(precision),
                1, 0, 0, targetRecall, targetPrecision, List.of(), H1);
        return evaluationWithHash(draft, RegressionHashing.evaluationHash(draft));
    }

    private void assertEvaluationAccepted(EvaluationStatus status, int recall, int precision,
                                          int targetRecall, int targetPrecision) {
        RegressionAssessment value = assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), assessment.plan(),
                evaluation(status, recall, precision, targetRecall, targetPrecision), assessment.createdAt());
        assertThatCode(() -> RegressionIntegrity.requireAssessment(value)).doesNotThrowAnyException();
    }

    private void assertEvaluationRejected(EvaluationStatus status, int recall, int precision,
                                          int targetRecall, int targetPrecision) {
        RegressionAssessment value = assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), assessment.plan(),
                evaluation(status, recall, precision, targetRecall, targetPrecision), assessment.createdAt());
        assertAssessmentInvalid(value, "REGRESSION_EVALUATION_SEMANTICS_INVALID");
    }

    private PrioritizedTest selectedWith(PrioritizedTest source, String testId, int rank,
                                         boolean mandatory, Set<SelectionReason> reasons,
                                         List<String> evidenceHashes) {
        return new PrioritizedTest(testId, rank, source.score(), mandatory, reasons, evidenceHashes);
    }

    private void assertSelectionInvalid(PrioritizedTest selected) {
        assertSelectionInvalid(selected, "REGRESSION_PLAN_SELECTION_INVALID");
    }

    private void assertSelectionInvalid(PrioritizedTest selected, String message) {
        RegressionPlan changed = planWith(
                assessment.plan(), assessment.plan().diffSnapshotHash(), assessment.plan().impactHash(),
                assessment.plan().affectedTestSetHash(), List.of(selected),
                RegressionHashing.selectedTestSetHash(List.of(selected.testId())), null);
        assertAssessmentInvalid(assessmentWith(
                assessment.diff(), assessment.impact(), assessment.affectedTests(), changed,
                assessment.evaluation(), assessment.createdAt()),
                message);
    }

    private void assertAssessmentInvalid(RegressionAssessment value, String message) {
        assertThatThrownBy(() -> RegressionIntegrity.requireAssessment(value))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    private CiExecutionCommand command(ServerCiApprovalClaim approvalClaim) {
        CiExecutionCommand command = mock(CiExecutionCommand.class);
        CiApprovalTarget target = approvalClaim.target();
        when(command.approvalClaim()).thenReturn(approvalClaim);
        when(command.assessment()).thenReturn(assessment);
        when(command.scopeHash()).thenReturn(target.scopeHash());
        when(command.journeyId()).thenReturn(target.journeyId());
        when(command.ciStepId()).thenReturn(target.ciStepId());
        when(command.requestId()).thenReturn(target.ciRequestId());
        when(command.idempotencyKey()).thenReturn(target.ciIdempotencyKey());
        when(command.ciConfigurationHash()).thenReturn(target.ciConfigurationHash());
        when(command.requestedAt()).thenReturn(claim.approvedAt().plusSeconds(2));
        return command;
    }

    private CiExecutionCommand commandWith(java.util.function.Consumer<CiExecutionCommand> mutation) {
        CiExecutionCommand command = command(claim);
        mutation.accept(command);
        return command;
    }

    private void assertBindingMismatch(CiExecutionCommand command) {
        assertInvalid(command, approval, "REGRESSION_CI_APPROVAL_BINDING_INVALID");
    }

    private void assertEvidenceInvalid(EvidenceRef evidence) {
        ServerCiApprovalClaim alteredClaim = claim(claim.target(), evidence);
        VerifiedCiApproval alteredApproval = verified(alteredClaim);
        assertInvalid(command(alteredClaim), alteredApproval, "REGRESSION_CI_APPROVAL_EVIDENCE_INVALID");
    }

    private ServerCiApprovalClaim claim(CiApprovalTarget target, EvidenceRef evidence) {
        return new ServerCiApprovalClaim(
            claim.approvalId(), target, claim.authorityId(), claim.approvedBy(),
            claim.approvalTokenHash(), evidence, claim.approvedAt(), claim.expiresAt());
    }

    private VerifiedCiApproval verified(ServerCiApprovalClaim value) {
        return new VerifiedCiApproval(
            value,
            approval.verifierId(),
            approval.verifiedAt(),
            RegressionHashing.ciApprovalHash(value));
    }

    private EvidenceRef evidence(String contentHash, EvidenceIntegrity integrity, Instant observedAt) {
        EvidenceRef source = claim.evidence();
        return new EvidenceRef(
            UUID.randomUUID(), source.kind(), contentHash, integrity,
            source.source(), source.subjectId(), observedAt);
    }

    private RegressionAssessment assessmentWithHash(String hash) {
        return assessment(assessment.workspaceId(), hash, assessment.plan());
    }

    private CiApprovalTarget targetWithWorkspace(UUID workspaceId) {
        CiApprovalTarget source = claim.target();
        CiApprovalTarget draft = new CiApprovalTarget(
            source.scopeHash(), workspaceId, source.journeyId(), source.ciStepId(),
            source.ciRequestId(), source.ciIdempotencyKey(), source.assessmentHash(),
            source.regressionPlanHash(), source.selectedTestSetHash(), source.ciConfigurationHash(), H1);
        return new CiApprovalTarget(
            draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
            draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
            draft.regressionPlanHash(), draft.selectedTestSetHash(), draft.ciConfigurationHash(),
            RegressionHashing.ciApprovalTargetHash(draft));
    }

    private void assertBindingTargetMismatch(CiApprovalTarget target) {
        ServerCiApprovalClaim alteredClaim = claim(target, claim.evidence());
        VerifiedCiApproval alteredApproval = verified(alteredClaim);
        assertInvalid(command(alteredClaim), alteredApproval, "REGRESSION_CI_APPROVAL_BINDING_INVALID");
    }

    private RegressionAssessment assessmentWithPlanHash(String hash) {
        RegressionPlan plan = plan(hash, assessment.plan().selectedTestSetHash());
        return assessment(assessment.workspaceId(), assessment.assessmentHash(), plan);
    }

    private RegressionAssessment assessmentWithSelectedHash(String hash) {
        RegressionPlan plan = plan(assessment.plan().planHash(), hash);
        return assessment(assessment.workspaceId(), assessment.assessmentHash(), plan);
    }

    private RegressionAssessment assessment(UUID workspaceId, String hash, RegressionPlan plan) {
        return new RegressionAssessment(
            assessment.journeyId(), workspaceId, assessment.idempotencyKey(), assessment.diff(),
            assessment.impact(), assessment.affectedTests(), plan, assessment.evaluation(),
            assessment.createdAt(), hash);
    }

    private RegressionPlan plan(String planHash, String selectedHash) {
        RegressionPlan source = assessment.plan();
        return new RegressionPlan(
            source.diffSnapshotHash(), source.impactHash(), source.affectedTestSetHash(),
            source.algorithmVersion(), source.status(), source.reasonCode(), source.selectedTests(),
            selectedHash, source.plannedAt(), planHash);
    }

    private void assertInvalid(
        CiExecutionCommand command,
        VerifiedCiApproval value,
        String message
    ) {
        assertThatThrownBy(() -> RegressionIntegrity.requireCiApproval(command, value))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage(message);
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }
}
