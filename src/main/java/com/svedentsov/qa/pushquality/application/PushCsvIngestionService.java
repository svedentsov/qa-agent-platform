package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.application.port.ingestion.PushIngestionRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageHandler;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBuilder;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow;

/**
 * Full post-start CSV validation and normalized private-row materialization.
 */
@Service
public final class PushCsvIngestionService implements PushEvaluationStageHandler {

    public static final String NORMALIZATION_VERSION =
        PushContentFingerprints.NORMALIZATION_VERSION;
    public static final String RULE_SET_VERSION = "push-deterministic-rules-v1";
    private static final int PERSIST_BATCH_SIZE = 500;
    private static final Duration CHECKPOINT_INTERVAL = Duration.ofSeconds(30);
    private static final long CHECKPOINT_INTERVAL_NANOS =
        CHECKPOINT_INTERVAL.toNanos();
    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushIngestionRepositoryPort repository;
    private final PushRecipientHasher recipientHasher;

    public PushCsvIngestionService(
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        PushIngestionRepositoryPort repository,
        PushRecipientHasher recipientHasher
    ) {
        this.artifacts = artifacts;
        this.parser = parser;
        this.repository = repository;
        this.recipientHasher = recipientHasher;
    }

    @Override
    public RunStatus stage() {
        return RunStatus.VALIDATING;
    }

    @Override
    public Mono<StageOutcome> process(ClaimedJob job) {
        if (job.runStatus() != RunStatus.VALIDATING) {
            return Mono.error(new StageFailure("INGESTION_STAGE_MISMATCH", false));
        }
        return repository.loadContext(job.projectId(), job.runId())
            .switchIfEmpty(Mono.error(new StageFailure(
                "INGESTION_CONTEXT_NOT_FOUND",
                false
            )))
            .flatMap(context -> loadSelectedContent(job, context)
                .flatMap(selected -> ingest(
                    job,
                    context,
                    selected
                )))
            .onErrorMap(PushCsvContractException.class, error ->
                new StageFailure(error.code(), false))
            .onErrorMap(
                error -> !(error instanceof StageFailure),
                error -> new StageFailure("INGESTION_STORAGE_FAILURE", true)
            );
    }

    private Mono<StageOutcome> ingest(
        ClaimedJob job,
        IngestionContext context,
        Optional<NormalizedContent> selectedContent
    ) {
        try {
            requireCheckpointWithinRun(job, context.expectedRows());
        } catch (Exception error) {
            return Mono.error(error);
        }
        AtomicBoolean correctionApplied = new AtomicBoolean(
            correctionCoveredByCheckpoint(job, context)
        );
        AtomicLong parsed = new AtomicLong();
        var input = artifacts.streamSource(
            context.projectId(),
            context.runId(),
            DefaultDataBufferFactory.sharedInstance
        );
        Flux<CsvRow> source = parser.rows(
            input,
            context.inputSchema().columnMapping()
        );
        return source
            .doOnNext(ignored -> parsed.incrementAndGet())
            .filter(row -> row.rowNumber()
                > job.checkpointRowNumber())
            .bufferTimeout(PERSIST_BATCH_SIZE, CHECKPOINT_INTERVAL)
            .concatMap(batch -> persistBatch(
                job,
                context,
                selectedContent,
                correctionApplied,
                batch
            ), 1)
            .then(Mono.defer(() -> repository.countRows(
                context.projectId(),
                context.runId()
            )))
            .flatMap(persisted -> outcome(
                context,
                correctionApplied.get(),
                parsed.get(),
                persisted
            ));
    }

