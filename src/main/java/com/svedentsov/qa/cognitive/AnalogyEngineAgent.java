package com.svedentsov.qa.cognitive;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphQueryService;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.KNOWLEDGE, tags = {"analogy", "creative", "problem-solving", "knowledge-graph"})
@RequiredArgsConstructor
public class AnalogyEngineAgent implements QaAgent {

    private static final List<String> TEXT_KEYS = List.of("problem_description", "query", "task", "userQuery", "question", "prompt", "text", "input");
    private static final Pattern QUOTED_PROBLEM_PATTERN = Pattern.compile(
            "(?:problem_description|problem|проблем[ауы]?)\\s*[:=]?\\s*[\"«](.+?)[\"»]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern EXPLICIT_CORE_CONCEPT_PATTERN = Pattern.compile(
            "(?:core_concept|ключевой\\s+концепт(?:\\s+должен\\s+быть)?|концепт)\\s*[:=]?\\s*[\"«]?([\\p{L}\\p{N} ._\\-]+?)[\"»]?(?:[.,;\\n]|$)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final GraphQueryService graphQueryService;

    @Override
    public String getName() {
        return "analogy-engine";
    }

    @Override
    public String getDescription() {
        return "Ищет аналогии для заданной проблемы в других областях знаний и предлагает творческие решения.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        String text = collectText(context.payload()).toLowerCase();
        return resolveProblemDescription(context.payload()).isPresent()
                || text.contains("analogy-engine")
                || text.contains("аналог");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Optional<String> resolvedProblem = resolveProblemDescription(context.payload());
        if (resolvedProblem.isEmpty()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Не указано описание проблемы для поиска аналогии.",
                    Map.of("requiredParameter", "problem_description")
            ));
        }

        String problem = resolvedProblem.get();
        return resolveCoreConcept(context.payload())
                .map(Mono::just)
                .orElseGet(() -> extractCoreConcept(problem))
                .flatMap(coreConcept -> {
                    return findAnalogiesInGraph(coreConcept)
                            .collectList()
                            .flatMap(analogies -> {
                                if (analogies.isEmpty()) {
                                    return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS,
                                            "Не удалось найти аналогии для концепта: " + coreConcept, Map.of("core_concept", coreConcept)));
                                }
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

    private Optional<String> resolveProblemDescription(Map<String, Object> payload) {
        Object direct = payload.get("problem_description");
        if (direct instanceof String problem && !problem.isBlank()) {
            return Optional.of(problem.trim());
        }

        String text = collectText(payload);
        Matcher quoted = QUOTED_PROBLEM_PATTERN.matcher(text);
        if (quoted.find()) {
            return Optional.of(quoted.group(1).trim()).filter(value -> !value.isBlank());
        }

        return Optional.of(text.trim()).filter(value -> !value.isBlank());
    }

    private Optional<String> resolveCoreConcept(Map<String, Object> payload) {
        Object direct = payload.get("core_concept");
        if (direct instanceof String concept && !concept.isBlank()) {
            return Optional.of(concept.trim());
        }

        Matcher matcher = EXPLICIT_CORE_CONCEPT_PATTERN.matcher(collectText(payload));
        if (matcher.find()) {
            return Optional.of(matcher.group(1).trim()).filter(value -> !value.isBlank());
        }

        return Optional.empty();
    }

    private String collectText(Map<String, Object> payload) {
        StringBuilder builder = new StringBuilder();
        TEXT_KEYS.forEach(key -> appendText(builder, payload.get(key)));
        payload.values().forEach(value -> appendText(builder, value));
        return builder.toString();
    }

    private void appendText(StringBuilder builder, Object value) {
        if (value instanceof String text && !text.isBlank()) {
            builder.append(' ').append(text);
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(nested -> appendText(builder, nested));
        } else if (value instanceof Iterable<?> iterable) {
            iterable.forEach(nested -> appendText(builder, nested));
        }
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
