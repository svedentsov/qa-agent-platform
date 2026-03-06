package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.JsonExtractionTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для кластеризации тест-кейсов.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов проекта
 * - JsonExtractionTool для парсинга ответа LLM
 * - LLM для семантической кластеризации
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClusteringSkill implements AgentSkill<ClusteringSkill.Context, ClusteringSkill.Result> {

    public static final String NAME = "clustering";

    private final UnifiedLlmClient llmClient;
    private final TestCaseRepository testCaseRepository;
    private final JsonExtractionTool jsonExtractionTool;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Группирует тест-кейсы по семантической схожести и функциональным областям";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME, JsonExtractionTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);
        JsonExtractionTool jsonTool = (JsonExtractionTool) tools.get(JsonExtractionTool.NAME);

        // Загружаем тест-кейсы проекта
        return loadTestCases(context.projectId())
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(Result.error("No test cases found in project"));
                    }

                    String summary = buildTestCasesSummary(testCases);
                    return performClustering(summary, testCases, jsonTool);
                });
    }

    /**
     * Загружает тест-кейсы проекта.
     */
    private Mono<List<TestCase>> loadTestCases(UUID projectId) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .doOnNext(testCases -> log.debug("Loaded {} test cases for clustering", testCases.size()));
    }

    /**
     * Строит сводку тест-кейсов для промпта.
     */
    private String buildTestCasesSummary(List<TestCase> testCases) {
        StringBuilder sb = new StringBuilder();
        sb.append("ID | Название | Тип | Приоритет | Описание\n");
        sb.append("-".repeat(80)).append("\n");

        for (TestCase tc : testCases) {
            sb.append(String.format("%s | %s | %s | %s | %s\n",
                    tc.getId(),
                    truncate(tc.getTitle(), 50),
                    tc.getType(),
                    tc.getPriority(),
                    truncate(tc.getDescription(), 100)
            ));
        }

        return sb.toString();
    }

    /**
     * Выполняет кластеризацию через LLM.
     */
    private Mono<Result> performClustering(String summary, List<TestCase> testCases, JsonExtractionTool jsonTool) {
        String prompt = buildClusteringPrompt(summary, testCases.size());

        return llmClient.call(prompt)
                .flatMap(response -> jsonTool.execute(JsonExtractionTool.Input.parseToMap(response)))
                .map(jsonOutput -> {
                    if (!jsonOutput.success()) {
                        return Result.error("Failed to parse clustering result: " + jsonOutput.error());
                    }
                    return buildResult(testCases, jsonOutput.map());
                })
                .onErrorResume(e -> {
                    log.warn("Clustering failed", e);
                    return Mono.just(Result.error("Clustering failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для кластеризации.
     */
    private String buildClusteringPrompt(String summary, int count) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - сгруппировать тест-кейсы по семантической схожести.\n\n");

        prompt.append("## Тест-кейсы (").append(count).append(" шт.):\n");
        prompt.append("```\n").append(summary).append("```\n\n");

        prompt.append("## Задача:\n");
        prompt.append("Сгруппируй тест-кейсы в кластеры по функциональным областям и типам тестирования.\n\n");

        prompt.append("## Формат ответа (строго JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"clusters\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"name\": \"Название кластера\",\n");
        prompt.append("      \"description\": \"Описание кластера\",\n");
        prompt.append("      \"testCaseIds\": [\"uuid1\", \"uuid2\"],\n");
        prompt.append("      \"commonTheme\": \"Общая тема\",\n");
        prompt.append("      \"testTypes\": [\"POSITIVE\", \"NEGATIVE\"],\n");
        prompt.append("      \"priority\": \"HIGH\"\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"clusterCount\": 5,\n");
        prompt.append("  \"outliers\": [\"uuid1\"],\n");
        prompt.append("  \"avgClusterSize\": 10,\n");
        prompt.append("  \"recommendations\": [\"Рекомендации по оптимизации\"]\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("### Правила кластеризации:\n");
        prompt.append("1. Группируй по функциональным областям (авторизация, каталог, корзина и т.д.)\n");
        prompt.append("2. Учитывай тип тестирования (позитивный, негативный, граничный)\n");
        prompt.append("3. Выделяй кластеры с 3-15 тест-кейсами\n");
        prompt.append("4. Тест-кейсы не попавшие ни в один кластер - в outliers\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private Result buildResult(List<TestCase> testCases, Map<String, Object> map) {
        List<Cluster> clusters = new ArrayList<>();
        List<String> outliers = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();

        // Парсим кластеры
        Object clustersObj = map.get("clusters");
        if (clustersObj instanceof List<?> clustersList) {
            for (Object clusterObj : clustersList) {
                if (clusterObj instanceof Map<?, ?> clusterMap) {
                    Cluster cluster = parseCluster(clusterMap);
                    if (cluster != null) {
                        clusters.add(cluster);
                    }
                }
            }
        }

        // Парсим outliers
        Object outliersObj = map.get("outliers");
        if (outliersObj instanceof List<?> outliersList) {
            for (Object id : outliersList) {
                outliers.add(id.toString());
            }
        }

        // Парсим рекомендации
        Object recsObj = map.get("recommendations");
        if (recsObj instanceof List<?> recsList) {
            for (Object rec : recsList) {
                recommendations.add(rec.toString());
            }
        }

        int clusterCount = clusters.size();
        int avgClusterSize = clusterCount > 0
                ? (int) clusters.stream().mapToInt(c -> c.testCaseIds().size()).average().orElse(0)
                : 0;

        return new Result(
                true,
                null,
                testCases.get(0).getProjectId(),
                testCases.size(),
                clusterCount,
                clusters,
                outliers,
                avgClusterSize,
                recommendations,
                map
        );
    }

    /**
     * Парсит кластер из Map.
     */
    @SuppressWarnings("unchecked")
    private Cluster parseCluster(Map<?, ?> map) {
        try {
            String name = (String) map.get("name");
            String description = (String) map.get("description");
            String commonTheme = (String) map.get("commonTheme");
            String priority = (String) map.get("priority");

            List<String> testCaseIds = new ArrayList<>();
            Object idsObj = map.get("testCaseIds");
            if (idsObj instanceof List<?> idsList) {
                for (Object id : idsList) {
                    testCaseIds.add(id.toString());
                }
            }

            List<String> testTypes = new ArrayList<>();
            Object typesObj = map.get("testTypes");
            if (typesObj instanceof List<?> typesList) {
                for (Object type : typesList) {
                    testTypes.add(type.toString());
                }
            }

            return new Cluster(name, description, testCaseIds, commonTheme, testTypes, priority);
        } catch (Exception e) {
            log.warn("Failed to parse cluster", e);
            return null;
        }
    }

    private String truncate(String str, int maxLength) {
        if (str == null) return "";
        return str.length() > maxLength ? str.substring(0, maxLength) + "..." : str;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст кластеризации.
     */
    public record Context(
            UUID projectId,
            int minClusterSize,
            int maxClusterSize,
            boolean includeOutliers
    ) {
        public static Context forProject(UUID projectId) {
            return new Context(projectId, 3, 15, true);
        }

        public static Context withConstraints(UUID projectId, int minSize, int maxSize) {
            return new Context(projectId, minSize, maxSize, true);
        }
    }

    /**
     * Результат кластеризации.
     */
    public record Result(
            boolean success,
            String error,
            UUID projectId,
            int totalTestCases,
            int clusterCount,
            List<Cluster> clusters,
            List<String> outliers,
            int avgClusterSize,
            List<String> recommendations,
            Map<String, Object> details
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, 0, 0, List.of(), List.of(), 0, List.of(), Map.of());
        }

        public boolean hasOutliers() {
            return outliers != null && !outliers.isEmpty();
        }

        public int outliersCount() {
            return outliers != null ? outliers.size() : 0;
        }

        public Optional<Cluster> findCluster(String testCaseId) {
            return clusters.stream()
                    .filter(c -> c.testCaseIds().contains(testCaseId))
                    .findFirst();
        }
    }

    /**
     * Информация о кластере.
     */
    public record Cluster(
            String name,
            String description,
            List<String> testCaseIds,
            String commonTheme,
            List<String> testTypes,
            String priority
    ) {
        public int size() {
            return testCaseIds != null ? testCaseIds.size() : 0;
        }

        public boolean contains(String testCaseId) {
            return testCaseIds != null && testCaseIds.contains(testCaseId);
        }
    }
}