    private Mono<IngestedRow> materialize(
        ClaimedJob job,
        IngestionContext context,
        Optional<NormalizedContent> selectedContent,
        AtomicBoolean correctionApplied,
        CsvRow row,
        boolean captureEvidence,
        Map<UUID, PushGoldenIsolationEvidence> evidenceByRevision
    ) {
        return Mono.defer(() -> {
            NormalizedContent content = PushCandidateInputContract.normalizedContent(row);
            UUID originRowId = forRunRow(
                context.rootRunId(),
                row.rowNumber(),
                "origin"
            );
            UUID rowId = forRunRow(
                context.runId(),
                row.rowNumber(),
                "row"
            );
            UUID revisionId = forRunRow(
                context.rootRunId(),
                row.rowNumber(),
                "content-revision"
            );
            SelectedCorrection correction = context.selectedCorrection();
            if (correction != null
                && correction.rowNumber() == row.rowNumber()) {
                String sourceUserHmac = recipientHasher.hash(
                    context.projectId(),
                    row.id()
                );
                UUID sourceRowId = forRunRow(
                    correction.parentRunId(),
                    row.rowNumber(),
                    "row"
                );
                if (!originRowId.equals(correction.originRowId())
                    || !sourceRowId.equals(correction.sourceRowId())
                    || !Objects.equals(
                        sourceUserHmac,
                        correction.userIdHmac()
                    )
                    || selectedContent.isEmpty()) {
                    throw new StageFailure(
                        "CORRECTED_RUN_SOURCE_BINDING_MISMATCH",
                        false
                    );
                }
                content = selectedContent.orElseThrow();
                revisionId = correction.contentRevisionId();
                correctionApplied.set(true);
            }
            String contentHash =
                PushContentFingerprints.normalizedContentHash(content);
            if (correction != null
                && correction.rowNumber() == row.rowNumber()
                && !contentHash.equals(correction.contentHash())) {
                throw new StageFailure(
                    "CORRECTED_RUN_CONTENT_SNAPSHOT_MISMATCH",
                    false
                );
            }
            NormalizedContent storedContent = content;
            UUID storedRevisionId = revisionId;
            if (captureEvidence) {
                var evidence = PushGoldenIsolationEvidenceBuilder.build(context.projectId(), storedContent);
                var previous = evidenceByRevision.putIfAbsent(storedRevisionId, evidence);
                if (previous != null && !previous.equals(evidence)) {
                    throw new StageFailure("INGESTION_ISOLATION_EVIDENCE_BINDING_MISMATCH", false);
                }
            }
            return artifacts.stageNormalizedRow(
                    context.projectId(),
                    context.runId(),
                    job.leaseToken(),
                    originRowId,
                    storedContent
                )
                .map(stored -> new IngestedRow(
                    rowId,
                    originRowId,
                    storedRevisionId,
                    Math.toIntExact(row.rowNumber()),
                    row.id(),
                    recipientHasher.hash(
                        context.projectId(),
                        row.id()
                    ),
                    contentHash,
                    PushContentFingerprints.insightHash(storedContent),
                    stored.locator(),
                    context.ownerId(),
                    context.startedAt(),
                    null
                ));
        });
    }

    private Mono<Optional<NormalizedContent>> loadSelectedContent(
        ClaimedJob job,
        IngestionContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        if (correction == null) {
            return Mono.just(Optional.empty());
        }
        if (correctionCoveredByCheckpoint(job, context)) {
            return verifyPersistedCorrection(context);
        }
        return artifacts.readContentRevision(
                context.projectId(),
                context.runId(),
                correction.artifactLocator()
            )
            .map(Optional::of);
    }

    private Mono<Optional<NormalizedContent>> verifyPersistedCorrection(
        IngestionContext context
    ) {
        return Mono.defer(() -> {
                Mono<Boolean> verification =
                    Objects.requireNonNull(
                        repository.verifyPersistedCorrection(context),
                        "verifyPersistedCorrection"
                    );
                return verification;
            })
            .flatMap(matches -> matches
                ? Mono.just(Optional.empty())
                : Mono.error(new StageFailure(
                "CORRECTED_RUN_CHECKPOINT_BINDING_MISMATCH",
                false
            )));
    }

    private Mono<Void> persistBatch(
        ClaimedJob job,
        IngestionContext context,
        Optional<NormalizedContent> selectedContent,
        AtomicBoolean correctionApplied,
        List<CsvRow> batch
    ) {
        if (batch.isEmpty()) {
            return Mono.empty();
        }
        return repository.requiresIsolationEvidence(context.projectId())
            .switchIfEmpty(Mono.error(new StageFailure("INGESTION_ISOLATION_CAPTURE_GATE_UNAVAILABLE", true)))
            .flatMap(captureEvidence -> {
                Map<UUID, PushGoldenIsolationEvidence> evidenceByRevision = new HashMap<>();
                return Mono.usingWhen(
                    Mono.fromSupplier(() -> new StagedBatch(job, context)),
                    staging -> Flux.fromIterable(batch)
                        .concatMap(row -> materialize(
                            job,
                            context,
                            selectedContent,
                            correctionApplied,
                            row,
                            captureEvidence,
                            evidenceByRevision
                        ).doOnNext(staging::track), 1)
                        .collectList()
                        .flatMap(rows -> {
                            var artifacts = new LeaseArtifactBatch(job, context, rows);
                            return captureEvidence
                                ? repository.persistRows(job, context, rows, artifacts, Map.copyOf(evidenceByRevision))
                                : repository.persistRows(job, context, rows, artifacts);
                        }),
                    ignored -> Mono.empty(),
                    (staging, ignored) -> staging.discard(),
                    StagedBatch::discard
                );
            });
    }

