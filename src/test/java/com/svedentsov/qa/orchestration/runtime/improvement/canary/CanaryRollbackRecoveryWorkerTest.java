package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CanaryRollbackRecoveryWorkerTest {

    @Test
    void completesSavedCommandAfterProcessRestartAndDoesNotClaimItAgain() {
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        CanaryService service = new CanaryService(
            query -> Mono.just(new EvaluationReadResult(
                EvaluationReadStatus.PRESENT, CanaryTestFixtures.evaluation(), query.asOf(), "PRESENT")),
            claim -> Mono.just(CanaryTestFixtures.verifiedApproval(claim)),
            query -> Mono.just(ObservationReadResult.unavailable(query.asOf())),
            command -> Mono.just(CanaryTestFixtures.rollbackReceipt(command)),
            claim -> Mono.just(CanaryTestFixtures.verifiedEmergency(claim)),
            repository, CanaryTestFixtures.HASHING);
        CanaryPlan plan = service.start(CanaryTestFixtures.startCommand()).block();
        RollbackCommand command = CanaryTestFixtures.POLICY.rollbackCommand(
            plan,
            UUID.fromString("91000000-0000-0000-0000-000000000099"),
            MonitoringReason.EMERGENCY_STOP,
            CanaryTestFixtures.sha("restart-trigger"),
            CanaryTestFixtures.AS_OF.plusSeconds(90));
        repository.reserveRollback(plan, command).block();
        CanaryRollbackRecoveryWorker worker = new CanaryRollbackRecoveryWorker(repository, service);

        CanaryRollbackRecoveryWorker.RecoveryReport first = worker.recoverOnce(
            "test-worker", 10, Duration.ofMinutes(1)).block();
        CanaryRollbackRecoveryWorker.RecoveryReport second = worker.recoverOnce(
            "test-worker", 10, Duration.ofMinutes(1)).block();

        assertEquals(new CanaryRollbackRecoveryWorker.RecoveryReport(1, 1, 0), first);
        assertEquals(new CanaryRollbackRecoveryWorker.RecoveryReport(0, 0, 0), second);
        assertEquals(1, repository.journal().stream()
            .filter("ROLLBACK_COMPLETED"::equals).count());
    }
}
