package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.monitoring.domain.KnowledgeGapRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент-Специалист ("Интегратор"), который обрабатывает, осмысляет и
 * глубоко интегрирует новые знания в память системы (векторную и графовую).
 * <p>
 * Является финальным шагом в автономном цикле самообучения, замыкая
 * контур "любопытство -> исследование -> усвоение и понимание". После
 * успешной интеграции, он удаляет исходную запись о "пробеле в знаниях",
 * сигнализируя когнитивному ядру, что проблема решена.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class KnowledgeIntegrationAgent implements ToolAgent {

    private final ObjectProvider<AgentOrchestratorService> orchestratorProvider;
    private final IndexingPipelineService indexingPipelineService;
    private final GraphStorageService graphStorageService;
    private final KnowledgeGapRepository knowledgeGapRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "knowledge-integration-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Обрабатывает (суммаризирует, извлекает концепты), связывает с графом знаний и индексирует новый текст.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("text_content") && context.payload().containsKey("source_url") && context.payload().containsKey("original_question");
    }

    /**
     * Выполняет полный цикл интеграции нового знания.
     * <ol>
     *     <li>Суммаризирует "сырой" текст.</li>
     *     <li>Извлекает из саммари абстрактные концепты.</li>
     *     <li>Создает узлы в графе знаний для нового документа и концептов, а также связи между ними.</li>
     *     <li>Индексирует саммари в векторной базе данных.</li>
     *     <li>Удаляет запись о "пробеле в знаниях" из таблицы `knowledge_gaps`.</li>
     * </ol>
     *
     * @param context Контекст, содержащий "сырой" текст и URL-источник.
     * @return {@link Mono} с результатом операции.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String rawText = (String) context.payload().get("text_content");
        String sourceUrl = (String) context.payload().get("source_url");
        String originalQuery = (String) context.payload().get("original_question");
        String documentId = UUID.randomUUID().toString();

        log.info("KnowledgeIntegrationAgent: начинаю интеграцию знаний из источника {}", sourceUrl);

        AgentOrchestratorService orchestrator = orchestratorProvider.getObject();

        return orchestrator.invokeSingle("summarizer-agent", new AgentContext(Map.of("textToSummarize", rawText)))
                .flatMap(summaryResult -> {
                    String summary = (String) summaryResult.details().get("summary");
                    return orchestrator.invokeSingle("concept-extractor-agent",
                                    new AgentContext(Map.of("text_content", summary, "entity_id", documentId, "entity_type", "ExternalResearch")))
                            .map(conceptResult -> Map.entry(summary, extractConcepts(conceptResult)));
                })
                .flatMap(summaryAndConcepts -> {
                    String summary = summaryAndConcepts.getKey();
                    List<String> concepts = summaryAndConcepts.getValue();

                    Mono<Void> graphUpdateMono = Mono.fromRunnable(() -> {
                        GraphNode documentNode = new GraphNode(documentId, "ExternalResearch", Map.of("entityId", documentId, "sourceUrl", sourceUrl));
                        graphStorageService.createNode(documentNode);
                        concepts.forEach(conceptName -> {
                            GraphNode conceptNode = new GraphNode(conceptName, "Concept", Map.of("entityId", conceptName, "name", conceptName));
                            graphStorageService.createNode(conceptNode);
                            graphStorageService.createRelationship(documentNode, conceptNode, "IS_ABOUT");
                        });
                        log.info("Граф знаний обновлен для документа {}. Добавлено {} концептуальных связей.", documentId, concepts.size());
                    });

                    IndexingRequest indexingRequest = new IndexingRequest(documentId, sourceUrl, summary,
                            Map.of("doc_type", "external_research", "original_query", originalQuery, "concepts", concepts)
                    );
                    Mono<Void> indexingMono = indexingPipelineService.process(indexingRequest);

                    Mono<Void> cleanupMono = knowledgeGapRepository.deleteByQueryText(originalQuery)
                            .doOnSuccess(v -> log.info("Устранен пробел в знаниях для запроса: '{}'", originalQuery));

                    return Mono.when(graphUpdateMono, indexingMono, cleanupMono)
                            .thenReturn(new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    "Новые знания из источника " + sourceUrl + " успешно интегрированы и проиндексированы.",
                                    Map.of("newDocumentId", documentId, "extractedConcepts", concepts)
                            ));
                });
    }

    /**
     * Безопасно извлекает и типизирует список концептов из результата работы агента.
     *
     * @param conceptResult Результат работы агента-экстрактора.
     * @return Список извлеченных концептов.
     */
    @SuppressWarnings("unchecked")
    private List<String> extractConcepts(AgentResult conceptResult) {
        Object conceptsObject = conceptResult.details().get("extracted_concepts");
        if (conceptsObject instanceof List) {
            try {
                return ((List<?>) conceptsObject).stream().map(String::valueOf).toList();
            } catch (Exception e) {
                log.warn("Не удалось привести элементы списка 'extracted_concepts' к строкам.", e);
                return Collections.emptyList();
            }
        }
        log.warn("Нарушение контракта: агент '{}' вернул 'extracted_concepts' с типом '{}', ожидался List<String>.",
                conceptResult.agentName(), conceptsObject != null ? conceptsObject.getClass().getName() : "null");
        return Collections.emptyList();
    }
}
