package com.svedentsov.rag.tms.agent.execution;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.tms.agent.support.AgentResultBuilder;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Базовый абстрактный класс для стратегий выполнения.
 * <p>
 * Предоставляет общий функционал:
 * - Разрешение имён skills из контекста
 * - Построение результатов
 * - Обработка ошибок
 * <p>
 * Выполнение skills делегируется SkillExecutor.
 */
@Slf4j
public abstract class AbstractExecutionStrategy implements ExecutionStrategy {

    // ==================== Skill Name Resolution ====================

    /**
     * Извлекает имя skill из контекста.
     */
    protected String resolveSkillName(AgentContext context, List<String> defaultSkills) {
        String skillName = (String) context.getInput("skillName");
        if (skillName == null) {
            skillName = (String) context.getInput("analysisType");
        }

        // Если skillName не указан явно, выбираем на основе режима (mode)
        if (skillName == null && defaultSkills != null && !defaultSkills.isEmpty()) {
            String mode = (String) context.getInput("mode");
            if (mode != null) {
                skillName = switch (mode.toUpperCase()) {
                    case "MATCH" -> defaultSkills.stream()
                            .filter(s -> s.contains("matching") || s.contains("match"))
                            .findFirst()
                            .orElse(defaultSkills.get(0));
                    case "EXTRACT" -> defaultSkills.stream()
                            .filter(s -> s.contains("extraction") || s.contains("extract"))
                            .findFirst()
                            .orElse(defaultSkills.get(0));
                    default -> defaultSkills.get(0);
                };
            } else {
                skillName = defaultSkills.get(0);
            }
        }
        return skillName;
    }

    /**
     * Извлекает список имён skills из контекста.
     */
    @SuppressWarnings("unchecked")
    protected List<String> resolveSkillNames(AgentContext context, List<String> defaultSkills) {
        List<String> skillNames = (List<String>) context.getInput("skillNames");
        if (skillNames == null) {
            skillNames = (List<String>) context.getInput("analysisTypes");
        }
        if (skillNames == null || skillNames.isEmpty()) {
            skillNames = defaultSkills != null ? defaultSkills : List.of();
        }
        return skillNames;
    }

    // ==================== Result Building ====================

    /**
     * Строит результат выполнения.
     */
    protected AgentResult buildResult(
            String agentName,
            java.util.UUID testCaseId,
            java.util.UUID projectId,
            Map<String, Object> results,
            ExecutionMode mode) {

        Map<String, Object> summary = buildSummary(results);
        summary.put("mode", mode.name());
        summary.put("agentName", agentName);

        AgentResultBuilder builder = AgentResultBuilder.create(agentName)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .data("mode", mode.name())
                .data("skills", results.keySet())
                .data("results", results)
                .data("summary", summary)
                .analyzedAt();

        addMetricsFromSummary(summary, builder);

        return builder.buildWithTiming();
    }

    /**
     * Строит сводку результатов.
     */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> buildSummary(Map<String, Object> results) {
        Map<String, Object> summary = new LinkedHashMap<>();
        int successCount = 0;
        int errorCount = 0;

        for (Map.Entry<String, Object> entry : results.entrySet()) {
            Object result = entry.getValue();

            if (result instanceof Map) {
                Map<String, Object> resultMap = (Map<String, Object>) result;
                if (resultMap.containsKey("error")) {
                    errorCount++;
                } else {
                    successCount++;
                    extractKeyMetrics(entry.getKey(), resultMap, summary);
                }
            } else {
                successCount++;
            }
        }

        summary.put("successCount", successCount);
        summary.put("errorCount", errorCount);
        summary.put("totalSkills", results.size());

        return summary;
    }

    /**
     * Извлекает ключевые метрики из результата skill.
     */
    protected void extractKeyMetrics(String skillName, Map<String, Object> result, Map<String, Object> summary) {
        String lower = skillName.toLowerCase();

        if (lower.contains("priority")) {
            copyToSummary(result, summary, "suggestedPriority", "contentScore", "businessImpact");
        } else if (lower.contains("review") || lower.contains("quality")) {
            copyToSummary(result, summary, "qualityScore", "qualityCategory", "issues");
        } else if (lower.contains("tag")) {
            copyToSummary(result, summary, "suggestedTags", "newTags", "tagCategories");
        } else if (lower.contains("similarity")) {
            copyToSummary(result, summary, "similarCasesCount", "highSimilarityCount", "potentialDuplicates");
        } else if (lower.contains("dedup")) {
            copyToSummary(result, summary, "duplicateCount", "potentialCount", "needsAction");
        } else if (lower.contains("cluster")) {
            copyToSummary(result, summary, "clusterCount", "avgClusterSize", "outliersCount");
        } else if (lower.contains("generation")) {
            copyToSummary(result, summary, "totalCount", "positiveCount", "negativeCount", "edgeCaseCount");
        }
    }

    private void copyToSummary(Map<String, Object> source, Map<String, Object> target, String... keys) {
        for (String key : keys) {
            if (source.containsKey(key) && !target.containsKey(key)) {
                target.put(key, source.get(key));
            }
        }
    }

    private void addMetricsFromSummary(Map<String, Object> summary, AgentResultBuilder builder) {
        for (Map.Entry<String, Object> entry : summary.entrySet()) {
            if (entry.getValue() instanceof Number) {
                builder.metric(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * Создаёт результат ошибки.
     */
    protected AgentResult errorResult(String agentName, String message) {
        return AgentResult.failure(agentName, message);
    }
}
