package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CanaryPolicyTest {

    @Test
    void missingEvaluationCannotStartCanary() {
        StartCanaryCommand command = CanaryTestFixtures.startCommand();
        EvaluationQuery draft = new EvaluationQuery(
            command.scope(), command.candidate(), command.asOf(), ZERO_SHA256);
        EvaluationQuery query = new EvaluationQuery(
            draft.scope(), draft.candidate(), draft.asOf(), CanaryTestFixtures.HASHING.evaluationQueryHash(draft));

        CanaryException error = assertThrows(CanaryException.class, () ->
            CanaryTestFixtures.POLICY.requireUsableEvaluation(
                command, query, EvaluationReadResult.missing(command.asOf())));

        assertEquals(CanaryFailureCode.EVALUATION_MISSING, error.code());
    }

    @Test
    void cohortCannotExceedTenPercentOrSevenDays() {
        assertThrows(IllegalArgumentException.class, () -> new CohortDefinition(
            UUID.randomUUID(), 0, 1_001, 10, CanaryTestFixtures.sha("seed"),
            Instant.parse("2026-07-11T00:00:00Z"), Instant.parse("2026-07-12T00:00:00Z"),
            ZERO_SHA256));
        assertThrows(IllegalArgumentException.class, () -> new CohortDefinition(
            UUID.randomUUID(), 0, 100, 10, CanaryTestFixtures.sha("seed"),
            Instant.parse("2026-07-01T00:00:00Z"), Instant.parse("2026-07-12T00:00:00Z"),
            ZERO_SHA256));
    }

    @Test
    void healthyWindowBecomesReadyButIsNotPromotedAutomatically() {
        CanaryPlan plan = CanaryTestFixtures.plan();
        MonitorCommand command = new MonitorCommand(
            UUID.randomUUID(), plan.planId(), CanaryTestFixtures.AS_OF.plusSeconds(600));
        CanaryObservation observation = CanaryTestFixtures.healthyObservation(plan);

        MonitoringRecord record = CanaryTestFixtures.POLICY.monitoring(
            plan, command, new ObservationReadResult(
                ObservationReadStatus.PRESENT, observation, command.asOf(), "PRESENT"));

        assertEquals(MonitoringDecision.PROMOTION_READY, record.decision());
        assertEquals(MonitoringReason.HEALTHY_WINDOW, record.reason());
    }

    @Test
    void knownRegressionRequiresRollback() {
        CanaryPlan plan = CanaryTestFixtures.plan();
        MonitorCommand command = new MonitorCommand(
            UUID.randomUUID(), plan.planId(), CanaryTestFixtures.AS_OF.plusSeconds(600));

        MonitoringRecord record = CanaryTestFixtures.POLICY.monitoring(
            plan, command, new ObservationReadResult(
                ObservationReadStatus.PRESENT, CanaryTestFixtures.regressingObservation(plan),
                command.asOf(), "PRESENT"));

        assertEquals(MonitoringDecision.ROLLBACK_REQUIRED, record.decision());
        assertEquals(MonitoringReason.ERROR_RATE_REGRESSION, record.reason());
    }

    @Test
    void missingObservationAlsoRequiresRollback() {
        CanaryPlan plan = CanaryTestFixtures.plan();
        MonitorCommand command = new MonitorCommand(
            UUID.randomUUID(), plan.planId(), CanaryTestFixtures.AS_OF.plusSeconds(600));

        MonitoringRecord record = CanaryTestFixtures.POLICY.monitoring(
            plan, command, ObservationReadResult.unavailable(command.asOf()));

        assertEquals(MonitoringDecision.ROLLBACK_REQUIRED, record.decision());
        assertEquals(MonitoringReason.OBSERVATION_UNAVAILABLE, record.reason());
    }
}
