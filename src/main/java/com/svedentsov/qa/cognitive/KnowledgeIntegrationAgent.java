package com.svedentsov.qa.cognitive;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.monitoring.domain.KnowledgeGapRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"knowledge-integration", "indexing", "graph"})
@RequiredArgsConstructor
public class KnowledgeIntegrationAgent implements ToolAgent {

    private final ObjectProvider<AgentPipelineExecutionService> orchestratorProvider;
    private final IndexingPipelineService indexingPipelineService;
    private final GraphStorageService graphStorageService;
    private final KnowledgeGapRepository knowledgeGapRepository;

    @Override
    public String getName() {
        return "knowledge-integration";
    }

    @Override
    public String getDescription() {
        return "Обрабатывает (суммаризирует, извлекает концепты), связывает с графом знаний и индексирует новый текст.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("text_content") && context.payload().containsKey("source_url") && context.payload().containsKey("original_question");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String rawText = (String) context.payload().get("text_content");
        String sourceUrl = (String) context.payload().get("source_url");
        String originalQuery = (String) context.payload().get("original_question");
        String documentId = UUID.randomUUID().toString();

        log.info("KnowledgeIntegrationAgent: начинаю интеграцию знаний из источника {}", sourceUrl);

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: knowledge integration plan validated without graph/index/gap updates.",
                    Map.of(
                            "newDocumentId", documentId,
                            "sourceUrl", sourceUrl,
                            "originalQuestion", originalQuery,
                            "textLength", rawText != null ? rawText.length() : 0,
                            "dryRun", true,
                            "wouldUpdateGraph", true,
                            "wouldIndexDocument", true,
                            "wouldDeleteKnowledgeGap", true
                    )
            ));
        }

        AgentPipelineExecutionService orchestrator = orchestratorProvider.getObject();

        return orchestrator.runSingleAgent("summarizer-agent", new AgentContext(Map.of("textToSummarize", rawText)))
                .flatMap(summaryResult -> {
                    String summary = (String) summaryResult.details().get("summary");
                    return orchestrator.runSingleAgent("concept-extractor-agent",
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

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
