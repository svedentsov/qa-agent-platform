package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Хранилище плана и неизменяемого журнала; реализации обязаны обеспечивать точный повтор. */
public interface CanaryRepository {

    Mono<CanaryPlan> appendPlan(CanaryPlan plan);

    Mono<CanaryPlan> findPlan(UUID planId);

    /** False as soon as rollback is requested, so no further call can use the candidate branch. */
    Mono<Boolean> isPlanActive(UUID planId);

    Mono<Boolean> isEmergencyStopped(ImprovementScope scope, UUID candidateId);

    Mono<ExposureReceipt> appendExposure(CanaryPlan plan, ExposureReceipt receipt);

    Mono<MonitoringRecord> appendMonitoring(CanaryPlan plan, MonitoringRecord record);

    Mono<RollbackReservation> reserveRollback(CanaryPlan plan, RollbackCommand command);

    Mono<RollbackReceipt> appendRollbackReceipt(
        CanaryPlan plan,
        RollbackReservation reservation,
        RollbackReceipt receipt
    );

    Mono<RollbackFailureRecord> appendRollbackFailure(CanaryPlan plan, RollbackFailureRecord failure);

    Mono<EmergencyStopRecord> appendEmergencyStop(EmergencyStopRecord stop);

    Flux<CanaryPlan> findActivePlans(EmergencyTarget target);

    Flux<CanaryPlan> findActivePlansForCandidate(UUID candidateId);

    Flux<RollbackCommand> claimPendingRollbacks(
        String ownerId,
        int limit,
        java.time.Duration leaseDuration
    );
}
