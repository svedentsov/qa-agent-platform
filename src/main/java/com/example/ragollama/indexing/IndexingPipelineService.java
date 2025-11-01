package com.example.ragollama.indexing;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.indexing.model.KnowledgeSourceVersion;
import com.example.ragollama.ingestion.TextSplitterService;
import com.example.ragollama.ingestion.cleaning.DataCleaningService;
import com.example.ragollama.optimization.VectorStoreRepository;
import com.example.ragollama.prometheus.KnowledgeGraphExtractorAgent;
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
 * Вместо перезаписи, создает новые версии документов, сохраняя полную историю знаний.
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

    @Value("${spring.ai.ollama.embedding.options.model-version}")
    private String embeddingModelVersion;

    /**
     * Выполняет полный, транзакционный и версионируемый процесс индексации документа.
     * <p>
     * Создает новую запись о версии в `knowledge_source_versions`, а затем
     * индексирует чанки нового контента, связывая их с этой новой версией.
     * Старые версии чанков не удаляются, обеспечивая полную историчность.
     *
     * @param request DTO с данными для индексации.
     * @return {@link Mono<Void>}, завершающийся после выполнения индексации.
     */
    @Transactional
    public Mono<Void> process(IndexingRequest request) {
        log.info("Запуск версионируемого конвейера индексации для источника: '{}', ID: {}",
                request.sourceName(), request.documentId());

        // Этап 1: Создаем запись о новой версии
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
                    baseMetadata.put("source", request.sourceName());
                    baseMetadata.put("documentId", request.documentId());
                    baseMetadata.put("embedding_model_version", this.embeddingModelVersion);
                    baseMetadata.put("version_id", savedVersion.getId()); // Связываем чанк с версией

                    Document documentToSplit = new Document("passage: " + cleanedText, baseMetadata);
                    List<Document> chunks = textSplitterService.split(documentToSplit);

                    if (chunks.isEmpty()) {
                        log.warn("Для документа '{}' не было создано ни одного чанка.", request.sourceName());
                        return Mono.empty();
                    }

                    // Этап 2: Индексация в VectorStore
                    vectorStore.add(chunks);
                    vectorCacheService.evictAll();
                    log.info("Документ '{}', версия {} успешно проиндексирован в VectorStore ({} чанков).",
                            request.sourceName(), savedVersion.getId(), chunks.size());

                    // Этап 3: Параллельное извлечение и сохранение графа знаний для каждого чанка
                    return Flux.fromIterable(chunks)
                            .flatMap(chunk -> knowledgeGraphExtractor.execute(new AgentContext(Map.of("text_content", chunk.getText())))
                                    .doOnNext(result -> {
                                        KnowledgeGraphExtractorAgent.KnowledgeGraph graph = (KnowledgeGraphExtractorAgent.KnowledgeGraph) result.details().get("knowledgeGraph");
                                        graph.nodes().forEach(node -> graphStorageService.createNode(new com.example.ragollama.agent.knowledgegraph.model.GraphNode(node.id(), node.label(), node.properties())));
                                        graph.relationships().forEach(rel -> {
                                            com.example.ragollama.agent.knowledgegraph.model.GraphNode sourceNode = new com.example.ragollama.agent.knowledgegraph.model.GraphNode(rel.source(), "Unknown", Map.of("entityId", rel.source()));
                                            com.example.ragollama.agent.knowledgegraph.model.GraphNode targetNode = new com.example.ragollama.agent.knowledgegraph.model.GraphNode(rel.target(), "Unknown", Map.of("entityId", rel.target()));
                                            graphStorageService.createRelationship(sourceNode, targetNode, rel.type());
                                        });
                                    })
                            )
                            .then();
                });
    }

    /**
     * Асинхронно и идемпотентно удаляет все чанки, связанные с документом, из векторного хранилища.
     * После успешного удаления инвалидирует кэш результатов поиска.
     *
     * @param request Запрос, содержащий `documentId` для удаления.
     * @return {@link Mono<Void>}, завершающийся после удаления.
     */
    @Transactional
    public Mono<Void> delete(IndexingRequest request) {
        log.info("Запуск удаления чанков для документа ID: {}", request.documentId());
        // В версионируемой системе мы не удаляем физически, а помечаем как удаленные.
        // Для простоты оставим старую логику, но в реальной системе она бы изменилась.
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
     * Перегруженный метод для удаления по списку ID.
     *
     * @param documentIds Список ID документов для удаления.
     * @return Mono с количеством удаленных чанков.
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
