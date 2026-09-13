package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Pending dataset admission becomes one committed wave, independently of the admission HTTP connection.
 */
@Service
public final class PushGoldenNativeWaveBootstrap {
    private final PushGoldenNativeAdmissionPort admissions;
    private final PushGoldenNativeSourceCandidatePort sourceCandidates;
    private final PushGoldenNativeWorkerPort workers;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenDatasetAnnotationService lifecycle;
    private final PushGoldenInferenceSettingsPort settings;
    private final PushGoldenReviewWavePort waves;
    private final TransactionalOperator transactions;

    public PushGoldenNativeWaveBootstrap(PushGoldenNativeAdmissionPort admissions, PushGoldenNativeSourceCandidatePort sourceCandidates, PushGoldenNativeWorkerPort workers,
                                         PushGoldenDatasetAnnotationPort annotations, PushGoldenDatasetAnnotationService lifecycle,
                                         PushGoldenInferenceSettingsPort settings, PushGoldenReviewWavePort waves, ReactiveTransactionManager manager) {
        this.admissions = admissions;
        this.sourceCandidates = sourceCandidates;
        this.workers = workers;
        this.annotations = annotations;
        this.lifecycle = lifecycle;
        this.settings = settings;
        this.waves = waves;
        this.transactions = TransactionalOperator.create(manager);
    }

