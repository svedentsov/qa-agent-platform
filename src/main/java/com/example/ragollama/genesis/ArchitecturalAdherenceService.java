package com.example.ragollama.genesis;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import com.example.ragollama.genesis.dto.AdherenceAnalysisRequest;
import com.example.ragollama.genesis.dto.MentoringAnalysisResponse;
import com.example.ragollama.prometheus.AnalogyEngineAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Сервис-ядро для IDE-Симбиота, дополненный возможностью генерации diff-патчей.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArchitecturalAdherenceService {

    private final GraphQueryService graphQueryService;
    private final AnalogyEngineAgent analogyEngineAgent;
    private final SuggestionAgent suggestionAgent;
    private final CodeRefactoringAgent refactoringAgent;

    /**
     * Анализирует фрагмент кода на предмет соответствия архитектурным правилам.
     *
     * @param request Запрос с кодом и контекстом.
     * @return Поток с ответами-рекомендациями.
     */
    public Flux<MentoringAnalysisResponse> analyze(AdherenceAnalysisRequest request) {
        String cypher = "MATCH (l:Layer {name: $currentLayer})-[:ALLOWED_TO_CALL]->(allowed:Layer) RETURN allowed.packagePrefix AS allowedPackage";
        return graphQueryService.executeQuery(cypher, Map.of("currentLayer", request.layer()))
                .map(row -> row.get("allowedPackage").toString())
                .collectList()
                .flatMapMany(allowedPackages -> Flux.fromIterable(extractDependencies(request.codeContent()))
                        .filter(dep -> isViolation(dep, allowedPackages))
                        .flatMap(violatedDep -> enrichViolation(violatedDep, request))
                );
    }

    private Mono<MentoringAnalysisResponse> enrichViolation(String violatedDep, AdherenceAnalysisRequest request) {
        String violation = String.format("Архитектурное нарушение: слой '%s' не может вызывать '%s'", request.layer(), violatedDep);
        String principle = "Layered Architecture";
        String problemForAnalogy = String.format("Объясни, почему в IT-архитектуре важно соблюдать принцип '%s', используя простую аналогию.", principle);

        Mono<String> explanationMono = analogyEngineAgent.execute(new AgentContext(Map.of("problem_description", problemForAnalogy)))
                .map(result -> (String) result.details().get("solution"));

        Mono<String> suggestionMono = suggestionAgent.execute(new AgentContext(Map.of("bad_code", request.codeContent(), "violation_description", violation)))
                .map(result -> (String) result.details().get("suggested_code"));

        Mono<String> diffMono = suggestionMono.flatMap(goodCode ->
                refactoringAgent.execute(new AgentContext(Map.of("original_code", request.codeContent(), "refactored_code", goodCode)))
                        .map(result -> (String) result.details().get("code_diff")));

        return Mono.zip(explanationMono, suggestionMono, diffMono)
                .map(tuple -> new MentoringAnalysisResponse(
                        "VIOLATION",
                        violation,
                        principle,
                        tuple.getT1(), // explanation
                        tuple.getT2(), // suggestion
                        tuple.getT3()  // diff
                ));
    }

    private List<String> extractDependencies(String code) {
        return code.lines()
                .filter(line -> line.trim().startsWith("import"))
                .map(line -> line.replace("import", "").replace(";", "").trim())
                .toList();
    }

    private boolean isViolation(String dependency, List<String> allowedPackages) {
        return allowedPackages.stream().noneMatch(dependency::startsWith);
    }
}
