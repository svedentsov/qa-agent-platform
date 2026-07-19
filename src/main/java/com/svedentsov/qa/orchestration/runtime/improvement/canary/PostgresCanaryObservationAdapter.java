package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryOperationalRecords.*;

/** Builds monitoring data only from completed calls recorded by the route boundary. */
@Component
final class PostgresCanaryObservationAdapter implements CanaryObservationPort {

    private final CanaryRepository repository;
    private final CanaryRouteOutcomeStore outcomeStore;
    private final CanaryHashing hashing;
    private final OrchestrationTimeSource timeSource;

    PostgresCanaryObservationAdapter(
            CanaryRepository repository,
            CanaryRouteOutcomeStore outcomeStore,
            CanaryHashing hashing
    ) {
        this(repository, outcomeStore, hashing, new SystemOrchestrationTimeSource());
    }

    @Autowired
    PostgresCanaryObservationAdapter(
            CanaryRepository repository,
            CanaryRouteOutcomeStore outcomeStore,
            CanaryHashing hashing,
            OrchestrationTimeSource timeSource
    ) {
        this.repository = repository;
        this.outcomeStore = outcomeStore;
        this.hashing = hashing;
        this.timeSource = timeSource;
    }

    @Override
    public Mono<ObservationReadResult> read(ObservationQuery query) {
        if (query == null || !hashing.observationQueryHash(query).equals(query.queryHash())) {
            return Mono.just(ObservationReadResult.unavailable(query == null ? timeSource.now() : query.asOf()));
        }
        return repository.findPlan(query.planId())
                .filter(plan -> plan.planHash().equals(query.planHash()))
                .flatMap(plan -> outcomeStore.findWindow(plan.planId(), query.asOf())
                        .filter(outcome -> !outcome.startedAt().isBefore(plan.cohort().startsAt()))
                        .filter(outcome -> !outcome.completedAt().isAfter(plan.cohort().endsAt()))
                        .filter(outcome -> !outcome.completedAt().isAfter(query.asOf()))
                        .collectList()
                        .map(outcomes -> result(query, plan, outcomes)))
                .switchIfEmpty(Mono.just(ObservationReadResult.missing(query.asOf())));
    }

    private ObservationReadResult result(
            ObservationQuery query,
            CanaryPlan plan,
            List<RouteOutcome> outcomes
    ) {
        if (outcomes.isEmpty()) {
            return ObservationReadResult.missing(query.asOf());
        }
        List<RouteOutcome> control = arm(outcomes, RouteArm.CONTROL);
        List<RouteOutcome> canary = arm(outcomes, RouteArm.CANARY);
        Instant observedUntil = outcomes.stream()
                .map(RouteOutcome::completedAt)
                .max(Instant::compareTo)
                .orElse(plan.cohort().startsAt());
        if (!observedUntil.isAfter(plan.cohort().startsAt())) {
            return ObservationReadResult.missing(query.asOf());
        }
        String sourceHash = hashing.encode(outcomes).documentHash();
        String windowRef = "route-window:" + query.asOf().toEpochMilli();
        UUID observationId = UUID.nameUUIDFromBytes((plan.planId() + ":" + query.queryHash()
                + ":" + sourceHash).getBytes(StandardCharsets.UTF_8));
        CanaryObservation draft = new CanaryObservation(
                observationId,
                plan.planId(),
                windowRef,
                "metrics://canary-route/" + plan.planId() + "/" + query.queryHash() + "/" + sourceHash,
                sourceHash,
                control.size(),
                canary.size(),
                errorRate(control),
                errorRate(canary),
                averageLatency(control),
                averageLatency(canary),
                averageQuality(canary) - averageQuality(control),
                (int) canary.stream().filter(RouteOutcome::criticalIncident).count(),
                plan.cohort().startsAt(),
                observedUntil,
                ZERO_SHA256
        );
        CanaryObservation observation = new CanaryObservation(
                draft.observationId(), draft.planId(), draft.windowRef(), draft.sourceRef(),
                draft.sourceHash(), draft.controlSamples(), draft.canarySamples(),
                draft.controlErrorRateBasisPoints(), draft.canaryErrorRateBasisPoints(),
                draft.controlLatencyMillis(), draft.canaryLatencyMillis(),
                draft.qualityDeltaBasisPoints(), draft.criticalIncidentCount(),
                draft.observedFrom(), draft.observedUntil(), hashing.observationHash(draft));
        return new ObservationReadResult(ObservationReadStatus.PRESENT, observation, query.asOf(), "PRESENT");
    }

    private List<RouteOutcome> arm(List<RouteOutcome> outcomes, RouteArm arm) {
        return outcomes.stream().filter(value -> value.arm() == arm).toList();
    }

    private int errorRate(List<RouteOutcome> outcomes) {
        if (outcomes.isEmpty()) {
            return 0;
        }
        long errors = outcomes.stream().filter(value -> !value.successful()).count();
        return (int) Math.min(10_000L, errors * 10_000L / outcomes.size());
    }

    private long averageLatency(List<RouteOutcome> outcomes) {
        if (outcomes.isEmpty()) {
            return 0L;
        }
        return outcomes.stream().mapToLong(RouteOutcome::latencyMillis).sum() / outcomes.size();
    }

    private int averageQuality(List<RouteOutcome> outcomes) {
        if (outcomes.isEmpty()) {
            return 0;
        }
        return (int) (outcomes.stream().mapToLong(RouteOutcome::qualityBasisPoints).sum()
                / outcomes.size());
    }
}
