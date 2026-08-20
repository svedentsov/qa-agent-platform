package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityOrchestrationPort.RunSlot;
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

/** Crash-safe four-slot/two-slot evidence-run orchestrator. */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.evaluator-quality",
    name = "commands-enabled",
    havingValue = "true"
)
public final class PushEvaluatorQualityComparisonWorker {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushEvaluatorQualityComparisonWorker.class
    );
    private static final int MAX_ACTIONS_PER_POLL = 64;
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final PushEvaluatorQualityOrchestrationPort orchestration;
    private final PushDatasetTestRunService datasetRuns;
    private final Clock clock;
    private final String workerId;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushEvaluatorQualityComparisonWorker(
        PushEvaluatorQualityOrchestrationPort orchestration,
        PushDatasetTestRunService datasetRuns
    ) {
        this(
            orchestration,
            datasetRuns,
            Clock.systemUTC(),
            "push-evaluator-quality-worker-" + UUID.randomUUID()
        );
    }

    PushEvaluatorQualityComparisonWorker(
        PushEvaluatorQualityOrchestrationPort orchestration,
        PushDatasetTestRunService datasetRuns,
        Clock clock,
        String workerId
    ) {
        this.orchestration = Objects.requireNonNull(
            orchestration, "orchestration"
        );
        this.datasetRuns = Objects.requireNonNull(datasetRuns, "datasetRuns");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.workerId = Objects.requireNonNull(workerId, "workerId");
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.evaluator-quality.worker-poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.evaluator-quality.worker-initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processAvailable()
                .doOnError(error -> LOGGER.warn(
                    "Evaluator quality comparison worker poll failed", error
                ))
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false));
        });
    }

    public Mono<Void> processAvailable() {
        return drain(MAX_ACTIONS_PER_POLL);
    }

    private Mono<Void> drain(int remaining) {
        if (remaining <= 0) return Mono.empty();
        return performOne().flatMap(performed -> performed
            ? drain(remaining - 1)
            : Mono.empty());
    }

    private Mono<Boolean> performOne() {
        Instant now = clock.instant();
        return orchestration.refreshNextActiveSlot(now)
            .flatMap(slot -> orchestration.reconcileComparison(
                    slot.comparisonId(), now
                )
                .thenReturn(true))
            .switchIfEmpty(orchestration.claimNextReserved(
                    workerId, now, now.plus(LEASE)
                )
                .flatMap(slot -> launchClaimedSlot(slot).thenReturn(true)))
            .switchIfEmpty(orchestration.advanceNextComparison(now)
                .map(ignored -> true))
            .defaultIfEmpty(false);
    }

    private Mono<Void> launchClaimedSlot(RunSlot slot) {
        String launchKey = launchKey(slot.id());
        if (!PushEvaluatorQualityPolicyService.sha256Text(launchKey)
            .equals(slot.idempotencyKeyHash())) {
            return fail(slot, "SLOT_IDEMPOTENCY_HASH_MISMATCH", null);
        }
        ExactSingleEvaluatorLaunchRequest request =
            new ExactSingleEvaluatorLaunchRequest(
                slot.datasetRevisionId(),
                slot.profilePublicationId(),
                new EvaluatorVersionSelection(
                    slot.evaluatorCode(), slot.evaluatorVersionId()
                )
            );
        return datasetRuns.launchExactSingleEvaluatorForQualityWorker(
                slot.projectId(), slot.datasetId(), launchKey, request
            )
            .flatMap(run -> validateRun(slot, run)
                ? orchestration.bindRun(
                        slot.id(), slot.fencingToken(), workerId,
                        run.id(), clock.instant()
                    )
                    .flatMap(bound -> orchestration.reconcileComparison(
                        bound.comparisonId(), clock.instant()
                    ))
                : fail(slot, "SLOT_LAUNCH_LINEAGE_MISMATCH", null))
            .onErrorResume(error -> fail(
                slot, safeFailure(error), error
            ));
    }

    private Mono<Void> fail(RunSlot slot, String code, Throwable error) {
        if (error != null) {
            LOGGER.warn(
                "Evaluator quality slot launch failed slot_id={} code={}",
                slot.id(), code, error
            );
        }
        Instant now = clock.instant();
        return orchestration.failLaunch(
                slot.id(), slot.fencingToken(), workerId, code, now
            )
            .flatMap(failed -> orchestration.reconcileComparison(
                failed.comparisonId(), now
            ))
            .then();
    }

    private static boolean validateRun(RunSlot slot, TestRun run) {
        return slot.projectId().equals(run.projectId())
            && slot.datasetId().equals(run.datasetId())
            && slot.datasetRevisionId().equals(run.datasetRevisionId());
    }

    public static String launchKey(UUID slotId) {
        return "push-evaluator-quality-slot-launch-v1:" + slotId;
    }

    private static String safeFailure(Throwable error) {
        String message = error.getMessage();
        return message != null && message.matches("[A-Z][A-Z0-9_]{2,119}")
            ? message : "EVIDENCE_RUN_LAUNCH_FAILED";
    }
}
