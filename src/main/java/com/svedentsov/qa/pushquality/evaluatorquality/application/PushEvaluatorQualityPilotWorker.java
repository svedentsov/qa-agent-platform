package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .TestRun;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.Pilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.PilotSlot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Crash-safe exact replay and deterministic aggregation for annotation pilots. */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.evaluator-quality",
    name = "commands-enabled",
    havingValue = "true"
)
public final class PushEvaluatorQualityPilotWorker {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushEvaluatorQualityPilotWorker.class
    );
    private static final int MAX_ACTIONS_PER_POLL = 32;
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final PushEvaluatorQualityPilotPort pilots;
    private final PushEvaluatorQualityPilotService service;
    private final PushDatasetTestRunService datasetRuns;
    private final Clock clock;
    private final String workerId;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushEvaluatorQualityPilotWorker(
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityPilotService service,
        PushDatasetTestRunService datasetRuns
    ) {
        this(
            pilots, service, datasetRuns, Clock.systemUTC(),
            "push-evaluator-quality-pilot-worker-" + UUID.randomUUID()
        );
    }

    PushEvaluatorQualityPilotWorker(
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityPilotService service,
        PushDatasetTestRunService datasetRuns,
        Clock clock,
        String workerId
    ) {
        this.pilots = Objects.requireNonNull(pilots, "pilots");
        this.service = Objects.requireNonNull(service, "service");
        this.datasetRuns = Objects.requireNonNull(datasetRuns, "datasetRuns");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.workerId = Objects.requireNonNull(workerId, "workerId");
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.evaluator-quality.pilot-worker-poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.evaluator-quality.pilot-worker-initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processAvailable()
                .doOnError(error -> LOGGER.warn(
                    "Evaluator quality annotation pilot poll failed", error
                ))
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false));
        });
    }

    public Mono<Void> processAvailable() {
        return drain(MAX_ACTIONS_PER_POLL);
    }

    Mono<Boolean> performOne() {
        Instant now = clock.instant();
        return pilots.refreshNextActiveSlot(now).map(ignored -> true)
            .switchIfEmpty(pilots.claimNextReserved(workerId, now, LEASE)
                .flatMap(slot -> launch(slot).thenReturn(true)))
            .switchIfEmpty(pilots.findNextAggregating()
                .flatMap(pilot -> aggregate(pilot).thenReturn(true)))
            .defaultIfEmpty(false);
    }

    private Mono<Void> drain(int remaining) {
        if (remaining <= 0) return Mono.empty();
        return performOne().flatMap(performed -> performed
            ? drain(remaining - 1) : Mono.empty());
    }

    private Mono<Void> launch(PilotSlot slot) {
        String key = launchKey(slot.id());
        if (!PushEvaluatorQualityPolicyService.sha256Text(key)
            .equals(slot.idempotencyKeyHash())) {
            return failLaunch(slot, "PILOT_SLOT_IDEMPOTENCY_HASH_MISMATCH", null);
        }
        return datasetRuns.launchExactSingleEvaluatorForQualityWorker(
                slot.projectId(), slot.datasetId(), key,
                new ExactSingleEvaluatorLaunchRequest(
                    slot.datasetRevisionId(), slot.profilePublicationId(),
                    new EvaluatorVersionSelection(
                        slot.evaluatorCode(), slot.version().versionId()
                    )
                )
            )
            .flatMap(run -> validate(slot, run)
                ? pilots.bindRun(
                    slot.id(), slot.fencingToken(), workerId, run.id(),
                    clock.instant()
                ).then()
                : failLaunch(slot, "PILOT_SLOT_LAUNCH_LINEAGE_MISMATCH", null))
            .onErrorResume(error -> failLaunch(
                slot, safe(error, "PILOT_RUN_LAUNCH_FAILED"), error
            ));
    }

    private Mono<Void> aggregate(Pilot pilot) {
        return service.aggregate(pilot, workerId).then()
            .onErrorResume(error -> {
                String code = error instanceof PushEvaluatorQualityPilotService
                    .PilotAggregationFailure typed
                    ? typed.code() : safe(error, "PILOT_AGGREGATION_FAILED");
                LOGGER.warn(
                    "Annotation pilot aggregation failed pilot_id={} code={}",
                    pilot.id(), code, error
                );
                return pilots.failAggregation(
                    pilot.id(), pilot.aggregateRevision(), code, workerId,
                    clock.instant()
                ).then();
            });
    }

    private Mono<Void> failLaunch(
        PilotSlot slot,
        String code,
        Throwable error
    ) {
        if (error != null) {
            LOGGER.warn(
                "Annotation pilot slot launch failed slot_id={} code={}",
                slot.id(), code, error
            );
        }
        return pilots.failLaunch(
            slot.id(), slot.fencingToken(), workerId, code, clock.instant()
        ).then();
    }

    private static boolean validate(PilotSlot slot, TestRun run) {
        return slot.projectId().equals(run.projectId())
            && slot.datasetId().equals(run.datasetId())
            && slot.datasetRevisionId().equals(run.datasetRevisionId());
    }

    public static String launchKey(UUID slotId) {
        return "push-evaluator-quality-pilot-slot-launch-v1:" + slotId;
    }

    private static String safe(Throwable error, String fallback) {
        String message = error.getMessage();
        return message != null && message.matches("[A-Z][A-Z0-9_]{1,119}")
            ? message : fallback;
    }
}
