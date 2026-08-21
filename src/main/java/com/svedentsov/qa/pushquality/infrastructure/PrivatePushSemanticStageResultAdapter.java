package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort.ArtifactDeleteClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort.ArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.SemanticArtifactCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorTaskOutput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Sole agent-write adapter. It stores an encrypted typed output and bounded
 * immutable metadata; it has no dependency on the finding-write port.
 */
@Component
public final class PrivatePushSemanticStageResultAdapter
    implements PushSemanticStageResultPort {

    private static final Duration ARTIFACT_WRITE_LEASE =
        Duration.ofMinutes(2);

    private final PushSemanticBatchMetadataPort metadata;
    private final PushSemanticPrivateArtifactPort artifacts;
    private final PushSemanticArtifactLifecyclePort lifecycle;
    private final PushSemanticPrivatePayloadCodec codec;
    private final PushEvaluatorProgressProjectionPort progress;
    private final Clock clock;

    @Autowired
    public PrivatePushSemanticStageResultAdapter(
        PushSemanticBatchMetadataPort metadata,
        PushSemanticPrivateArtifactPort artifacts,
        PushSemanticArtifactLifecyclePort lifecycle,
        PushSemanticPrivatePayloadCodec codec,
        PushEvaluatorProgressProjectionPort progress
    ) {
        this(
            metadata,
            artifacts,
            lifecycle,
            codec,
            progress,
            Clock.systemUTC()
        );
    }

    PrivatePushSemanticStageResultAdapter(
        PushSemanticBatchMetadataPort metadata,
        PushSemanticPrivateArtifactPort artifacts,
        PushSemanticArtifactLifecyclePort lifecycle,
        PushSemanticPrivatePayloadCodec codec
    ) {
        this(
            metadata,
            artifacts,
            lifecycle,
            codec,
            PushEvaluatorProgressProjectionPort.noOp(),
            Clock.systemUTC()
        );
    }

    PrivatePushSemanticStageResultAdapter(
        PushSemanticBatchMetadataPort metadata,
        PushSemanticPrivateArtifactPort artifacts,
        PushSemanticArtifactLifecyclePort lifecycle,
        PushSemanticPrivatePayloadCodec codec,
        PushEvaluatorProgressProjectionPort progress,
        Clock clock
    ) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.progress = Objects.requireNonNull(progress, "progress");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<StageResultWriteResult> putIfAbsent(
        ValidatedSemanticStageResultWrite write
    ) {
        Objects.requireNonNull(write, "write");
        UUID artifactId = PushStableIds.forFact(
            write.stageResultId(),
            "push-semantic-stage-result-artifact-v1",
            write.outputFingerprint()
        );
        SemanticArtifactCoordinate coordinate =
            new SemanticArtifactCoordinate(
                write.access().projectId(),
                write.access().runId(),
                write.access().semanticBatchId(),
                write.access().taskType(),
                SemanticArtifactKind.STAGE_RESULT,
                artifactId,
                write.stageAttemptId(),
                write.access().retentionDeadline()
            );
        byte[] payload = codec.encodeOutput(write.output());
        return metadata.findBatch(
                write.access().projectId(),
                write.access().semanticBatchId()
            )
            .switchIfEmpty(Mono.error(new IllegalArgumentException(
                "semantic batch is unavailable"
            )))
            .flatMap(batch -> {
                PushSemanticAccessBinding.requireExact(
                    write.access(),
                    batch,
                    clock.instant()
                );
                if (write.createdAt().isBefore(batch.createdAt())) {
                    return Mono.error(new IllegalArgumentException(
                        "semantic stage result predates its batch"
                    ));
                }
                return lifecycle.reserve(
                    coordinate,
                    write.stageResultId(),
                    ARTIFACT_WRITE_LEASE
                );
            })
            .flatMap(reservation -> reservation.replay()
                ? replay(write)
                : storeAndCommit(
                reservation,
                write,
                artifactId,
                payload
            ))
            .flatMap(result -> project(write).thenReturn(result))
            .doFinally(ignored -> Arrays.fill(payload, (byte) 0));
    }

    private Mono<Void> project(ValidatedSemanticStageResultWrite write) {
        if (!(write.output()
            instanceof ConfigurableEvaluatorTaskOutput output)
            || write.access().evaluationSubjectType()
            != PushSemanticBatchAccess.EvaluationSubjectType.ROW_REVISION) {
            return Mono.empty();
        }
        return progress.project(
            write.access().projectId(),
            write.access().runId(),
            write.access().evaluationSubjectId(),
            output
        );
    }

    private Mono<StageResultWriteResult> replay(
        ValidatedSemanticStageResultWrite write
    ) {
        return metadata.findStageResult(
                write.access().projectId(),
                write.stageResultId()
            )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "available semantic artifact has no result metadata"
            )))
            .flatMap(stored -> stored.semanticBatchId().equals(
                write.access().semanticBatchId()
            )
                && stored.outputFingerprint().equals(
                write.outputFingerprint()
            )
                ? Mono.just(new StageResultWriteResult(
                stored.stageResultId(),
                stored.outputFingerprint(),
                true
            ))
                : Mono.error(new IllegalStateException(
                "semantic stage-result replay binding mismatch"
            )));
    }

    private Mono<StageResultWriteResult> storeAndCommit(
        ArtifactReservation reservation,
        ValidatedSemanticStageResultWrite write,
        UUID artifactId,
        byte[] payload
    ) {
        AtomicReference<StoredSemanticArtifact> storedReference =
            new AtomicReference<>();
        return artifacts.store(reservation.coordinate(), payload)
            .doOnNext(storedReference::set)
            .flatMap(stored -> lifecycle.commitStageResult(
                reservation,
                new PersistedSemanticStageResult(
                    write.access().projectId(),
                    write.access().runId(),
                    write.access().semanticBatchId(),
                    write.stageResultId(),
                    write.semanticExecutionId(),
                    write.stageAttemptId(),
                    write.access().taskType(),
                    write.access().configFingerprint(),
                    write.access().versions()
                        .outputSchemaVersion(),
                    write.outputFingerprint(),
                    write.resultCount(),
                    artifactId,
                    stored,
                    write.createdAt()
                )
            ))
            .map(result -> new StageResultWriteResult(
                result.stageResultId(),
                result.outputFingerprint(),
                result.replay()
            ))
            .onErrorResume(failure -> compensate(
                reservation,
                Optional.ofNullable(storedReference.get()),
                failure
            ).then(Mono.error(failure)));
    }

    private Mono<Void> compensate(
        ArtifactReservation reservation,
        Optional<StoredSemanticArtifact> stored,
        Throwable originalFailure
    ) {
        return lifecycle.claimCompensation(reservation, stored)
            .flatMap(claim -> deleteCompensation(claim)
                .flatMap(completed -> completed
                    ? Mono.empty()
                    : Mono.error(new IllegalStateException(
                    "semantic result compensation fence was lost"
                ))))
            .onErrorResume(compensationFailure -> {
                originalFailure.addSuppressed(compensationFailure);
                return Mono.empty();
            })
            .then();
    }

    private Mono<Boolean> deleteCompensation(ArtifactDeleteClaim claim) {
        return artifacts.deleteRetained(
                claim.coordinate(),
                new SemanticArtifactCleanupConfirmation(
                    claim.coordinate().artifactId(),
                    claim.deleteToken(),
                    claim.databaseObservedAt()
                )
            )
            .then(lifecycle.completeDeleteClaim(claim));
    }
}
