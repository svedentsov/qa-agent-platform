package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.model.TestCaseDependency;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для анализа зависимостей между тест-кейсами.
 * 
 * Определяет:
 * - Какие тесты должны быть выполнены до текущего (dependsOn)
 * - Какие тесты зависят от текущего (blocks)
 * - Рекомендуемый порядок выполнения
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DependencyAnalysisSkill implements AgentSkill<DependencyAnalysisSkill.Context, DependencyAnalysisSkill.Result> {

    public static final String NAME = "dependency-analysis";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует зависимости между тест-кейсами и определяет порядок выполнения";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return analyzeDependencies(context);
    }

    /**
     * Анализирует зависимости через LLM.
     */
    private Mono<Result> analyzeDependencies(Context context) {
        try {
            String targetJson = objectMapper.writeValueAsString(context.targetTestCase());
            String relatedJson = objectMapper.writeValueAsString(context.relatedTestCases());

            return llmClient.callWithTemplateForJson("test-case-dependency", Map.of(
                            "targetTestCase", targetJson,
                            "relatedTestCases", relatedJson
                    ), ModelCapability.BALANCED)
                    .map(this::parseLlmResponse)
                    .map(dependency -> buildResult(dependency, context))
                    .onErrorResume(e -> {
                        log.warn("Dependency analysis failed", e);
                        return Mono.just(Result.error("Analysis failed: " + e.getMessage()));
                    });
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize test cases", e);
            return Mono.just(Result.error("Serialization error: " + e.getMessage()));
        }
    }

    /**
     * Парсит ответ LLM.
     */
    private TestCaseDependency parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException("LLM вернула пустой JSON-блок");
            }
            return objectMapper.readValue(cleanedJson, TestCaseDependency.class);
        } catch (JsonProcessingException e) {
            log.error("Failed to parse LLM response: {}", jsonResponse, e);
            throw new ProcessingException("Invalid JSON from LLM", e);
        }
    }

    /**
     * Строит финальный результат.
     */
    private Result buildResult(TestCaseDependency dependency, Context context) {
        // Извлекаем ID из DependencyInfo
        List<String> dependsOnIds = dependency.dependsOn() != null 
                ? dependency.dependsOn().stream()
                        .map(TestCaseDependency.DependencyInfo::testCaseId)
                        .toList()
                : List.of();
        List<String> blocksIds = dependency.blocks() != null 
                ? dependency.blocks().stream()
                        .map(TestCaseDependency.DependencyInfo::testCaseId)
                        .toList()
                : List.of();
        
        // executionOrder - это список, берём позицию целевого теста
        int executionOrder = 0;
        if (dependency.executionOrder() != null) {
            executionOrder = dependency.executionOrder().indexOf(context.targetTestCaseId());
            if (executionOrder < 0) executionOrder = 0;
        }

        // Анализ критических путей
        List<String> criticalPath = findCriticalPath(dependsOnIds, context);
        
        // Определение уровня риска
        String riskLevel = determineRiskLevel(dependsOnIds.size(), blocksIds.size());
        
        // Определение основного типа зависимости
        String dependencyType = determineMainDependencyType(dependency);

        return new Result(
                true,
                null,
                context.targetTestCaseId(),
                dependsOnIds,
                blocksIds,
                executionOrder,
                dependencyType,
                criticalPath,
                riskLevel,
                dependsOnIds.size(),
                blocksIds.size(),
                generateSummary(dependsOnIds.size(), blocksIds.size())
        );
    }

    /**
     * Определяет основной тип зависимости.
     */
    private String determineMainDependencyType(TestCaseDependency dependency) {
        if (dependency.dependsOn() == null || dependency.dependsOn().isEmpty()) {
            return "INDEPENDENT";
        }
        
        // Находим наиболее частый тип зависимости
        return dependency.dependsOn().stream()
                .map(TestCaseDependency.DependencyInfo::type)
                .map(Enum::name)
                .findFirst()
                .orElse("SOFT_DEPENDENCY");
    }

    /**
     * Находит критический путь зависимостей.
     */
    private List<String> findCriticalPath(List<String> dependsOn, Context context) {
        // Простая реализация - возвращаем первые 3 зависимости как критический путь
        return dependsOn.stream()
                .limit(3)
                .toList();
    }

    /**
     * Определяет уровень риска на основе количества зависимостей.
     */
    private String determineRiskLevel(int dependsOnCount, int blocksCount) {
        int totalDeps = dependsOnCount + blocksCount;
        if (totalDeps >= 5) {
            return "HIGH";
        } else if (totalDeps >= 2) {
            return "MEDIUM";
        } else if (totalDeps >= 1) {
            return "LOW";
        }
        return "NONE";
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(int dependsOnCount, int blocksCount) {
        if (dependsOnCount == 0 && blocksCount == 0) {
            return "Зависимости не найдены";
        }
        return String.format("Найдено %d зависимостей (dependsOn: %d, blocks: %d)",
                dependsOnCount + blocksCount, dependsOnCount, blocksCount);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст анализа зависимостей.
     */
    public record Context(
            String targetTestCaseId,
            Map<String, Object> targetTestCase,
            List<Map<String, Object>> relatedTestCases,
            boolean includeTransitive,
            int maxDepth
    ) {
        /**
         * Создаёт контекст для анализа.
         */
        public static Context of(
                String targetTestCaseId,
                Map<String, Object> targetTestCase,
                List<Map<String, Object>> relatedTestCases) {
            return new Context(targetTestCaseId, targetTestCase, relatedTestCases, false, 3);
        }

        /**
         * Создаёт контекст с транзитивными зависимостями.
         */
        public static Context withTransitive(
                String targetTestCaseId,
                Map<String, Object> targetTestCase,
                List<Map<String, Object>> relatedTestCases,
                int maxDepth) {
            return new Context(targetTestCaseId, targetTestCase, relatedTestCases, true, maxDepth);
        }
    }

    /**
     * Результат анализа зависимостей.
     */
    public record Result(
            boolean success,
            String error,
            String testCaseId,
            List<String> dependsOn,
            List<String> blocks,
            int executionOrder,
            String dependencyType,
            List<String> criticalPath,
            String riskLevel,
            int dependsOnCount,
            int blocksCount,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    null, List.of(), List.of(),
                    0, null, List.of(), "UNKNOWN",
                    0, 0, "Ошибка: " + error
            );
        }

        /**
         * Проверяет, есть ли зависимости.
         */
        public boolean hasDependencies() {
            return dependsOnCount > 0 || blocksCount > 0;
        }

        /**
         * Проверяет, высокий ли риск.
         */
        public boolean isHighRisk() {
            return "HIGH".equals(riskLevel);
        }

        /**
         * Возвращает общее количество зависимостей.
         */
        public int totalDependencies() {
            return dependsOnCount + blocksCount;
        }
    }
}