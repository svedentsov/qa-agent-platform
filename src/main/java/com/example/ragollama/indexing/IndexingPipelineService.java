package com.example.ragollama.indexing;

import com.example.ragollama.agent.AgentContext;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    @Value("${spring.ai.ollama.embedding.options.model-version:1.0.0}")
    private String embeddingModelVersion;

    @Transactional
    public Mono<Void> process(IndexingRequest request) {
        return knowledgeVersionRepository.save(
                KnowledgeSourceVersion.builder()
                        .documentId(request.documentId())
                        .sourceName(request.sourceName())
                        .sourceMetadata(request.metadata())
                        .build()
        ).flatMap(savedVersion -> {
            String redacted = piiRedactionService.redact(request.textContent());
            String cleanText = dataCleaningService.cleanDocumentText(redacted);

            Map<String, Object> baseMetadata = new HashMap<>();
            Optional.ofNullable(request.metadata()).ifPresent(baseMetadata::putAll);
            baseMetadata.put("source", request.sourceName());
            baseMetadata.put("documentId", request.documentId());
            baseMetadata.put("version_id", savedVersion.getId());

            List<Document> chunks = textSplitterService.split(new Document(cleanText, baseMetadata));
            if (chunks.isEmpty()) return Mono.empty();

            return Mono.fromRunnable(() -> {
                vectorStore.add(chunks);
                vectorCacheService.evictAll();
            }).then(processGraphExtraction(chunks));
        }).then();
    }

    private Mono<Void> processGraphExtraction(List<Document> chunks) {
        return Flux.fromIterable(chunks)
                .flatMap(chunk -> knowledgeGraphExtractor.execute(new AgentContext(Map.of("text_content", chunk.getText()))), 1)
                .flatMap(result -> {
                    KnowledgeGraphExtractorAgent.KnowledgeGraph graph = (KnowledgeGraphExtractorAgent.KnowledgeGraph) result.details().get("knowledgeGraph");
                    if (graph == null) return Mono.empty();

                    Mono<Void> nodesMono = Flux.fromIterable(graph.nodes() != null ? graph.nodes() : List.<KnowledgeGraphExtractorAgent.GraphNode>of())
                            .concatMap(node -> graphStorageService.createNode(new GraphNode(node.id(), node.label(), node.properties())))
                            .then();

                    Mono<Void> relsMono = Flux.fromIterable(graph.relationships() != null ? graph.relationships() : List.<KnowledgeGraphExtractorAgent.GraphRelationship>of())
                            .concatMap(rel -> graphStorageService.createRelationship(
                                    new GraphNode(rel.source(), "Unknown", Map.of("entityId", rel.source())),
                                    new GraphNode(rel.target(), "Unknown", Map.of("entityId", rel.target())),
                                    rel.type()
                            ))
                            .then();

                    return nodesMono.then(relsMono);
                })
                .then();
    }

    public Mono<List<String>> findDocumentIdsByMetadata(String key, String value) {
        return vectorStoreRepository.findDocumentIdsByMetadata(key, value).collectList();
    }

    @Transactional
    public Mono<Long> delete(List<String> documentIds) {
        return vectorStoreRepository.deleteByDocumentIds(documentIds)
                .doOnSuccess(count -> {
                    if (count > 0) vectorCacheService.evictAll();
                });
    }
}
