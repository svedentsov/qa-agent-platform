package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStart;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ContentMembership;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ContentReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Production orchestration for non-generative semantic duplicate clustering.
 */
@Service
public final class PushSemanticClusteringService {

    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushEvaluationContextReader evaluations;
    private final PushSemanticClusteringRepository repository;
    private final PushSemanticClusteringProfileResolver profiles;
    private final PushSemanticEmbeddingPort embeddings;
    private final PushSemanticDuplicateAnalyzer analyzer;

    public PushSemanticClusteringService(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader evaluations,
            PushSemanticClusteringRepository repository,
            PushSemanticClusteringProfileResolver profiles,
            PushSemanticEmbeddingPort embeddings,
            PushSemanticDuplicateAnalyzer analyzer
    ) {
        this.artifacts = artifacts;
        this.parser = parser;
        this.evaluations = evaluations;
        this.repository = repository;
        this.profiles = profiles;
        this.embeddings = embeddings;
        this.analyzer = analyzer;
    }

    public Mono<ClusteringOutcome> ensureCompleted(ClaimedJob job) {
        return repository.findReceipt(job.projectId(), job.runId())
                .flatMap(receipt -> receipt.status()
                        == ClusteringStatus.RUNNING
                        ? resume(job)
                        : Mono.just(ClusteringOutcome.of(receipt)))
                .switchIfEmpty(resume(job));
    }

    private Mono<ClusteringOutcome> resume(ClaimedJob job) {
        return repository.loadProfileDocument(
                        job.projectId(),
                        job.runId()
                )
                .switchIfEmpty(Mono.error(new StageFailure(
                        "SEMANTIC_CLUSTERING_PROFILE_NOT_FOUND",
                        false
                )))
                .flatMap(document -> resolveAndRun(job, document));
    }

    private Mono<ClusteringOutcome> resolveAndRun(
            ClaimedJob job,
            ProfileDocument document
    ) {
        final Optional<RuntimeProfile> resolved;
        try {
            resolved = profiles.resolve(document);
            resolved.ifPresent(profiles::validateCanonicalAlgorithm);
        } catch (RuntimeException invalidProfile) {
            return repository.fail(
                            document,
                            null,
                            "SEMANTIC_CLUSTERING_PROFILE_INVALID",
                            0,
                            0,
                            Map.of(
                                    "SEMANTIC_CLUSTERING_PROFILE_INVALID",
                                    1L
                            )
                    )
                    .map(ClusteringOutcome::of);
        }
        if (resolved.isEmpty()) {
            return repository.recordNotConfigured(document)
                    .map(ClusteringOutcome::of);
        }
        RuntimeProfile profile = resolved.orElseThrow();
        ClusteringStart start = new ClusteringStart(
                document.projectId(),
                document.runId(),
                document.configFingerprint(),
                profile,
                document.inputFingerprint(),
                document.totalRows(),
                document.retentionDeadline()
        );
        ClusteringProgress progress = new ClusteringProgress();
        return repository.start(start)
                .then(embeddings.verifyRuntime(profile))
                .then(loadInputs(job, start, progress))
                .flatMap(memberships -> analyzeAndPersist(
                        start,
                        memberships
                ))
                .map(ClusteringOutcome::of)
                .onErrorResume(error -> repository.fail(
                                document,
                                start,
                                failureCode(error),
                                progress.eligibleRows,
                                progress.embeddedRows,
                                Map.of(failureCode(error), 1L)
                        )
                        .map(ClusteringOutcome::of));
    }

