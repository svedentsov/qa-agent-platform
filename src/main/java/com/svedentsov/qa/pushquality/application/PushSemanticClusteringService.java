package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringStart;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ContentMembership;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.ContentReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.RowClusterAssignment;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticCluster;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticDuplicateAnalysis;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticDuplicateRequest;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.text.Normalizer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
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
            .then(loadInputs(job, start, progress))
            .flatMap(memberships -> memberships.isEmpty()
                ? repository.recordNotApplicable(
                    start,
                    "SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE"
                )
                : analyzeAndPersist(start, memberships))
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
                boolean hasEligibleRows = corpus.stream()
                    .anyMatch(row -> row.userIdHmac() != null);
                if (!hasEligibleRows) {
                    return Mono.empty();
                }
                return embeddings.verifyRuntime(start.profile())
                    .then(Mono.defer(() -> embedSource(
                        start,
                        context,
                        corpus,
                        tuple.getT3(),
                        tuple.getT4(),
                        progress
                    )));
            })
            .then(repository.loadContentMemberships(start))
            .flatMap(memberships -> rowCount(memberships)
                == progress.eligibleRows
                ? Mono.just(memberships)
                : Mono.error(new IllegalStateException(
                "SEMANTIC_CLUSTERING_EMBEDDING_COVERAGE_MISMATCH"
            )));
    }

    private Mono<ClusteringReceipt> analyzeAndPersist(
        ClusteringStart start,
        List<ContentMembership> memberships
    ) {
        Map<String, List<ContentMembership>> bySubject = new TreeMap<>();
        memberships.forEach(membership -> bySubject.computeIfAbsent(
            membership.subjectKeyHmac(),
            ignored -> new ArrayList<>()
        ).add(membership));
        return Flux.fromIterable(bySubject.entrySet())
            .concatMap(entry -> analyzeSubject(start, entry))
            .collectList()
            .map(analyses -> mergeSubjectAnalyses(start, analyses))
            .flatMap(analysis -> repository.complete(start, analysis));
    }

    private Mono<SubjectAnalysis> analyzeSubject(
        ClusteringStart start,
        Map.Entry<String, List<ContentMembership>> subject
    ) {
        List<ContentReference> references = subject.getValue().stream()
            .map(membership -> new ContentReference(
                membership.contentHash(),
                membership.rows()
            ))
            .toList();
        SemanticDuplicateRequest request = new SemanticDuplicateRequest(
            start.projectId(),
            start.runId(),
            start.configFingerprint(),
            start.inputFingerprint(),
            start.profile().analyzerProfile(),
            start.profile().candidatePageSize(),
            references
        );
        return analyzer.analyze(request)
            .map(analysis -> new SubjectAnalysis(
                subject.getKey(),
                analysis
            ));
    }

    private static SemanticDuplicateAnalysis mergeSubjectAnalyses(
        ClusteringStart start,
        List<SubjectAnalysis> analyses
    ) {
        if (analyses.isEmpty()) {
            throw new IllegalStateException(
                "SEMANTIC_CLUSTERING_SUBJECT_SCOPE_EMPTY"
            );
        }
        if (analyses.size() == 1) {
            return analyses.get(0).analysis();
        }
        List<SemanticCluster> clusters = new ArrayList<>();
        List<RowClusterAssignment> assignments = new ArrayList<>();
        for (SubjectAnalysis subject : analyses) {
            Map<UUID, UUID> clusterIds = new HashMap<>();
            for (SemanticCluster cluster : subject.analysis().clusters()) {
                UUID scopedId = PushStableIds.forFact(
                    start.runId(),
                    "subject-semantic-cluster:"
                        + start.configFingerprint(),
                    digest(subject.subjectKeyHmac(), cluster.clusterId().toString())
                );
                clusterIds.put(cluster.clusterId(), scopedId);
                clusters.add(new SemanticCluster(
                    scopedId,
                    cluster.clusterSize(),
                    cluster.uniqueContentCount(),
                    cluster.semanticNearDuplicate(),
                    cluster.contentHashes(),
                    cluster.rows()
                ));
            }
            subject.analysis().rowAssignments().forEach(assignment ->
                assignments.add(new RowClusterAssignment(
                    assignment.rowId(),
                    assignment.rowNumber(),
                    clusterIds.get(assignment.clusterId()),
                    assignment.clusterSize(),
                    assignment.semanticNearDuplicate()
                ))
            );
        }
        clusters.sort(Comparator.comparingInt(cluster ->
            cluster.rows().get(0).rowNumber()));
        assignments.sort(Comparator.comparingInt(
            RowClusterAssignment::rowNumber
        ));
        SemanticDuplicateAnalysis first = analyses.get(0).analysis();
        return new SemanticDuplicateAnalysis(
            first.analysisVersion(),
            first.candidateIndexVersion(),
            first.embeddingVersion(),
            first.thresholdVersion(),
            first.similarityVerificationVersion(),
            start.configFingerprint(),
            start.inputFingerprint(),
            digest(analyses.stream()
                .flatMap(subject -> java.util.stream.Stream.of(
                    subject.subjectKeyHmac(),
                    subject.analysis().neighbourRequestFingerprint()
                ))
                .toArray(String[]::new)),
            first.cosineThreshold(),
            assignments.size(),
            analyses.stream().mapToInt(value ->
                value.analysis().uniqueContentCount()).sum(),
            clusters.size(),
            Math.toIntExact(clusters.stream()
                .filter(SemanticCluster::semanticNearDuplicate)
                .count()),
            clusters.stream()
                .filter(SemanticCluster::semanticNearDuplicate)
                .mapToInt(SemanticCluster::clusterSize)
                .sum(),
            clusters.stream().mapToInt(SemanticCluster::clusterSize)
                .max().orElseThrow(),
            analyses.stream().mapToDouble(value ->
                value.analysis().effectiveVariantCount()).sum(),
            clusters,
            assignments
        );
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
                context.inputSchema().columnMapping()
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
                    if (snapshot.userIdHmac() == null) {
                        return Mono.empty();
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
            normalize(row.pushTitle()),
            normalize(row.pushText()),
            normalize(row.insightTitle()),
            normalize(row.insightDescription())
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

    private static String normalize(String value) {
        return value == null
            ? null
            : Normalizer.normalize(value, Normalizer.Form.NFC);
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

    private static String digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(bytes.length)
                    .array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not fingerprint subject-scoped clustering",
                exception
            );
        }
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

    private record SubjectAnalysis(
        String subjectKeyHmac,
        SemanticDuplicateAnalysis analysis
    ) {
    }
}
