package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.KNOWLEDGE, tags = {"concept", "sampling", "knowledge-graph", "neo4j"})
@RequiredArgsConstructor
public class ConceptPairSamplerAgent implements ToolAgent {

    private final GraphQueryService graphQueryService;

    @Override
    public String getName() {
        return "concept-pair-sampler";
    }

    @Override
    public String getDescription() {
        return "Выбирает случайную пару несвязанных концептов из графа знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.debug("ConceptPairSamplerAgent: поиск случайной пары концептов...");
        String cypher = """
                MATCH (c1:Concept), (c2:Concept)
                WHERE id(c1) < id(c2) AND NOT (c1)-[:RELATED_TO]-(c2)
                RETURN c1.name AS conceptA, c2.name AS conceptB
                ORDER BY rand()
                LIMIT 1
                """;

        return graphQueryService.executeQuery(cypher)
                .next()
                .map(row -> {
                    String conceptA = row.get("conceptA").toString();
                    String conceptB = row.get("conceptB").toString();
                    log.info("Найдена пара для анализа: '{}' и '{}'", conceptA, conceptB);
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Случайная пара концептов успешно выбрана.",
                            Map.of("conceptA", conceptA, "conceptB", conceptB)
                    );
                })
                .switchIfEmpty(Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Не найдено несвязанных концептов для анализа.",
                        Map.of()
                )));
    }
}
