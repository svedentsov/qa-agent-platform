package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.testanalysis.domain.TestCaseGeneratorAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseReviewerAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseSimilarityAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Расширенный пайплайн генерации тест-кейсов.
 * Включает: генерацию, ревью и проверку на дубликаты.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnhancedTestCaseGenerationPipeline implements AgentPipeline {

    private final AgentOrchestratorService orchestratorService;

    @Override
    public String getName() {
        return "enhanced-test-case-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        // Pipeline doesn't use traditional stages, it uses orchestratorService
        return List.of();
    }

    public Mono<List<AgentResult>> execute(AgentContext context) {
        log.info("EnhancedTestCaseGenerationPipeline: старт расширенной генерации");

        String requirements = (String) context.payload().get(TestCaseGeneratorAgent.REQUIREMENTS_KEY);
        String projectId = (String) context.payload().get("projectId");

        // Шаг 1: Генерация тест-кейсов
        return generateTestCases(context)
                .flatMap(generationResult -> {
                    List<Map<String, Object>> testCases =
                            (List<Map<String, Object>>) generationResult.data().get("testCases");

                    if (testCases == null || testCases.isEmpty()) {
                        return Mono.just(List.of(generationResult));
                    }

                    // Шаг 2: Параллельное ревью всех тест-кейсов
                    return reviewTestCases(testCases, requirements)
                            .map(reviewResults -> {
                                generationResult.data().put("reviewResults", reviewResults);
                                return generationResult;
                            })
                            .flatMap(result -> {
                                // Шаг 3: Проверка на дубликаты (только если указан projectId)
                                if (projectId != null && !testCases.isEmpty()) {
                                    return checkSimilarities(testCases.get(0), projectId)
                                            .map(similarityResult -> {
                                                result.data().put("similarityCheck", similarityResult);
                                                return List.of(result, similarityResult);
                                            })
                                            .switchIfEmpty(Mono.just(List.of(result)));
                                }
                                return Mono.just(List.of(result));
                            });
                })
                .doOnSuccess(results -> log.info("Пайплайн завершён: {} результатов", results.size()))
                .doOnError(e -> log.error("Ошибка в пайплайне: {}", e.getMessage()));
    }

    private Mono<AgentResult> generateTestCases(AgentContext context) {
        AgentContext genContext = new AgentContext(Map.of(
                TestCaseGeneratorAgent.REQUIREMENTS_KEY,
                context.payload().get(TestCaseGeneratorAgent.REQUIREMENTS_KEY),
                TestCaseGeneratorAgent.TEST_TYPES_KEY,
                context.payload().getOrDefault(TestCaseGeneratorAgent.TEST_TYPES_KEY,
                        List.of("POSITIVE", "NEGATIVE", "EDGE_CASE")),
                TestCaseGeneratorAgent.COUNT_KEY,
                context.payload().getOrDefault(TestCaseGeneratorAgent.COUNT_KEY, 5)
        ));

        return orchestratorService.invoke("test-case-generator", genContext)
                .map(results -> results.isEmpty() ?
                        createErrorResult("Генерация не вернула результатов") :
                        results.get(0));
    }

    private Mono<List<AgentResult>> reviewTestCases(List<Map<String, Object>> testCases, String requirements) {
        return Flux.fromIterable(testCases)
                .flatMap(testCase -> {
                    AgentContext reviewContext = new AgentContext(Map.of(
                            TestCaseReviewerAgent.TEST_CASE_KEY, testCase,
                            TestCaseReviewerAgent.REQUIREMENTS_KEY, requirements
                    ));
                    return orchestratorService.invoke("test-case-reviewer", reviewContext)
                            .map(results -> results.isEmpty() ? null : results.get(0))
                            .onErrorResume(e -> {
                                log.warn("Ошибка ревью для '{}': {}", testCase.get("title"), e.getMessage());
                                return Mono.empty();
                            });
                })
                .filter(result -> result != null)
                .collectList();
    }

    private Mono<AgentResult> checkSimilarities(Map<String, Object> testCase, String projectId) {
        AgentContext similarityContext = new AgentContext(Map.of(
                TestCaseSimilarityAgent.SOURCE_TEST_CASE_KEY, testCase,
                "projectId", projectId,
                TestCaseSimilarityAgent.MIN_SIMILARITY_KEY, 0.7,
                "maxResults", 5
        ));

        return orchestratorService.invoke("test-case-similarity", similarityContext)
                .map(results -> results.isEmpty() ? null : results.get(0))
                .onErrorResume(e -> {
                    log.warn("Ошибка проверки схожести: {}", e.getMessage());
                    return Mono.empty();
                });
    }

    private AgentResult createErrorResult(String message) {
        return new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                message,
                Map.of()
        );
    }
}