    private Mono<StageOutcome> outcome(
        IngestionContext context,
        boolean correctionApplied,
        long parsed,
        long persisted
    ) {
        if (parsed != context.expectedRows() || persisted != parsed) {
            return Mono.error(new StageFailure(
                "CSV_ROW_COUNT_CHANGED",
                false
            ));
        }
        if (context.selectedCorrection() != null && !correctionApplied) {
            return Mono.error(new StageFailure(
                "CORRECTED_RUN_TARGET_ROW_NOT_FOUND",
                false
            ));
        }
        return Mono.just(new StageOutcome(
            Math.toIntExact(parsed),
            Math.toIntExact(parsed),
            0,
            0,
            null,
            null,
            "CSV_INGESTED",
            Map.of(
                "normalizationVersion", NORMALIZATION_VERSION,
                "ruleSetVersion", RULE_SET_VERSION
            )
        ));
    }

    private static List<UUID> artifactIds(List<IngestedRow> rows) {
        return rows.stream().map(IngestedRow::originRowId).toList();
    }

    private final class StagedBatch {

        private final ClaimedJob job;
        private final IngestionContext context;
        private final List<UUID> rowIds = new ArrayList<>(PERSIST_BATCH_SIZE);

        private StagedBatch(
            ClaimedJob job,
            IngestionContext context
        ) {
            this.job = job;
            this.context = context;
        }

        private void track(IngestedRow row) {
            rowIds.add(row.originRowId());
        }

        private Mono<Void> discard() {
            if (rowIds.isEmpty()) {
                return Mono.empty();
            }
            return artifacts.deleteStagedNormalizedRows(
                context.projectId(),
                context.runId(),
                job.leaseToken(),
                List.copyOf(rowIds)
            );
        }
    }

    private final class LeaseArtifactBatch implements IngestionArtifactBatch {

        private final ClaimedJob job;
        private final IngestionContext context;
        private final List<UUID> rowIds;
        private final Set<UUID> promoted = new LinkedHashSet<>();

        private LeaseArtifactBatch(
            ClaimedJob job,
            IngestionContext context,
            List<IngestedRow> rows
        ) {
            this.job = job;
            this.context = context;
            this.rowIds = artifactIds(rows);
        }

        @Override
        public Mono<Void> promote() {
            return artifacts.promoteStagedNormalizedRows(
                    context.projectId(),
                    context.runId(),
                    job.leaseToken(),
                    rowIds
                )
                .doOnNext(promoted::addAll)
                .then();
        }

        @Override
        public Mono<Void> deletePublished(List<UUID> artifactIds) {
            return artifacts.deleteNormalizedRows(
                context.projectId(),
                context.runId(),
                artifactIds
            );
        }

        @Override
        public Mono<Void> rollback(boolean advancingCheckpoint) {
            List<UUID> cleanup = advancingCheckpoint
                ? rowIds
                : List.copyOf(promoted);
            return artifacts.deleteNormalizedRows(
                    context.projectId(),
                    context.runId(),
                    cleanup
                )
                .then(discardStaging());
        }

        @Override
        public Mono<Void> discardStaging() {
            return artifacts.deleteStagedNormalizedRows(
                context.projectId(),
                context.runId(),
                job.leaseToken(),
                rowIds
            );
        }
    }

    static boolean checkpointDue(int batchSize, long elapsedNanos) {
        return batchSize >= PERSIST_BATCH_SIZE
            || elapsedNanos >= CHECKPOINT_INTERVAL_NANOS;
    }

    private static boolean correctionCoveredByCheckpoint(
        ClaimedJob job,
        IngestionContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        return correction != null
            && job.checkpointRowNumber() >= correction.rowNumber();
    }

    private static void requireCheckpointWithinRun(
        ClaimedJob job,
        int expectedRows
    ) {
        if (job.checkpointRowNumber() > expectedRows) {
            throw new StageFailure("INGESTION_CHECKPOINT_INVALID", false);
        }
    }

}
