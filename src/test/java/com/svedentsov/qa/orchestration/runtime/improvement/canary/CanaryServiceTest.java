package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanaryServiceTest {

    @Test
    void startsOnlyAfterEvaluationAndTwoVerifiedHumanSignatures() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(
            repository, ObservationReadResult.unavailable(CanaryTestFixtures.AS_OF));

        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();

        assertEquals(CanaryTestFixtures.plan(), plan);
        assertEquals(
            java.util.List.of("EVALUATION_BOUND", "HUMAN_APPROVAL_VERIFIED", "CANARY_STARTED"),
            repository.journal());
    }

    @Test
    void emptyApprovalVerificationFailsClosed() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = new CanaryService(
            query -> Mono.just(new EvaluationReadResult(
                EvaluationReadStatus.PRESENT, CanaryTestFixtures.evaluation(), query.asOf(), "PRESENT")),
            claim -> Mono.empty(),
            query -> Mono.just(ObservationReadResult.unavailable(query.asOf())),
            command -> Mono.just(CanaryTestFixtures.rollbackReceipt(command)),
            claim -> Mono.just(CanaryTestFixtures.verifiedEmergency(claim)),
            repository, CanaryTestFixtures.HASHING);

        CanaryException error = assertThrows(CanaryException.class, () ->
            service.start(CanaryTestFixtures.startCommand()).block());

        assertEquals(CanaryFailureCode.APPROVAL_REJECTED, error.code());
    }

    @Test
    void routingAdmitsOnlyStableBucketsInsideLimitedCohort() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(
            repository, ObservationReadResult.unavailable(CanaryTestFixtures.AS_OF));
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();

        ExposureReceipt admitted = service.admit(CanaryTestFixtures.inCohortExposure(
            plan, UUID.fromString("92000000-0000-0000-0000-000000000001"))).block();
        ExposureReceipt outside = service.admit(CanaryTestFixtures.outsideCohortExposure(plan)).block();

        assertEquals(ExposureDecision.ADMITTED, admitted.decision());
        assertEquals(ExposureDecision.NOT_IN_COHORT, outside.decision());
        assertEquals(1, repository.journal().stream()
            .filter("EXPOSURE_ADMITTED"::equals).count());
    }

    @Test
    void participantLimitCountsUniqueSubjectsAndAllowsExactRepeatUse() {
        CohortDefinition cohort = CanaryTestFixtures.cohort(1);
        StartCanaryCommand start = CanaryTestFixtures.startCommand(cohort);
        CanaryPlan expected = CanaryTestFixtures.plan(cohort);
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = new CanaryService(
            query -> Mono.just(new EvaluationReadResult(
                EvaluationReadStatus.PRESENT, CanaryTestFixtures.evaluation(), query.asOf(), "PRESENT")),
            claim -> Mono.just(CanaryTestFixtures.verifiedApproval(claim)),
            query -> Mono.just(ObservationReadResult.unavailable(query.asOf())),
            command -> Mono.just(CanaryTestFixtures.rollbackReceipt(command)),
            claim -> Mono.just(CanaryTestFixtures.verifiedEmergency(claim)),
            repository, CanaryTestFixtures.HASHING);
        CanaryPlan plan = service.start(start).block();
        ExposureCommand first = CanaryTestFixtures.inCohortExposure(
            plan, UUID.fromString("92000000-0000-0000-0000-000000000011"));
        ExposureCommand repeated = CanaryTestFixtures.exposure(
            plan, UUID.fromString("92000000-0000-0000-0000-000000000012"),
            first.subjectStableHash());

        assertEquals(expected, plan);
        assertEquals(ExposureDecision.ADMITTED, service.admit(first).block().decision());
        assertEquals(ExposureDecision.ADMITTED, service.admit(repeated).block().decision());
        CanaryException error = assertThrows(CanaryException.class, () ->
            service.admit(CanaryTestFixtures.inCohortExposure(
                plan, UUID.fromString("92000000-0000-0000-0000-000000000013"))).block());
        assertEquals(CanaryFailureCode.EXPOSURE_REJECTED, error.code());
    }

    @Test
    void regressionAutomaticallyExecutesAndRecordsRollback() {
        CanaryPlan expectedPlan = CanaryTestFixtures.plan();
        CanaryObservation observation = CanaryTestFixtures.regressingObservation(expectedPlan);
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(repository, new ObservationReadResult(
            ObservationReadStatus.PRESENT, observation,
            CanaryTestFixtures.AS_OF.plusSeconds(600), "PRESENT"));
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();

        MonitoringResult result = service.monitor(new MonitorCommand(
            UUID.fromString("92000000-0000-0000-0000-000000000002"), plan.planId(),
            CanaryTestFixtures.AS_OF.plusSeconds(600))).block();

        assertEquals(MonitoringDecision.ROLLBACK_REQUIRED, result.record().decision());
        assertEquals(RollbackReceiptStatus.COMPLETED, result.rollbackReceipt().status());
        assertTrue(repository.journal().contains("ROLLBACK_REQUESTED"));
        assertTrue(repository.journal().contains("ROLLBACK_COMPLETED"));
    }

    @Test
    void lossOfObservationAlsoRollsBackInsteadOfPretendingSuccess() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(
            repository, ObservationReadResult.unavailable(CanaryTestFixtures.AS_OF.plusSeconds(600)));
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();

        MonitoringResult result = service.monitor(new MonitorCommand(
            UUID.fromString("92000000-0000-0000-0000-000000000003"), plan.planId(),
            CanaryTestFixtures.AS_OF.plusSeconds(600))).block();

        assertEquals(MonitoringReason.OBSERVATION_UNAVAILABLE, result.record().reason());
        assertEquals(RollbackReceiptStatus.COMPLETED, result.rollbackReceipt().status());
    }

    @Test
    void healthyCanaryStopsAtPromotionReadyAndWaitsForNextHumanDecision() {
        CanaryPlan expectedPlan = CanaryTestFixtures.plan();
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(repository, new ObservationReadResult(
            ObservationReadStatus.PRESENT, CanaryTestFixtures.healthyObservation(expectedPlan),
            CanaryTestFixtures.AS_OF.plusSeconds(600), "PRESENT"));
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();

        MonitoringResult result = service.monitor(new MonitorCommand(
            UUID.fromString("92000000-0000-0000-0000-000000000004"), plan.planId(),
            CanaryTestFixtures.AS_OF.plusSeconds(600))).block();

        assertEquals(MonitoringDecision.PROMOTION_READY, result.record().decision());
        assertEquals(null, result.rollbackReceipt());
        assertTrue(repository.journal().contains("PROMOTION_READY"));
    }

    @Test
    void emergencyStopIsPersistentAndRollsBackEveryMatchingActivePlan() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = CanaryTestFixtures.service(
            repository, ObservationReadResult.unavailable(CanaryTestFixtures.AS_OF));
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();
        EmergencyStopClaim claim = CanaryTestFixtures.emergencyClaim(
            new EmergencyTarget(EmergencyScope.GLOBAL, null, null, null));

        EmergencyStopResult stopped = service.emergencyStop(claim).block();
        ExposureReceipt denied = service.admit(CanaryTestFixtures.inCohortExposure(
            plan, UUID.fromString("92000000-0000-0000-0000-000000000005"))).block();

        assertEquals(1, stopped.rollbacks().size());
        assertEquals(ExposureDecision.DENIED_EMERGENCY_STOP, denied.decision());
        assertTrue(repository.journal().contains("ROLLBACK_COMPLETED"));
    }

    @Test
    void emergencyStopContinuesAfterOneRecordedRollbackFailure() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        AtomicInteger calls = new AtomicInteger();
        CanaryService service = new CanaryService(
            query -> Mono.just(new EvaluationReadResult(
                EvaluationReadStatus.PRESENT, CanaryTestFixtures.evaluation(), query.asOf(), "PRESENT")),
            claim -> Mono.just(CanaryTestFixtures.verifiedApproval(claim)),
            query -> Mono.just(ObservationReadResult.unavailable(query.asOf())),
            command -> calls.incrementAndGet() == 1
                ? Mono.error(new IllegalStateException("first rollback failed"))
                : Mono.just(CanaryTestFixtures.rollbackReceipt(command)),
            claim -> Mono.just(CanaryTestFixtures.verifiedEmergency(claim)),
            repository, CanaryTestFixtures.HASHING);
        StartCanaryCommand first = CanaryTestFixtures.startCommand();
        StartCanaryCommand second = new StartCanaryCommand(
            UUID.fromString("91000000-0000-0000-0000-000000000016"),
            first.scope(), first.candidate(), first.cohort(), first.rollbackPolicy(),
            first.approvalClaim(), first.asOf());
        service.start(first).block();
        service.start(second).block();

        EmergencyStopResult stopped = service.emergencyStop(CanaryTestFixtures.emergencyClaim(
            new EmergencyTarget(EmergencyScope.GLOBAL, null, null, null))).block();

        assertEquals(2, calls.get());
        assertEquals(1, stopped.rollbacks().size());
        assertEquals(1, stopped.failures().size());
        assertEquals(2, repository.journal().stream()
            .filter("ROLLBACK_REQUESTED"::equals).count());
        assertTrue(repository.journal().contains("ROLLBACK_FAILED"));
        assertTrue(repository.journal().contains("ROLLBACK_COMPLETED"));
    }
}