    public Mono<UUID> initialize(PushGoldenNativeWorkerPort.Work work) {
        if (work.waveId() != null) return Mono.just(work.waveId());
        var lease = work.lease();
        return transactions.transactional(workers.renewAndProject(work, Duration.ofSeconds(90))
            .then(admissions.pending(lease, work.goldenDatasetId())).flatMap(pending -> {
                if (pending.waveId() != null) return Mono.just(pending.waveId());
                return Mono.zip(annotations.findContext(lease.projectId(), work.goldenDatasetId()),
                    settings.require(lease, work.goldenDatasetId(), "CURATOR")).flatMap(parts -> {
                    var context = parts.getT1();
                    if (!context.status().equals("CORPUS_FROZEN") || context.aggregateRevision() != pending.target().revision())
                        return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "GOLDEN_NATIVE_ADMITTED_DATASET_CHANGED"));
                    String key = PushEvaluatorQualityPolicyService.sha256Text("native-initial-wave:" + lease.runId() + ":" + context.id());
                    UUID waveId = PushStableIds.forFact(context.id(), "golden-dataset-wave", key);
                    UUID actor = pending.admission().initiatedBy();
                    var identity = new PushActor(actor.toString(), Optional.of("native-golden-worker"),
                        PushActor.TrustLevel.SERVER_FIXED);
                    var execution = new PushGoldenAiExecution(PushStableIds.forFact(waveId, "native-wave-receipt", key),
                        parts.getT2().principalGrantId(), "native-golden-wave:" + waveId, pending.target().sourceHash(), "RUNTIME_VERIFIED");
                    int target = context.requiredTarget();
                    return annotations.listEligibleSources(
                            lease.projectId(), context.id()
                        )
                        .take(target)
                        .collectList()
                        .flatMap(available -> {
                            int missing = target - available.size();
                            Mono<Void> preparation = missing == 0
                                ? Mono.empty()
                                : sourceCandidates.prepare(
                                lease, context.id(), waveId, missing, actor
                            ).then();
                            return preparation.then(annotations.findContext(
                                lease.projectId(), context.id()
                            ));
                        })
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            PushQualityFailure.FailureKind.CONFLICT,
                            "GOLDEN_NATIVE_SOURCE_PREPARATION_CONTEXT_MISSING"
                        )))
                        .flatMap(refreshed -> annotations.listEligibleSources(
                                lease.projectId(), refreshed.id()
                            )
                            .take(target)
                            .count()
                            .flatMap(available -> {
                                if (available < target) {
                                    return Mono.error(new PushQualityFailure(
                                        PushQualityFailure.FailureKind.CONFLICT,
                                        "GOLDEN_INDEPENDENT_SOURCE_EXHAUSTED"
                                    ));
                                }
                                return lifecycle.prepareWave(
                                    identity, refreshed, refreshed.aggregateRevision(),
                                    target, waveId, key, key, lease.runId(), execution
                                ).flatMap(wave -> waves.begin(lease,
                                    new PushGoldenReviewWavePort.Configuration(
                                        wave.id(), refreshed.id(), actor,
                                        pending.admission().policy().packetSize(),
                                        pending.admission().policy().maximumAttempts()
                                    )
                                ).then(admissions.attachWave(
                                    lease, refreshed.id(), wave.id()
                                )).thenReturn(wave.id()));
                            }));
                });
            }));
    }

    /**
     * After readiness, only unused independent source can enlarge the sample. No regeneration, rereview or weakened gate.
     */
    public Mono<Void> advance(PushGoldenNativeWorkerPort.Work work, UUID assessedWaveId) {
        var lease = work.lease();
        return transactions.transactional(workers.renewAndProject(work, Duration.ofSeconds(90))
            .then(admissions.find(lease.projectId(), lease.runId())).flatMap(admission ->
                Mono.zip(annotations.findContext(lease.projectId(), work.goldenDatasetId()),
                        annotations.findWave(lease.projectId(), work.goldenDatasetId(), assessedWaveId))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "GOLDEN_NATIVE_ADVANCE_SCOPE_MISSING")))
                    .flatMap(parts -> {
                        var context = parts.getT1();
                        var prior = parts.getT2();
                        if (!prior.status().equals("INSUFFICIENT_EVIDENCE") || context.currentWaveNumber() > prior.waveNumber())
                            return Mono.empty();
                        if (context.labeledCount() + PushGoldenDatasetAnnotationPort.TARGET_INCREMENT > context.maximumTarget())
                            return admissions.recordReadinessExhaustion(lease, context.id(), prior.id(), "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED");
                        String key = PushEvaluatorQualityPolicyService.sha256Text("native-next-wave:" + lease.runId() + ":" + prior.id());
                        UUID waveId = PushStableIds.forFact(context.id(), "golden-dataset-wave", key);
                        return annotations.listEligibleSources(lease.projectId(), context.id())
                            .take(PushGoldenDatasetAnnotationPort.TARGET_INCREMENT).collectList()
                            .flatMap(available -> {
                                int missing = PushGoldenDatasetAnnotationPort.TARGET_INCREMENT - available.size();
                                Mono<Void> preparation = missing == 0 ? Mono.empty()
                                    : sourceCandidates.prepare(lease, context.id(), waveId, missing, admission.initiatedBy()).then();
                                return preparation.then(annotations.findContext(lease.projectId(), context.id()))
                                    .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,
                                        "GOLDEN_NATIVE_ADVANCE_CONTEXT_MISSING")))
                                    .flatMap(refreshed -> annotations.listEligibleSources(lease.projectId(), refreshed.id())
                                        .take(PushGoldenDatasetAnnotationPort.TARGET_INCREMENT).count().flatMap(remaining -> {
                                            if (remaining < PushGoldenDatasetAnnotationPort.TARGET_INCREMENT)
                                                return admissions.recordReadinessExhaustion(lease, refreshed.id(), prior.id(), "GOLDEN_INDEPENDENT_SOURCE_EXHAUSTED");
                                            var identity = new PushActor(admission.initiatedBy().toString(),
                                                Optional.of("native-golden-worker"), PushActor.TrustLevel.SERVER_FIXED);
                                            return settings.require(lease, refreshed.id(), "CURATOR").flatMap(curator -> {
                                                var execution = new PushGoldenAiExecution(PushStableIds.forFact(waveId, "native-wave-receipt", key),
                                                    curator.principalGrantId(), "native-golden-wave:" + waveId, prior.selectionHash(), "RUNTIME_VERIFIED");
                                                return lifecycle.prepareWave(identity, refreshed, refreshed.aggregateRevision(), PushGoldenDatasetAnnotationPort.TARGET_INCREMENT,
                                                    waveId, key, key, lease.runId(), execution).flatMap(wave -> waves.begin(lease,
                                                    new PushGoldenReviewWavePort.Configuration(wave.id(), refreshed.id(), admission.initiatedBy(),
                                                        admission.policy().packetSize(), admission.policy().maximumAttempts()))).then();
                                            });
                                        }));
                            });
                    })).then());
    }
}
