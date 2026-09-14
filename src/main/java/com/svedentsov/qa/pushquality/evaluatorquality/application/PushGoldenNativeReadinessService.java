package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/**
 * Server-only readiness, with the same statistical and PostgreSQL source-fidelity gates as the platform API.
 */
@Service
public final class PushGoldenNativeReadinessService {
    private final PushGoldenReviewWavePort waves;
    private final PushGoldenInferenceSettingsPort settings;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenDatasetAnnotationService assessments;
    private final PushGoldenSourceIntentFidelityService sourceIntentFidelity;
    private final TransactionalOperator transactions;

    public PushGoldenNativeReadinessService(PushGoldenReviewWavePort waves, PushGoldenInferenceSettingsPort settings,
                                            PushGoldenDatasetAnnotationPort annotations, PushGoldenDatasetAnnotationService assessments, ReactiveTransactionManager manager) {
        this.waves = waves;
        this.settings = settings;
        this.annotations = annotations;
        this.assessments = assessments;
        this.sourceIntentFidelity = PushGoldenSourceIntentFidelityService.from(manager);
        this.transactions = TransactionalOperator.create(manager);
    }

    public Mono<Void> assess(Lease lease, UUID waveId) {
        return transactions.transactional(waves.inspect(lease, waveId).flatMap(progress -> {
            if (!progress.state().equals("ANNOTATED")) return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT, "GOLDEN_NATIVE_ANNOTATION_NOT_COMPLETE"));
            var configuration = progress.configuration();
            return Mono.zip(annotations.findContext(lease.projectId(), configuration.goldenDatasetId()),
                    annotations.findWave(lease.projectId(), configuration.goldenDatasetId(), waveId),
                    settings.require(lease, configuration.goldenDatasetId(), "CURATOR"),
                    annotations.listObservations(lease.projectId(), configuration.goldenDatasetId()).collectList())
                .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "GOLDEN_NATIVE_READINESS_SCOPE_MISSING")))
                .flatMap(parts -> {
                    var context = parts.getT1();
                    var wave = parts.getT2();
                    if (wave.sourcePurpose() != PushGoldenDatasetAnnotationPort.SourcePurpose.INDEPENDENT_SOURCE)
                        return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,
                            "GOLDEN_NATIVE_REGRESSION_FINALIZATION_REQUIRED"));
                    var fidelityScope = new PushGoldenSourceIntentFidelity.Scope(lease.projectId(), lease.programId(),
                        context.id(), context.evaluatorCode(), wave.id());
                    return sourceIntentFidelity.require(fidelityScope).then(Mono.defer(() -> {
                        // A commit followed by process loss must not reassess against changed aggregate revisions.
                        if (wave.status().equals("READY") || wave.status().equals("INSUFFICIENT_EVIDENCE"))
                            return Mono.empty();
                        String key = PushEvaluatorQualityPolicyService.sha256Text("native-golden-readiness:" + lease.runId() + ":" + waveId);
                        var actor = configuration.initiatedBy();
                        var identity = new PushActor(actor.toString(), Optional.of("native-golden-worker"),
                            PushActor.TrustLevel.SERVER_FIXED);
                        var execution = new PushGoldenAiExecution(PushStableIds.forFact(waveId, "native-readiness-receipt", key),
                            parts.getT3().principalGrantId(), "native-golden-readiness:" + waveId, wave.selectionHash(), "RUNTIME_VERIFIED");
                        // CPU bootstrap does not run on the database/event-loop thread. Only DB work is inside this bounded transaction.
                        return Mono.defer(() -> assessments.assess(identity, context, wave, parts.getT4(), context.aggregateRevision(),
                            wave.aggregateRevision(), key, lease.runId(), execution)).subscribeOn(Schedulers.boundedElastic()).then();
                    }));
                });
        }));
    }
}
