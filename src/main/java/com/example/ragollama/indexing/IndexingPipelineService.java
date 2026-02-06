package com.example.ragollama.indexing;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.cognitive.KnowledgeGraphExtractorAgent;
import com.example.ragollama.indexing.model.KnowledgeSourceVersion;
import com.example.ragollama.ingestion.TextSplitterService;
import com.example.ragollama.ingestion.cleaning.DataCleaningService;
import com.example.ragollama.optimization.VectorStoreRepository;
import com.example.ragollama.shared.caching.VectorCacheService;
import com.example.ragollama.shared.processing.PiiRedactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final VectorStore vectorStore;
    private final TextSplitterService textSplitterService;
    private final VectorCacheService vectorCacheService;
    private final DataCleaningService dataCleaningService;
    private final PiiRedactionService piiRedactionService;
    private final VectorStoreRepository vectorStoreRepository;
    private final KnowledgeGraphExtractorAgent knowledgeGraphExtractor;
    private final GraphStorageService graphStorageService;
    private final KnowledgeVersionRepository knowledgeVersionRepository;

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
            ).flatMap(savedVersion -> {
                String cleanText = dataCleaningService.cleanDocumentText(piiRedactionService.redact(request.textContent()));

                Map<String, Object> baseMetadata = new HashMap<>(Optional.ofNullable(request.metadata()).orElse(Map.of()));
                baseMetadata.put("source", request.sourceName());
                baseMetadata.put("documentId", request.documentId());
                baseMetadata.put("version_id", savedVersion.getId());

                TextSplitterService.SplitResult splitResult = textSplitterService.splitHierarchical(new Document(cleanText, baseMetadata));

                if (splitResult.childChunks().isEmpty()) return Mono.empty();

                return Mono.fromRunnable(() -> {
                    vectorStore.add(splitResult.childChunks());
                    vectorCacheService.evictAll();
                }).then(processGraphFromParents(splitResult.parentChunks()));
            });

            return Mono.create(sink -> {
                Disposable d = indexingChain.subscribe(v -> sink.success(), sink::error, sink::success);
                activeIndexingJobs.put(request.documentId(), d);
            });
        }).doFinally(s -> activeIndexingJobs.remove(request.documentId())).then();
    }

    private Mono<Void> processGraphFromParents(List<Document> parents) {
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
                .doOnSuccess(c -> vectorCacheService.evictAll());
    }
}
