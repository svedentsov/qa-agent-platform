package com.svedentsov.qa.indexing;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent;
import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.ingestion.TextSplitterService;
import com.svedentsov.qa.ingestion.cleaning.DataCleaningService;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.fast.FastRagFactIndexService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndexingPipelineService {

    private static final int VECTOR_STORE_BATCH_SIZE = 8;
    private static final Duration DEFAULT_GRAPH_ENRICHMENT_TIMEOUT = Duration.ofSeconds(30);
    private static final String GRAPH_ENRICHMENT_METRIC = "indexing.graph.enrichment";

    private final VectorStore vectorStore;
    private final TextSplitterService textSplitterService;
    private final VectorCacheService vectorCacheService;
    private final DataCleaningService dataCleaningService;
    private final PiiRedactionService piiRedactionService;
    private final VectorStoreRepository vectorStoreRepository;
    private final KnowledgeGraphExtractorAgent knowledgeGraphExtractor;
    private final GraphStorageService graphStorageService;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final FastRagFactIndexService fastRagFactIndexService;
    private final MeterRegistry meterRegistry;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    @Value("${app.expansion.graph.enabled:true}")
    private boolean graphExpansionEnabled;

    @Value("${app.expansion.graph.enrichment-timeout:30s}")
    private Duration graphEnrichmentTimeout = DEFAULT_GRAPH_ENRICHMENT_TIMEOUT;

    private final Map<String, Disposable> activeIndexingJobs = new ConcurrentHashMap<>();
    private final Map<String, Disposable> activeGraphEnrichmentJobs = new ConcurrentHashMap<>();

    @PostConstruct
    void validateGraphEnrichmentTimeout() {
        if (graphEnrichmentTimeout == null
                || graphEnrichmentTimeout.isZero()
                || graphEnrichmentTimeout.isNegative()) {
            throw new IllegalStateException("app.expansion.graph.enrichment-timeout must be positive");
        }
    }

    @Transactional
    public Mono<Void> process(IndexingRequest request) {
        return Mono.defer(() -> {
            cancelIndexing(request.documentId());
            TrackedJob indexingJob = new TrackedJob();
            Mono<Void> indexingChain = knowledgeVersionRepository.save(
                    KnowledgeSourceVersion.builder()
                            .documentId(request.documentId())
                            .sourceName(request.sourceName())
                            .sourceMetadata(request.metadata())
                            .build()
            ).flatMap(savedVersion -> removeExistingChunks(request.documentId()).then(Mono.defer(() -> {
                String cleanText = dataCleaningService.cleanDocumentText(piiRedactionService.redact(request.textContent()));

                Map<String, Object> baseMetadata = new HashMap<>(Optional.ofNullable(request.metadata()).orElse(Map.of()));
                baseMetadata.put("source", request.sourceName());
                baseMetadata.put("documentId", request.documentId());
                // Source Registry callers provide an immutable UUID lineage. Do not overwrite it
                // with this pipeline's internal integer audit version. Legacy callers retain the
                // old behavior through putIfAbsent.
                baseMetadata.putIfAbsent("version_id", savedVersion.getId());
                baseMetadata.putIfAbsent("source_version", baseMetadata.get("version_id"));
                baseMetadata.put("index_version_id", savedVersion.getId());
                baseMetadata.put("index_status", "INDEXED");

                TextSplitterService.SplitResult splitResult = textSplitterService.splitHierarchical(new Document(cleanText, baseMetadata));

                if (splitResult.childChunks().isEmpty()) return Mono.empty();

                return Mono.fromRunnable(() -> {
                            addToVectorStoreInBatches(splitResult.childChunks());
                            vectorCacheService.evictAll();
                        })
                        .then(Mono.defer(() -> fastRagFactIndexService.replaceFacts(
                                request,
                                baseMetadata.get("version_id"),
                                cleanText,
                                baseMetadata
                        )))
                        .then(Mono.defer(() -> startGraphEnrichment(
                                request.documentId(),
                                splitResult.parentChunks(),
                                indexingJob
                        )));
            })));

            return runTrackedJob(
                    activeIndexingJobs,
                    request.documentId(),
                    indexingJob,
                    indexingChain
            );
        }).then();
    }

    private Mono<Long> removeExistingChunks(String documentId) {
        return vectorStoreRepository.deleteByDocumentIds(List.of(documentId))
                .doOnNext(deleted -> {
                    if (deleted > 0) {
                        log.info("Removed {} existing chunks for documentId={} before reindexing", deleted, documentId);
                        vectorCacheService.evictAll();
                    }
                });
    }

    private void addToVectorStoreInBatches(List<Document> chunks) {
        log.info("Indexing {} child chunks in batches of {}", chunks.size(), VECTOR_STORE_BATCH_SIZE);

        for (int from = 0; from < chunks.size(); from += VECTOR_STORE_BATCH_SIZE) {
            int to = Math.min(from + VECTOR_STORE_BATCH_SIZE, chunks.size());
            vectorStore.add(chunks.subList(from, to));
        }
    }

    private Mono<Void> processGraphFromParents(String documentId, List<Document> parents) {
        return Flux.fromIterable(parents)
                .concatMap(parent -> {
                    log.debug(
                            "Extracting optional graph from parent chunk: documentId={}, chunkId={}",
                            documentId,
                            parent.getMetadata().get("chunkId")
                    );
                    return authorizeInherited(() -> knowledgeGraphExtractor.execute(
                                    new AgentContext(Map.of("text_content", parent.getText()))))
                            .flatMap(this::saveExtractedGraph);
                })
                .then();
    }

    private <T> Mono<T> authorizeInherited(Supplier<Mono<T>> sideEffect) {
        return backgroundAuthorizationService.currentLease()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(optionalSnapshot -> optionalSnapshot
                        .map(snapshot -> backgroundAuthorizationService.authorizeSideEffect(
                                snapshot,
                                sideEffect))
                        .orElseGet(() -> Mono.defer(sideEffect)));
    }

    private Mono<Void> startGraphEnrichment(
            String documentId,
            List<Document> parents,
            TrackedJob indexingJob
    ) {
        if (!graphExpansionEnabled || parents == null || parents.isEmpty()) {
            if (!graphExpansionEnabled) {
                log.debug(
                        "Skipping optional graph enrichment because app.expansion.graph.enabled=false: documentId={}",
                        documentId
                );
            }
            return Mono.empty();
        }
        if (activeIndexingJobs.get(documentId) != indexingJob) {
            log.debug("Skipping stale optional graph enrichment: documentId={}", documentId);
            return Mono.empty();
        }

        AtomicBoolean outcomeRecorded = new AtomicBoolean();
        TrackedJob graphJob = new TrackedJob(() -> recordGraphCancellation(
                documentId,
                parents.size(),
                outcomeRecorded
        ));
        replaceTrackedJob(activeGraphEnrichmentJobs, documentId, graphJob);

        // Re-check after registration. A concurrent cancel/reindex may have removed the core job
        // between the first ownership check and the graph map update.
        if (activeIndexingJobs.get(documentId) != indexingJob) {
            cancelTrackedJob(activeGraphEnrichmentJobs, documentId, graphJob);
            return Mono.empty();
        }

        Mono<Void> graphChain = processGraphFromParents(documentId, parents)
                .timeout(graphEnrichmentTimeout)
                .doOnSuccess(ignored -> recordGraphOutcome(outcomeRecorded, "success"))
                .onErrorResume(TimeoutException.class, error -> {
                    if (recordGraphOutcome(outcomeRecorded, "timeout")) {
                        log.warn(
                                "Optional graph enrichment timed out; mandatory index remains available: documentId={}, parentChunks={}, timeout={}, errorType={}",
                                documentId,
                                parents.size(),
                                graphEnrichmentTimeout,
                                error.getClass().getSimpleName()
                        );
                    }
                    return Mono.empty();
                })
                .onErrorResume(error -> {
                    if (recordGraphOutcome(outcomeRecorded, "failed")) {
                        log.warn(
                                "Optional graph enrichment failed; mandatory index remains available: documentId={}, parentChunks={}, errorType={}",
                                documentId,
                                parents.size(),
                                safeErrorType(error)
                        );
                    }
                    return Mono.empty();
                })
                .doFinally(signalType -> {
                    if (signalType == SignalType.CANCEL) {
                        recordGraphCancellation(documentId, parents.size(), outcomeRecorded);
                    }
                    activeGraphEnrichmentJobs.remove(documentId, graphJob);
                });

        return backgroundAuthorizationService.currentLease()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(optionalSnapshot -> Mono.fromRunnable(() -> {
                    if (activeIndexingJobs.get(documentId) != indexingJob) {
                        cancelTrackedJob(activeGraphEnrichmentJobs, documentId, graphJob);
                        return;
                    }
                    Mono<Void> supervisedGraph = optionalSnapshot
                            .map(snapshot -> authorizedGraphChain(snapshot, graphChain))
                            .orElse(graphChain);
                    var handleId = backgroundTaskSupervisor.launch(
                            "indexing-graph-enrichment:" + documentId,
                            supervisedGraph.subscribeOn(Schedulers.boundedElastic())
                    );
                    graphJob.setDelegate(() -> backgroundTaskSupervisor.cancel(handleId));
                }));
    }

    private Mono<Void> authorizedGraphChain(
            BackgroundAuthorizationLease snapshot,
            Mono<Void> graphChain
    ) {
        return backgroundAuthorizationService.authorizeStreamingSideEffect(
                        snapshot,
                        () -> graphChain)
                .then();
    }

    private Mono<Void> saveExtractedGraph(AgentResult result) {
        KnowledgeGraphExtractorAgent.KnowledgeGraph graph = (KnowledgeGraphExtractorAgent.KnowledgeGraph) result.details().get("knowledgeGraph");
        if (graph == null) return Mono.empty();

        return Flux.fromIterable(Optional.ofNullable(graph.nodes()).orElse(List.of()))
                .concatMap(n -> graphStorageService.createNode(new GraphNode(n.id(), n.label(), n.properties())))
                .then(Flux.fromIterable(Optional.ofNullable(graph.relationships()).orElse(List.of()))
                        .concatMap(r -> graphStorageService.createRelationship(
                                new GraphNode(r.source(), "Unknown", Map.of("entityId", r.source())),
                                new GraphNode(r.target(), "Unknown", Map.of("entityId", r.target())),
                                r.type()))
                        .then());
    }

    public void cancelIndexing(String documentId) {
        cancelTrackedJob(activeIndexingJobs, documentId);
        cancelTrackedJob(activeGraphEnrichmentJobs, documentId);
    }

    public Mono<List<String>> findDocumentIdsByMetadata(String key, String value) {
        return vectorStoreRepository.findDocumentIdsByMetadata(key, value).collectList();
    }

    public Mono<Long> delete(List<String> documentIds) {
        documentIds.forEach(this::cancelIndexing);
        return vectorStoreRepository.deleteByDocumentIds(documentIds)
                .flatMap(deleted -> fastRagFactIndexService.deleteByDocumentIds(documentIds).thenReturn(deleted))
                .doOnSuccess(c -> vectorCacheService.evictAll());
    }

    private Mono<Void> runTrackedJob(
            Map<String, Disposable> jobs,
            String documentId,
            TrackedJob trackedJob,
            Mono<Void> job
    ) {
        return Mono.defer(() -> {
            replaceTrackedJob(jobs, documentId, trackedJob);
            return job
                    .doOnSubscribe(subscription -> trackedJob.setDelegate(subscription::cancel))
                    .doFinally(signalType -> jobs.remove(documentId, trackedJob))
                    .doOnCancel(() -> cancelTrackedJob(jobs, documentId, trackedJob));
        });
    }

    private void replaceTrackedJob(
            Map<String, Disposable> jobs,
            String documentId,
            TrackedJob replacement
    ) {
        Disposable previous = jobs.put(documentId, replacement);
        if (previous != null && previous != replacement) {
            previous.dispose();
        }
    }

    private void cancelTrackedJob(Map<String, Disposable> jobs, String documentId) {
        Optional.ofNullable(jobs.remove(documentId)).ifPresent(Disposable::dispose);
    }

    private void cancelTrackedJob(
            Map<String, Disposable> jobs,
            String documentId,
            Disposable expected
    ) {
        if (jobs.remove(documentId, expected)) {
            expected.dispose();
        }
    }

    private boolean recordGraphOutcome(AtomicBoolean recorded, String outcome) {
        if (recorded.compareAndSet(false, true)) {
            meterRegistry.counter(GRAPH_ENRICHMENT_METRIC, "outcome", outcome).increment();
            return true;
        }
        return false;
    }

    private void recordGraphCancellation(
            String documentId,
            int parentCount,
            AtomicBoolean outcomeRecorded
    ) {
        if (recordGraphOutcome(outcomeRecorded, "cancelled")) {
            log.warn(
                    "Optional graph enrichment cancelled: documentId={}, parentChunks={}",
                    documentId,
                    parentCount
            );
        }
    }

    private String safeErrorType(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current == null ? "UnknownError" : current.getClass().getSimpleName();
    }

    private static final class TrackedJob implements Disposable {

        private final AtomicReference<Disposable> delegate = new AtomicReference<>();
        private final AtomicBoolean disposed = new AtomicBoolean();
        private final Runnable cancellationCallback;

        private TrackedJob() {
            this(() -> { });
        }

        private TrackedJob(Runnable cancellationCallback) {
            this.cancellationCallback = cancellationCallback;
        }

        void setDelegate(Disposable value) {
            if (!delegate.compareAndSet(null, value)) {
                value.dispose();
                throw new IllegalStateException("Tracked job delegate was already assigned");
            }
            if (disposed.get()) {
                Disposable current = delegate.getAndSet(null);
                if (current != null) {
                    current.dispose();
                }
            }
        }

        @Override
        public void dispose() {
            if (disposed.compareAndSet(false, true)) {
                cancellationCallback.run();
            }
            Disposable current = delegate.getAndSet(null);
            if (current != null) {
                current.dispose();
            }
        }

        @Override
        public boolean isDisposed() {
            return disposed.get();
        }
    }
}