    private Mono<List<ContentMembership>> loadInputs(
            ClaimedJob job,
            ClusteringStart start,
            ClusteringProgress progress
    ) {
        return Mono.zip(
                        evaluations.loadAggregationContext(
                                        job.projectId(),
                                        job.runId()
                                )
                                .switchIfEmpty(Mono.error(
                                        new IllegalStateException(
                                                "SEMANTIC_CLUSTERING_CONTEXT_NOT_FOUND"
                                        )
                                )),
                        evaluations.loadCorpusRows(
                                job.projectId(),
                                job.runId()
                        ),
                        repository.loadEmbeddedContentHashes(start),
                        loadSelectedContent(start)
                )
                .flatMap(tuple -> {
                    EvaluationContext context = tuple.getT1();
                    List<CorpusRow> corpus = tuple.getT2();
                    if (corpus.size() != start.totalRows()
                            || context.expectedRows()
                            != start.totalRows()) {
                        return Mono.error(new IllegalStateException(
                                "SEMANTIC_CLUSTERING_CORPUS_INCOMPLETE"
                        ));
                    }
                    return embedSource(
                            start,
                            context,
                            corpus,
                            tuple.getT3(),
                            tuple.getT4(),
                            progress
                    );
                })
                .then(repository.loadContentMemberships(start))
                .flatMap(memberships -> rowCount(memberships)
                        == start.totalRows()
                        ? Mono.just(memberships)
                        : Mono.error(new IllegalStateException(
                                "SEMANTIC_CLUSTERING_EMBEDDING_COVERAGE_MISMATCH"
                        )));
    }

    private Mono<ClusteringReceipt> analyzeAndPersist(
            ClusteringStart start,
            List<ContentMembership> memberships
    ) {
        List<ContentReference> references = memberships.stream()
                .map(membership -> new ContentReference(
                        membership.contentHash(),
                        membership.rows()
                ))
                .toList();
        SemanticDuplicateRequest request =
                new SemanticDuplicateRequest(
                        start.projectId(),
                        start.runId(),
                        start.configFingerprint(),
                        start.inputFingerprint(),
                        start.profile().analyzerProfile(),
                        start.profile().candidatePageSize(),
                        references
                );
        return analyzer.analyze(request)
                .flatMap(analysis -> repository.complete(
                        start,
                        analysis
                ));
    }

    private Mono<Void> embedSource(
            ClusteringStart start,
            EvaluationContext context,
            List<CorpusRow> corpus,
            Set<String> existingHashes,
            Optional<NormalizedContent> selectedContent,
            ClusteringProgress progress
    ) {
        Map<Integer, CorpusRow> corpusByNumber = new HashMap<>();
        corpus.forEach(row -> corpusByNumber.put(
                row.rowNumber(),
                row
        ));
        EmbeddingAccumulator accumulator = new EmbeddingAccumulator(
                start,
                existingHashes,
                progress
        );
        AtomicBoolean correctionApplied = new AtomicBoolean();
        AtomicLong parsed = new AtomicLong();
        return parser.rows(
                        artifacts.streamSource(
                                start.projectId(),
                                start.runId(),
                                DefaultDataBufferFactory.sharedInstance
                        ),
                        context.columnMapping()
                )
                .materialize()
                .concatMap(signal -> {
                    if (signal.isOnError()) {
                        return Mono.error(signal.getThrowable());
                    }
                    CsvRow row = signal.get();
                    if (row == null) {
                        return Mono.empty();
                    }
                    return Mono.defer(() -> {
                        parsed.incrementAndGet();
                        NormalizedContent content = content(
                                context,
                                row,
                                selectedContent,
                                correctionApplied
                        );
                        String contentHash =
                                PushContentFingerprints
                                        .normalizedContentHash(content);
                        CorpusRow snapshot = corpusByNumber.get(
                                Math.toIntExact(row.rowNumber())
                        );
                        if (snapshot == null
                                || !snapshot.contentHash()
                                .equals(contentHash)) {
                            throw new IllegalStateException(
                                    "SEMANTIC_CLUSTERING_SOURCE_"
                                            + "SNAPSHOT_MISMATCH"
                            );
                        }
                        progress.eligibleRows++;
                        return accumulator.accept(contentHash, content);
                    });
                }, 1)
                .then(Mono.defer(accumulator::flush))
                .then(Mono.defer(() -> {
                    if (parsed.get() != start.totalRows()
                            || context.selectedCorrection() != null
                            && !correctionApplied.get()) {
                        return Mono.error(new IllegalStateException(
                                "SEMANTIC_CLUSTERING_SOURCE_COVERAGE_MISMATCH"
                        ));
                    }
                    return Mono.empty();
                }));
    }

