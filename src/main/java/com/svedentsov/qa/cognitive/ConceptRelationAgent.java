package com.svedentsov.qa.cognitive;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphQueryService;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"concept", "relation", "knowledge-graph", "neo4j"})
@ConditionalOnProperty(name = "app.cognitive.relation-agent.enabled", havingValue = "true")
public class ConceptRelationAgent {

    private final GraphQueryService graphQueryService;
    private final GraphStorageService graphStorageService;
    private final LlmClient llmClient;
    private final PromptService promptService;

    @Scheduled(cron = "${app.cognitive.relation-agent.cron}")
    public Mono<Void> findAndCreateRelations() {
        log.info("ConceptRelationAgent: Запуск планового поиска мета-связей...");
        String cypher = """
                MATCH (c1:Concept), (c2:Concept)
                WHERE id(c1) < id(c2) AND NOT (c1)-[:RELATED_TO]-(c2)
                RETURN c1.name AS name1, c2.name AS name2
                ORDER BY rand()
                LIMIT 1
                """;
        return graphQueryService.executeQuery(cypher, Map.of())
                .next()
                .flatMap(row -> {
                    Object name1 = row.get("name1");
                    Object name2 = row.get("name2");
                    if (name1 == null || name2 == null) {
                        log.debug("Пар концептов без связей не найдено");
                        return reactor.core.publisher.Mono.empty();
                    }
                    String conceptA = name1.toString();
                    String conceptB = name2.toString();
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
                .doOnError(error -> log.error("Ошибка в процессе поиска мета-связей.", error))
                .then();
    }
}
