package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityAssessmentEvaluatorTest {

    private final SecurityAssessmentEvaluator evaluator =
        new SecurityAssessmentEvaluator(new SecurityJourneyProperties());

    @Test
    void passesOnlyACompleteRunWithAllConfirmedCriticalRulesCovered() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);

        SecurityAssessment assessment = evaluator.evaluate(
            snapshot, SecurityJourneyTestFixtures.receipt(snapshot, "", false, List.of())
        );

        assertEquals(AssessmentStatus.PASSED, assessment.status());
        assertEquals(1, assessment.confirmedCriticalRuleCount());
        assertEquals(1, assessment.coveredConfirmedCriticalRuleCount());
    }

    @Test
    void aConfirmedCriticalScenarioFailureCannotBecomeSuccess() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        String failed = snapshot.plan().scenarios().stream()
            .filter(item -> item.basis() == ScenarioBasis.CONFIRMED_RULE)
            .filter(item -> item.criticality() == Criticality.CRITICAL)
            .findFirst().orElseThrow().scenarioId();

        SecurityAssessment assessment = evaluator.evaluate(
            snapshot, SecurityJourneyTestFixtures.receipt(snapshot, failed, false, List.of())
        );

        assertEquals(AssessmentStatus.FAILED, assessment.status());
        assertTrue(assessment.findings().stream().anyMatch(item ->
            item.certainty() == FindingCertainty.CONFIRMED
                && item.severity() == Severity.CRITICAL));
    }

    @Test
    void aCriticalHypothesisAndAPartialRunRemainNotEvaluated() {
        SecurityJourneySnapshot withHypothesis = SecurityJourneyTestFixtures.approved(true);
        SecurityAssessment hypothesis = evaluator.evaluate(
            withHypothesis,
            SecurityJourneyTestFixtures.receipt(withHypothesis, "", false, List.of())
        );
        SecurityJourneySnapshot completeModel = SecurityJourneyTestFixtures.approved(false);
        SecurityAssessment partial = evaluator.evaluate(
            completeModel,
            SecurityJourneyTestFixtures.receipt(completeModel, "", true, List.of())
        );

        assertEquals(AssessmentStatus.NOT_EVALUATED, hypothesis.status());
        assertEquals("CRITICAL_HYPOTHESES_REMAIN", hypothesis.reasonCode());
        assertEquals(AssessmentStatus.NOT_EVALUATED, partial.status());
        assertEquals("EXECUTION_OR_SAST_INCOMPLETE", partial.reasonCode());
    }

    @Test
    void aHighConfidenceSastFindingIsAConfirmedFailure() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SastFinding finding = SecurityJourneyTestFixtures.sastFinding(
            snapshot, Severity.HIGH, 9_000
        );

        SecurityAssessment assessment = evaluator.evaluate(
            snapshot,
            SecurityJourneyTestFixtures.receipt(snapshot, "", false, List.of(finding))
        );

        assertEquals(AssessmentStatus.FAILED, assessment.status());
        assertEquals(FindingSource.SAST, assessment.findings().getFirst().source());
        assertEquals(FindingCertainty.CONFIRMED, assessment.findings().getFirst().certainty());
    }
}
