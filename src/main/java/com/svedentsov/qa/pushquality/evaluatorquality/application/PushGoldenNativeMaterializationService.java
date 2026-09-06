package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * The same platform materialization/authority checks, driven by the exact native run instead of an external operator.
 */
@Service
public final class PushGoldenNativeMaterializationService {
    private final PushGoldenNativeAdmissionPort admissions;
    private final PushGoldenReviewWavePort waves;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenInferenceSettingsPort settings;
    private final PushGoldenDatasetReleasePort releases;
    private final PushGoldenDatasetReleaseService materializations;
    private final PushGoldenNativeWorkerPort workers;
    private final TransactionalOperator transactions;

    public PushGoldenNativeMaterializationService(PushGoldenNativeAdmissionPort admissions, PushGoldenReviewWavePort waves,
                                                  PushGoldenDatasetAnnotationPort annotations, PushGoldenInferenceSettingsPort settings, PushGoldenDatasetReleasePort releases,
                                                  PushGoldenDatasetReleaseService materializations, PushGoldenNativeWorkerPort workers, ReactiveTransactionManager manager) {
        this.admissions = admissions;
        this.waves = waves;
        this.annotations = annotations;
        this.settings = settings;
        this.releases = releases;
        this.materializations = materializations;
        this.workers = workers;
        this.transactions = TransactionalOperator.create(manager);
    }

    public Mono<Void> materialize(PushGoldenNativeWorkerPort.Work work, UUID waveId) {
        var lease = work.lease();
        return transactions.transactional(waves.inspect(lease, waveId).flatMap(progress -> {
            if (!"ANNOTATED".equals(progress.state()))
                return Mono.error(failure("GOLDEN_NATIVE_MATERIALIZATION_NOT_ANNOTATED"));
            return annotations.findWave(lease.projectId(), work.goldenDatasetId(), waveId)
                .filter(wave -> "READY".equals(wave.status())).flatMap(wave -> materializeReady(work, waveId));
        }).then());
    }

    /**
     * Adopt immutable READY evidence, not the former executor or its checkpoint files. Empty means a new annotation wave is needed.
     */
    public Mono<Boolean> resumePrepared(PushGoldenNativeWorkerPort.Work work) {
        if (work.waveId() != null) return Mono.empty();
        var lease = work.lease();
        return admissions.pending(lease, work.goldenDatasetId()).filter(pending -> pending.target().checkpoint() != null
                && pending.target().checkpoint().readyWaveId() != null)
            .flatMap(pending -> transactions.transactional(workers.renewAndProject(work, Duration.ofSeconds(90))
                .then(Mono.zip(annotations.findCurrentWave(lease.projectId(), work.goldenDatasetId()),
                    releases.findContext(lease.projectId(), work.goldenDatasetId())))
                .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_READY_CHECKPOINT_MISSING")))
                .flatMap(parts -> {
                    var wave = parts.getT1();
                    var context = parts.getT2();
                    if (!wave.id().equals(pending.target().checkpoint().readyWaveId()) || !"READY".equals(wave.status())
                        || !"READY_TO_PUBLISH".equals(context.status()) || (context.candidateId() == null
                        && context.aggregateRevision() != pending.target().revision()))
                        return Mono.error(failure("GOLDEN_NATIVE_READY_CHECKPOINT_CHANGED"));
                    return materializeReady(work, wave.id()).thenReturn(true);
                })));
    }

    private Mono<Void> materializeReady(PushGoldenNativeWorkerPort.Work work, UUID waveId) {
        var lease = work.lease();
        return admissions.find(lease.projectId(), lease.runId())
            .flatMap(admission -> Mono.zip(releases.findContext(lease.projectId(), work.goldenDatasetId()),
                    settings.require(lease, work.goldenDatasetId(), "CURATOR"))
                .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_MATERIALIZATION_SCOPE_MISSING")))
                .flatMap(parts -> {
                    var context = parts.getT1();
                    String key = PushEvaluatorQualityPolicyService.sha256Text("native-materialization:" + lease.runId() + ":" + waveId);
                    UUID expectedCandidate = PushStableIds.forFact(context.goldenDatasetId(), "golden-dataset-release-candidate", key);
                    UUID receiptId = PushStableIds.forFact(waveId, "native-materialization-receipt", key);
                    if (context.candidateId() != null) {
                        if (!expectedCandidate.equals(context.candidateId()) || !receiptId.equals(context.releaseExecutionReceiptId()))
                            return Mono.error(failure("GOLDEN_NATIVE_MATERIALIZATION_IDENTITY_DRIFT"));
                        return workers.projectMaterialization(work, expectedCandidate);
                    }
                    var identity = new PushActor(admission.initiatedBy().toString(),
                        Optional.of("native-golden-worker"), PushActor.TrustLevel.SERVER_FIXED);
                    var execution = new PushGoldenAiExecution(receiptId, parts.getT2().principalGrantId(),
                        "native-golden-materialization:" + waveId, context.readinessHash(), "RUNTIME_VERIFIED");
                    return releases.listReleaseSources(lease.projectId(), work.goldenDatasetId())
                        .sort(Comparator.comparingInt(PushGoldenDatasetReleasePort.ReleaseSource::ordinal)
                            .thenComparing(PushGoldenDatasetReleasePort.ReleaseSource::id)).collectList()
                        .flatMap(sources -> materializations.materialize(identity, context, sources, context.aggregateRevision(), execution, key, lease.runId()))
                        .flatMap(candidate -> workers.projectMaterialization(work, candidate.candidateId()));
                })).then();
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, code);
    }
}
