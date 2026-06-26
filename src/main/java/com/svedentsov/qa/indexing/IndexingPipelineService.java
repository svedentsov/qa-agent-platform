package com.svedentsov.qa.indexing;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent;
import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import com.svedentsov.qa.ingestion.TextSplitterService;
import com.svedentsov.qa.ingestion.cleaning.DataCleaningService;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.fast.FastRagFactIndexService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndexingPipelineService {

    private static final int VECTOR_STORE_BATCH_SIZE = 8;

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

    @Value("${app.expansion.graph.enabled:true}")
    private boolean graphExpansionEnabled;

    private final Map<String, Disposable> activeIndexingJobs = new ConcurrentHashMap<>();

    @Transactional
    public Mono<Void> process(IndexingRequest request) {
        cancelIndexing(request.documentId());

        return Mono.defer(() -> {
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
                baseMetadata.put("version_id", savedVersion.getId());
                baseMetadata.put("source_version", savedVersion.getId());
                baseMetadata.put("index_status", "INDEXED");

                TextSplitterService.SplitResult splitResult = textSplitterService.splitHierarchical(new Document(cleanText, baseMetadata));

                if (splitResult.childChunks().isEmpty()) return Mono.empty();

                return Mono.fromRunnable(() -> {
                            addToVectorStoreInBatches(splitResult.childChunks());
                            vectorCacheService.evictAll();
                        })
                        .then(fastRagFactIndexService.replaceFacts(request, savedVersion.getId(), cleanText, baseMetadata))
                        .then(processGraphFromParents(splitResult.parentChunks()));
            })));

            return Mono.create(sink -> {
                Disposable d = indexingChain.subscribe(v -> sink.success(), sink::error, sink::success);
                activeIndexingJobs.put(request.documentId(), d);
            });
        }).doFinally(s -> activeIndexingJobs.remove(request.documentId())).then();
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

    private Mono<Void> processGraphFromParents(List<Document> parents) {
        if (!graphExpansionEnabled) {
            log.debug("Skipping graph extraction for {} parent chunks because app.expansion.graph.enabled=false", parents.size());
            return Mono.empty();
        }
        return Flux.fromIterable(parents)
                .flatMap(parent -> {
                    log.debug("Extracting graph from parent chunk {}", parent.getMetadata().get("chunkId"));
                    return knowledgeGraphExtractor.execute(new AgentContext(Map.of("text_content", parent.getText())))
                            .flatMap(this::saveExtractedGraph)
                            .onErrorResume(e -> Mono.empty());
                }, 1)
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
        Optional.ofNullable(activeIndexingJobs.remove(documentId)).ifPresent(Disposable::dispose);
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
}
