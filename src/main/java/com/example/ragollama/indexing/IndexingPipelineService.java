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

/**
 * Сервис, реализующий унифицированный и версионируемый конвейер для индексации.
 * Обеспечивает заполнение метаданных безопасности для RBAC.
 */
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

    /**
     * Выполняет полный, транзакционный и версионируемый процесс индексации документа.
     *
     * @param request DTO с данными для индексации.
     * @return {@link Mono<Void>}, завершающийся после выполнения индексации.
     */
    @Transactional
    public Mono<Void> process(IndexingRequest request) {
        log.info("Запуск версионируемого конвейера индексации для источника: '{}', ID: {}",
                request.sourceName(), request.documentId());

        KnowledgeSourceVersion version = KnowledgeSourceVersion.builder()
                .documentId(request.documentId())
                .sourceName(request.sourceName())
                .sourceMetadata(request.metadata())
                .build();

        return knowledgeVersionRepository.save(version)
                .flatMap(savedVersion -> {
                    String redactedText = piiRedactionService.redact(request.textContent());
                    String cleanedText = dataCleaningService.cleanDocumentText(redactedText);

                    Map<String, Object> baseMetadata = new HashMap<>();
                    Optional.ofNullable(request.metadata()).ifPresent(baseMetadata::putAll);

                    // === Security Metadata Enhancement ===
                    // Гарантируем наличие полей для RBAC фильтрации
                    baseMetadata.putIfAbsent("is_public", false);
                    if (!baseMetadata.containsKey("owner")) {
                        // Если владелец не передан явно, используем system или warning
                        log.warn("Документ '{}' индексируется без указания владельца (owner). Устанавливается 'system'.", request.sourceName());
                        baseMetadata.put("owner", "system");
                    }
                    // ======================================

                    baseMetadata.put("source", request.sourceName());
                    baseMetadata.put("documentId", request.documentId());
                    baseMetadata.put("embedding_model_version", this.embeddingModelVersion);
                    baseMetadata.put("version_id", savedVersion.getId());

                    Document documentToSplit = new Document("passage: " + cleanedText, baseMetadata);
                    List<Document> chunks = textSplitterService.split(documentToSplit);

                    if (chunks.isEmpty()) {
                        log.warn("Для документа '{}' не было создано ни одного чанка.", request.sourceName());
                        return Mono.empty();
                    }

                    // Spring AI VectorStore операции часто блокирующие, оборачиваем при необходимости,
                    // но здесь оставим Mono.fromRunnable для реактивной цепочки.
                    return Mono.fromRunnable(() -> {
                                vectorStore.add(chunks);
                                vectorCacheService.evictAll();
                                log.info("Документ '{}', версия {} успешно проиндексирован в VectorStore ({} чанков).",
                                        request.sourceName(), savedVersion.getId(), chunks.size());
                            })
                            .thenMany(Flux.fromIterable(chunks))
                            .flatMap(chunk ->
                                    // Асинхронный вызов агента экстракции графа (параллельно для чанков)
                                    knowledgeGraphExtractor.execute(new AgentContext(Map.of("text_content", chunk.getText())))
                                            .doOnNext(result -> {
                                                // Обработка результата графа (fire-and-forget в рамках потока)
                                                KnowledgeGraphExtractorAgent.KnowledgeGraph graph = (KnowledgeGraphExtractorAgent.KnowledgeGraph) result.details().get("knowledgeGraph");
                                                if (graph == null) return;

                                                if (graph.nodes() != null) {
                                                    graph.nodes().forEach(node ->
                                                            graphStorageService.createNode(new GraphNode(node.id(), node.label(), node.properties())).subscribe()
                                                    );
                                                }
                                                if (graph.relationships() != null) {
                                                    graph.relationships().forEach(rel -> {
                                                        GraphNode sourceNode = new GraphNode(rel.source(), "Unknown", Map.of("entityId", rel.source()));
                                                        GraphNode targetNode = new GraphNode(rel.target(), "Unknown", Map.of("entityId", rel.target()));
                                                        graphStorageService.createRelationship(sourceNode, targetNode, rel.type()).subscribe();
                                                    });
                                                }
                                            })
                            )
                            .then();
                });
    }

    /**
     * Асинхронно удаляет все чанки, связанные с документом.
     */
    @Transactional
    public Mono<Void> delete(IndexingRequest request) {
        log.info("Запуск удаления чанков для документа ID: {}", request.documentId());
        return vectorStoreRepository.deleteByDocumentId(request.documentId())
                .doOnSuccess(deletedCount -> {
                    if (deletedCount > 0) {
                        vectorCacheService.evictAll();
                        log.info("Удалено {} чанков для документа '{}'. Кэш поиска очищен.", deletedCount, request.documentId());
                    } else {
                        log.warn("Не найдено чанков для удаления по документу ID: {}", request.documentId());
                    }
                })
                .then();
    }

    /**
     * Асинхронно удаляет все чанки для списка идентификаторов документов.
     */
    @Transactional
    public Mono<Long> delete(List<String> documentIds) {
        log.info("Запуск удаления чанков для {} документов.", documentIds.size());
        return vectorStoreRepository.deleteByDocumentIds(documentIds)
                .doOnSuccess(deletedCount -> {
                    if (deletedCount > 0) {
                        vectorCacheService.evictAll();
                        log.info("Удалено {} чанков. Кэш поиска очищен.", deletedCount);
                    }
                });
    }
}