    private NormalizedContent content(
            EvaluationContext context,
            CsvRow row,
            Optional<NormalizedContent> selectedContent,
            AtomicBoolean correctionApplied
    ) {
        NormalizedContent content = new NormalizedContent(
                Normalizer.normalize(
                        row.title(),
                        Normalizer.Form.NFC
                ),
                Normalizer.normalize(
                        row.description(),
                        Normalizer.Form.NFC
                )
        );
        SelectedCorrection correction = context.selectedCorrection();
        if (correction != null
                && correction.rowNumber() == row.rowNumber()) {
            content = selectedContent.orElseThrow(() ->
                    new IllegalStateException(
                            "SEMANTIC_CLUSTERING_CORRECTION_NOT_FOUND"
                    ));
            correctionApplied.set(true);
        }
        return content;
    }

    private Mono<Optional<NormalizedContent>> loadSelectedContent(
            ClusteringStart start
    ) {
        return evaluations.loadAggregationContext(
                        start.projectId(),
                        start.runId()
                )
                .flatMap(context -> {
                    SelectedCorrection correction =
                            context.selectedCorrection();
                    if (correction == null) {
                        return Mono.just(Optional.empty());
                    }
                    return artifacts.readContentRevision(
                                    start.projectId(),
                                    start.runId(),
                                    correction.encryptedArtifactLocator()
                            )
                            .map(Optional::of);
                });
    }

    private final class EmbeddingAccumulator {

        private final ClusteringStart start;
        private final Set<String> persistedHashes;
        private final Map<String, Integer> pendingRowCounts;
        private final List<EmbeddingInput> pending;
        private final ClusteringProgress progress;

        private EmbeddingAccumulator(
                ClusteringStart start,
                Set<String> existingHashes,
                ClusteringProgress progress
        ) {
            this.start = start;
            this.persistedHashes = new HashSet<>(existingHashes);
            this.pendingRowCounts = new HashMap<>();
            this.pending = new ArrayList<>(
                    start.profile().embeddingBatchSize()
            );
            this.progress = progress;
        }

        private Mono<Void> accept(
                String contentHash,
                NormalizedContent content
        ) {
            if (persistedHashes.contains(contentHash)) {
                progress.embeddedRows++;
                return Mono.empty();
            }
            Integer pendingRows = pendingRowCounts.get(contentHash);
            if (pendingRows != null) {
                pendingRowCounts.put(contentHash, pendingRows + 1);
                return Mono.empty();
            }
            pendingRowCounts.put(contentHash, 1);
            pending.add(new EmbeddingInput(
                    contentHash,
                    projection(content)
            ));
            if (pending.size()
                    == start.profile().embeddingBatchSize()) {
                return flush();
            }
            return Mono.empty();
        }

        private Mono<Void> flush() {
            if (pending.isEmpty()) {
                return Mono.empty();
            }
            List<EmbeddingInput> batch = List.copyOf(pending);
            int persistedRows = batch.stream()
                    .mapToInt(input -> pendingRowCounts.get(
                            input.contentHash()
                    ))
                    .sum();
            return Mono.fromCallable(() -> embeddings.embed(
                            start.profile(),
                            batch
                    ))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(generated -> repository.persistEmbeddings(
                            start,
                            generated
                    ))
                    .then(Mono.fromRunnable(() -> {
                        batch.forEach(input -> persistedHashes.add(
                                input.contentHash()
                        ));
                        pendingRowCounts.clear();
                        pending.clear();
                        progress.embeddedRows += persistedRows;
                    }));
        }
    }

    private static String projection(NormalizedContent content) {
        return "title: "
                + content.title()
                + "\ndescription: "
                + content.description();
    }

    private static int rowCount(
            List<ContentMembership> memberships
    ) {
        return memberships.stream()
                .mapToInt(value -> value.rows().size())
                .sum();
    }

    private static String failureCode(Throwable error) {
        String message = error.getMessage();
        if (message != null
                && message.matches("[A-Z][A-Z0-9_]{0,79}")) {
            return message;
        }
        return "SEMANTIC_CLUSTERING_FAILED";
    }

    private static final class ClusteringProgress {

        private int eligibleRows;
        private int embeddedRows;
    }
}
