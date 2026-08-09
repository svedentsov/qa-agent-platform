package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .SemanticBatchStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactDeleteClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Creates server-authored, task-scoped private semantic batches and issues
 * opaque access capabilities only after durable metadata is present.
 */
@Service
public final class PushSemanticBatchService {

    private static final Duration MAX_RETENTION = Duration.ofDays(7);
    private static final Duration ARTIFACT_WRITE_LEASE =
            Duration.ofMinutes(2);

    private final PushSemanticBatchMetadataPort metadata;
    private final PushSemanticPrivateArtifactPort artifacts;
    private final PushSemanticArtifactLifecyclePort lifecycle;
    private final PushSemanticPrivatePayloadCodec codec;
    private final PushSemanticBatchSanitizer sanitizer;
    private final Clock clock;

    @Autowired
    public PushSemanticBatchService(
            PushSemanticBatchMetadataPort metadata,
            PushSemanticPrivateArtifactPort artifacts,
            PushSemanticArtifactLifecyclePort lifecycle,
            PushSemanticPrivatePayloadCodec codec,
            PushSemanticBatchSanitizer sanitizer
    ) {
        this(
                metadata,
                artifacts,
                lifecycle,
                codec,
                sanitizer,
                Clock.systemUTC()
        );
    }

    PushSemanticBatchService(
            PushSemanticBatchMetadataPort metadata,
            PushSemanticPrivateArtifactPort artifacts,
            PushSemanticArtifactLifecyclePort lifecycle,
            PushSemanticPrivatePayloadCodec codec,
            PushSemanticBatchSanitizer sanitizer,
            Clock clock
    ) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.sanitizer = Objects.requireNonNull(sanitizer, "sanitizer");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PushSemanticBatchAccess> createBatch(
            CreateSemanticBatchCommand command
    ) {
        Objects.requireNonNull(command, "command");
        Instant now = microsecond(clock.instant());
        Instant retentionDeadline = microsecond(
                command.retentionDeadline()
        );
        command.validateAt(now, retentionDeadline);
        SemanticTaskInput input = sanitizer.requireSafe(command.taskInput());
        if (!PushSemanticBatchSanitizer.VERSION.equals(
                command.versions().sanitizerVersion()
        )) {
            return Mono.error(new IllegalArgumentException(
                    "semantic sanitizer version is not pinned"
            ));
        }
        String inputFingerprint =
                PushSemanticTaskInputFingerprint.digest(input);
        UUID batchId = PushStableIds.forFact(
                command.evaluationSubjectId(),
                "push-semantic-private-batch-v1",
                command.evaluationSubjectType().name()
                        + ":" + command.runId()
                        + ":" + input.taskType().name()
                        + ":" + inputFingerprint
                        + ":" + command.configFingerprint()
        );
        UUID artifactId = PushStableIds.forFact(
                batchId,
                "push-semantic-private-artifact-v1",
                "input"
        );
        List<ExpectedReference> references = references(input);
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                command.projectId(),
                command.runId(),
                command.evaluationSubjectType(),
                command.evaluationSubjectId(),
                batchId,
                artifactId,
                input.taskType(),
                command.configFingerprint(),
                inputFingerprint,
                command.versions(),
                retentionDeadline,
                references
        );
        byte[] payload = codec.encodeInput(input);
        SemanticArtifactCoordinate coordinate =
                inputCoordinate(access);
        return lifecycle.reserve(
                        coordinate,
                        batchId,
                        ARTIFACT_WRITE_LEASE
                )
                .flatMap(reservation -> reservation.replay()
                        ? replayBatch(access)
                        : storeAndCommitBatch(
                                reservation,
                                access,
                                payload,
                                now
                        ))
                .doFinally(ignored -> Arrays.fill(payload, (byte) 0));
    }

    private Mono<PushSemanticBatchAccess> replayBatch(
            PushSemanticBatchAccess expected
    ) {
        return metadata.findBatch(
                        expected.projectId(),
                        expected.semanticBatchId()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "available semantic artifact has no batch metadata"
                )))
                .map(this::access)
                .flatMap(stored -> stored.semanticBatchId().equals(
                        expected.semanticBatchId()
                )
                        && stored.batchFingerprint().equals(
                        expected.batchFingerprint()
                )
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException(
                        "semantic batch replay binding mismatch"
                )));
    }

    private Mono<PushSemanticBatchAccess> storeAndCommitBatch(
            ArtifactReservation reservation,
            PushSemanticBatchAccess access,
            byte[] payload,
            Instant createdAt
    ) {
        AtomicReference<StoredSemanticArtifact> storedReference =
                new AtomicReference<>();
        return artifacts.store(reservation.coordinate(), payload)
                .doOnNext(storedReference::set)
                .flatMap(stored -> lifecycle.commitBatch(
                        reservation,
                        new PersistedSemanticBatch(
                                access.projectId(),
                                access.runId(),
                                access.evaluationSubjectType(),
                                access.evaluationSubjectId(),
                                access.semanticBatchId(),
                                access.artifactId(),
                                access.taskType(),
                                access.configFingerprint(),
                                access.taskInputFingerprint(),
                                access.batchFingerprint(),
                                access.versions(),
                                access.expectedReferences(),
                                stored,
                                SemanticBatchStatus.READY,
                                access.retentionDeadline(),
                                createdAt
                        )
                ))
                .flatMap(result -> result.semanticBatchId().equals(
                        access.semanticBatchId()
                )
                        && result.batchFingerprint().equals(
                        access.batchFingerprint()
                )
                        ? Mono.just(access)
                        : Mono.error(new IllegalStateException(
                        "semantic batch idempotency mismatch"
                )))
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
                                "semantic artifact compensation fence was lost"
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

    public Mono<PushSemanticBatchAccess> loadBatchAccess(
            UUID projectId,
            UUID semanticBatchId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(semanticBatchId, "semanticBatchId");
        return metadata.findBatch(projectId, semanticBatchId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "semantic batch is unavailable"
                )))
                .map(this::access);
    }

    public ValidatedSemanticStageResultWrite validateStageResult(
            PushSemanticBatchAccess access,
            UUID semanticExecutionId,
            UUID stageAttemptId,
            PushSemanticTaskOutput output
    ) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(output, "output");
        int resultCount = validateReferences(access, output);
        String outputFingerprint =
                PushSemanticOutputFingerprint.digest(output);
        UUID resultId = PushStableIds.forFact(
                access.semanticBatchId(),
                "push-semantic-stage-result-v1",
                Objects.requireNonNull(
                        semanticExecutionId,
                        "semanticExecutionId"
                ) + ":" + Objects.requireNonNull(
                        stageAttemptId,
                        "stageAttemptId"
                ) + ":" + outputFingerprint
        );
        return new ValidatedSemanticStageResultWrite(
                resultId,
                access,
                semanticExecutionId,
                stageAttemptId,
                output,
                outputFingerprint,
                resultCount,
                microsecond(clock.instant())
        );
    }

    public static SemanticArtifactCoordinate inputCoordinate(
            PushSemanticBatchAccess access
    ) {
        return new SemanticArtifactCoordinate(
                access.projectId(),
                access.runId(),
                access.semanticBatchId(),
                access.taskType(),
                SemanticArtifactKind.BATCH_INPUT,
                access.artifactId(),
                null,
                access.retentionDeadline()
        );
    }

    private PushSemanticBatchAccess access(
            PersistedSemanticBatch batch
    ) {
        if (batch.status() != SemanticBatchStatus.READY
                || !clock.instant().isBefore(batch.retentionDeadline())) {
            throw new IllegalArgumentException(
                    "semantic batch is not readable"
            );
        }
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                batch.projectId(),
                batch.runId(),
                batch.evaluationSubjectType(),
                batch.evaluationSubjectId(),
                batch.semanticBatchId(),
                batch.artifactId(),
                batch.taskType(),
                batch.configFingerprint(),
                batch.taskInputFingerprint(),
                batch.versions(),
                batch.retentionDeadline(),
                batch.expectedReferences()
        );
        if (!access.batchFingerprint().equals(batch.batchFingerprint())) {
            throw new IllegalStateException(
                    "semantic batch metadata fingerprint mismatch"
            );
        }
        return access;
    }

    private static List<ExpectedReference> references(
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case ConfigurableEvaluatorTaskInput evaluator ->
                    evaluator.items().stream()
                            .map(item -> new ExpectedReference(
                                    item.itemRef(),
                                    item.contentHash(),
                                    null
                            ))
                            .toList();
            case FindingVerifyTaskInput verification -> List.of(
                    new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    )
            );
            case RemediationTaskInput remediation -> List.of(
                    new ExpectedReference(
                            remediation.item().itemRef(),
                            remediation.item().contentHash(),
                            remediation.validatedFinding().candidateRef()
                    )
            );
        };
    }

    private static int validateReferences(
            PushSemanticBatchAccess access,
            PushSemanticTaskOutput output
    ) {
        if (output.taskType() != access.taskType()
                || !output.schemaVersion().equals(
                access.versions().outputSchemaVersion()
        )) {
            throw new IllegalArgumentException(
                    "semantic stage output contract mismatch"
            );
        }
        Set<ExpectedReference> expected =
                new LinkedHashSet<>(access.expectedReferences());
        Set<ExpectedReference> actual = switch (output) {
            case ClaimExtractOutput claim -> claim.results().stream()
                    .map(result -> new ExpectedReference(
                            result.itemRef(),
                            result.contentHash(),
                            null
                    ))
                    .collect(java.util.stream.Collectors.toCollection(
                            LinkedHashSet::new
                    ));
            case LanguageRelationOutput language ->
                    language.results().stream()
                            .map(result -> new ExpectedReference(
                                    result.itemRef(),
                                    result.contentHash(),
                                    null
                            ))
                            .collect(
                                    java.util.stream.Collectors.toCollection(
                                            LinkedHashSet::new
                                    )
                            );
            case ToneSafetyOutput tone -> tone.results().stream()
                    .map(result -> new ExpectedReference(
                            result.itemRef(),
                            result.contentHash(),
                            null
                    ))
                    .collect(java.util.stream.Collectors.toCollection(
                            LinkedHashSet::new
                    ));
            case ConfigurableEvaluatorOutput evaluator ->
                    evaluator.results().stream()
                            .map(result -> new ExpectedReference(
                                    result.itemRef(),
                                    result.contentHash(),
                                    null
                            ))
                            .collect(
                                    java.util.stream.Collectors.toCollection(
                                            LinkedHashSet::new
                                    )
                            );
            case FindingVerifyOutput verification -> Set.of(
                    new ExpectedReference(
                            access.expectedReferences().getFirst().itemRef(),
                            access.expectedReferences().getFirst()
                                    .contentHash(),
                            verification.candidateRef()
                    )
            );
            case RemediationPlanOutput remediation ->
                    remediation.results().stream()
                            .map(result -> new ExpectedReference(
                                    access.expectedReferences()
                                            .getFirst().itemRef(),
                                    access.expectedReferences()
                                            .getFirst().contentHash(),
                                    result.candidateRef()
                            ))
                            .collect(
                                    java.util.stream.Collectors.toCollection(
                                            LinkedHashSet::new
                                    )
                            );
        };
        int rawCount = resultCount(output);
        if (actual.size() != rawCount
                || rawCount != expected.size()
                || !actual.equals(expected)) {
            throw new IllegalArgumentException(
                    "semantic stage output reference coverage is invalid"
            );
        }
        return rawCount;
    }

    private static int resultCount(PushSemanticTaskOutput output) {
        return switch (output) {
            case ClaimExtractOutput claim -> claim.results().size();
            case LanguageRelationOutput language -> language.results().size();
            case ToneSafetyOutput tone -> tone.results().size();
            case ConfigurableEvaluatorOutput evaluator ->
                    evaluator.results().size();
            case FindingVerifyOutput ignored -> 1;
            case RemediationPlanOutput remediation ->
                    remediation.results().size();
        };
    }

    private static Instant microsecond(Instant value) {
        return value.truncatedTo(ChronoUnit.MICROS);
    }

    public record CreateSemanticBatchCommand(
            UUID projectId,
            UUID runId,
            EvaluationSubjectType evaluationSubjectType,
            UUID evaluationSubjectId,
            SemanticTaskInput taskInput,
            String configFingerprint,
            PushSemanticBatchVersions versions,
            Instant retentionDeadline
    ) {

        public CreateSemanticBatchCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    evaluationSubjectType,
                    "evaluationSubjectType"
            );
            Objects.requireNonNull(
                    evaluationSubjectId,
                    "evaluationSubjectId"
            );
            if (evaluationSubjectType == EvaluationSubjectType.BATCH_RUN
                    && !runId.equals(evaluationSubjectId)) {
                throw new IllegalArgumentException(
                        "batch-run subject must equal run"
                );
            }
            Objects.requireNonNull(taskInput, "taskInput");
            if (configFingerprint == null
                    || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "configFingerprint must be a lowercase SHA-256 hash"
                );
            }
            Objects.requireNonNull(versions, "versions");
            Objects.requireNonNull(
                    retentionDeadline,
                    "retentionDeadline"
            );
        }

        private void validateAt(
                Instant now,
                Instant canonicalRetentionDeadline
        ) {
            if (!canonicalRetentionDeadline.isAfter(now)
                    || canonicalRetentionDeadline.isAfter(
                    now.plus(MAX_RETENTION)
            )) {
                throw new IllegalArgumentException(
                        "semantic batch retention is outside the bound"
                );
            }
        }
    }
}
