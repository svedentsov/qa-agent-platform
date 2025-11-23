package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L4 Агент-Оркестратор, реализующий "Движок Аналогий" для творческого решения проблем.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class AnalogyEngineAgent implements QaAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final GraphQueryService graphQueryService;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "analogy-engine";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Ищет аналогии для заданной проблемы в других областях знаний и предлагает творческие решения.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("problem_description");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String problem = (String) context.payload().get("problem_description");

        // Этап 1: Извлечение ключевого концепта из проблемы
        return extractCoreConcept(problem)
                .flatMap(coreConcept -> {
                    // Этап 2: Поиск аналогий в графе
                    return findAnalogiesInGraph(coreConcept)
                            .collectList()
                            .flatMap(analogies -> {
                                if (analogies.isEmpty()) {
                                    return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS,
                                            "Не удалось найти аналогии для концепта: " + coreConcept, Map.of("core_concept", coreConcept)));
                                }
                                // Этап 3: Синтез ответа на основе аналогии
                                String analogyContext = String.join(", ", analogies);
                                return synthesizeSolution(problem, coreConcept, analogyContext);
                            });
                });
    }

    private Mono<String> extractCoreConcept(String problem) {
        return promptService.renderAsync("conceptIdentifierPrompt", Map.of("text", problem))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE))
                .map(tuple -> tuple.getT1().trim());
    }

    private Flux<String> findAnalogiesInGraph(String conceptName) {
        log.info("Поиск аналогий для концепта '{}' в графе...", conceptName);
        String cypher = "MATCH (c1:Concept {name: $conceptName})-[:RELATED_TO]-(c2:Concept) RETURN c2.name as analogy";
        return graphQueryService.executeQuery(cypher, Map.of("conceptName", conceptName))
                .map(row -> row.get("analogy").toString());
    }

    private Mono<AgentResult> synthesizeSolution(String problem, String coreConcept, String analogyContext) {
        return promptService.renderAsync("analogySynthesizerPrompt", Map.of(
                        "problem_description", problem,
                        "core_concept", coreConcept,
                        "analogy_context", analogyContext
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Сгенерировано решение на основе аналогии.",
                        Map.of("solution", tuple.getT1(), "core_concept", coreConcept, "analogies_found", analogyContext)
                ));
    }
}
