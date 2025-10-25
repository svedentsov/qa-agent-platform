package com.example.ragollama.genesis;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import com.example.ragollama.genesis.dto.AdherenceAnalysisRequest;
import com.example.ragollama.genesis.dto.SymbioteResponse;
import com.example.ragollama.prometheus.AnalogyEngineAgent;
import com.example.ragollama.prometheus.ConceptExtractorAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Центральный сервис-оркестратор для IDE-Симбиота.
 * Выполняет несколько видов анализа параллельно, запуская их на
 * отдельных планировщиках и объединяя результаты с помощью `Flux.merge`.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SymbioteCoreService {

    private final GraphQueryService graphQueryService;
    private final AnalogyEngineAgent analogyEngineAgent;
    private final SuggestionAgent suggestionAgent;
    private final CodeRefactoringAgent refactoringAgent;
    private final ConceptExtractorAgent conceptExtractorAgent;
    private final TestScenarioGeneratorAgent testScenarioGeneratorAgent;

    /**
     * Анализирует код, запуская параллельно два типа анализа:
     * на соответствие архитектуре и на генерацию тестовых предложений.
     *
     * @param request Запрос с кодом и контекстом.
     * @return Поток с результатами обоих видов анализа.
     */
    public Flux<SymbioteResponse> analyze(AdherenceAnalysisRequest request) {
        Flux<SymbioteResponse> adherenceFlux = analyzeAdherence(request).subscribeOn(Schedulers.parallel());
        Flux<SymbioteResponse> testSuggestionFlux = analyzeForTestSuggestions(request).subscribeOn(Schedulers.parallel());

        // Объединяем результаты из двух параллельных потоков анализа
        return Flux.merge(adherenceFlux, testSuggestionFlux);
    }

    private Flux<SymbioteResponse> analyzeAdherence(AdherenceAnalysisRequest request) {
        String cypher = "MATCH (l:Layer {name: $currentLayer})-[:ALLOWED_TO_CALL]->(allowed:Layer) RETURN allowed.packagePrefix AS allowedPackage";
        return graphQueryService.executeQuery(cypher, Map.of("currentLayer", request.layer()))
                .map(row -> row.get("allowedPackage").toString())
                .collectList()
                .flatMapMany(allowedPackages -> Flux.fromIterable(extractDependencies(request.codeContent()))
                        .filter(dep -> isViolation(dep, allowedPackages))
                        .flatMap(violatedDep -> enrichViolation(violatedDep, request))
                );
    }

    private Mono<SymbioteResponse.ViolationResponse> enrichViolation(String violatedDep, AdherenceAnalysisRequest request) {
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
                .map(tuple -> new SymbioteResponse.ViolationResponse(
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
                .collect(Collectors.toList());
    }

    private boolean isViolation(String dependency, List<String> allowedPackages) {
        return allowedPackages.stream().noneMatch(dependency::startsWith);
    }


    private Flux<SymbioteResponse> analyzeForTestSuggestions(AdherenceAnalysisRequest request) {
        // 1. Извлекаем концепты из кода
        return conceptExtractorAgent.execute(new AgentContext(Map.of("text_content", request.codeContent(), "entity_id", "temp_code_id")))
                .flatMapMany(conceptResult -> {
                    // --- БЕЗОПАСНОЕ ИЗВЛЕЧЕНИЕ ДАННЫХ ---
                    Object conceptsObject = conceptResult.details().get("extracted_concepts");
                    if (!(conceptsObject instanceof List<?> conceptsList)) {
                        log.warn("ConceptExtractorAgent вернул некорректный тип для 'extracted_concepts'. Ожидался List, получен {}.",
                                conceptsObject != null ? conceptsObject.getClass().getName() : "null");
                        return Flux.empty();
                    }
                    List<String> concepts = conceptsList.stream()
                            .map(Object::toString)
                            .toList();
                    // --- КОНЕЦ БЕЗОПАСНОГО ИЗВЛЕЧЕНИЯ ---

                    if (concepts.isEmpty()) {
                        return Flux.empty();
                    }
                    // 2. Для каждого концепта ищем "концепты-отказы" по аналогии
                    return Flux.fromIterable(concepts)
                            .flatMap(this::findFailureModesForConcept);
                });
    }

    private Flux<SymbioteResponse.TestSuggestionResponse> findFailureModesForConcept(String codeConcept) {
        String problemForAnalogy = String.format("Какие негативные сценарии или режимы отказа ассоциируются с концептом '%s'?", codeConcept);

        return analogyEngineAgent.execute(new AgentContext(Map.of("problem_description", problemForAnalogy)))
                .map(result -> (String) result.details().get("analogies_found"))
                .flatMapMany(analogies -> {
                    // 3. Для каждого найденного "режима отказа" генерируем тестовый сценарий
                    return Flux.fromArray(analogies.split(", "))
                            .flatMap(failureConcept -> generateTestScenario(codeConcept, failureConcept.trim()));
                });
    }

    private Mono<SymbioteResponse.TestSuggestionResponse> generateTestScenario(String codeConcept, String failureConcept) {
        return testScenarioGeneratorAgent.execute(new AgentContext(Map.of("code_concept", codeConcept, "failure_concept", failureConcept)))
                .map(result -> new SymbioteResponse.TestSuggestionResponse(
                        codeConcept,
                        (String) result.details().get("title"),
                        (String) result.details().get("description")
                ));
    }
}
