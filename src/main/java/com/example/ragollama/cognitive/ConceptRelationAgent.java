package com.example.ragollama.cognitive;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Фоновый L3 Агент-Специалист, который проактивно ищет и создает
 * мета-связи между концептами в графе знаний.
 * <p>
 * Агент запускается по расписанию и на каждой итерации выполняет
 * "исследовательский" цикл: выбирает два случайных, еще не связанных
 * концепта и запрашивает у LLM, существует ли между ними значимая
 * семантическая связь. В случае положительного ответа, создает
 * ребро `RELATED_TO` в графе Neo4j.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L3)
@ConditionalOnProperty(name = "app.cognitive.relation-agent.enabled", havingValue = "true")
public class ConceptRelationAgent {

    private final GraphQueryService graphQueryService;
    private final GraphStorageService graphStorageService;
    private final LlmClient llmClient;
    private final PromptService promptService;

    @Scheduled(cron = "${app.cognitive.relation-agent.cron}")
    public void findAndCreateRelations() {
        log.info("ConceptRelationAgent: Запуск планового поиска мета-связей...");
        String cypher = """
                MATCH (c1:Concept), (c2:Concept)
                WHERE id(c1) < id(c2) AND NOT (c1)-[:RELATED_TO]-(c2)
                RETURN c1.name AS name1, c2.name AS name2
                ORDER BY rand()
                LIMIT 1
                """;
        graphQueryService.executeQuery(cypher, Map.of())
                .next()
                .flatMap(row -> {
                    String conceptA = row.get("name1").toString();
                    String conceptB = row.get("name2").toString();
                    return promptService.renderAsync("conceptRelationPrompt", Map.of("conceptA", conceptA, "conceptB", conceptB))
                            .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST))
                            .filter(tuple -> "true".equalsIgnoreCase(tuple.getT1().trim()))
                            .flatMap(tuple -> {
                                GraphNode nodeA = new GraphNode(conceptA, "Concept", Map.of("entityId", conceptA, "name", conceptA));
                                GraphNode nodeB = new GraphNode(conceptB, "Concept", Map.of("entityId", conceptB, "name", conceptB));
                                return graphStorageService.createNode(nodeA)
                                        .then(graphStorageService.createNode(nodeB))
                                        .then(graphStorageService.createRelationship(nodeA, nodeB, "RELATED_TO"))
                                        .doOnSuccess(v -> log.info("Создана новая мета-связь между '{}' и '{}'", conceptA, conceptB));
                            });
                })
                .subscribe(null, error -> log.error("Ошибка в процессе поиска мета-связей.", error));
    }
}
