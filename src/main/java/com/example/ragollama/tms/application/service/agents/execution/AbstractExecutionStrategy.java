package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.AgentResultBuilder;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Базовый абстрактный класс для стратегий выполнения.
 * <p>
 * Предоставляет общий функционал:
 * - Выполнение skills
 * - Построение результатов
 * - Обработка ошибок
 */
@Slf4j
public abstract class AbstractExecutionStrategy implements ExecutionStrategy {

    // ==================== Skill Execution ====================

    /**
     * Выполняет skill по имени с использованием контекста от агента.
     */
    @SuppressWarnings("unchecked")
    protected Mono<Object> executeSkill(
            String skillName,
            AgentContext agentContext,
            ExecutionConfig config,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        AgentSkill<?, ?> rawSkill = skillRegistry.get(skillName);
        if (rawSkill == null) {
            log.warn("Skill not found: {}", skillName);
            return Mono.just(Map.of("error", "Skill not found: " + skillName));
        }

        // Используем метод агента для создания правильного контекста
        Object skillContext;
        if (config.agent() != null) {
            skillContext = config.agent().createSkillContext(
                    skillName, agentContext, config.testCaseId(), config.projectId());
        } else {
            // Fallback - создаём Map
            skillContext = createSkillContextFallback(agentContext, config.testCaseId(), config.projectId());
        }

        try {
            AgentSkill<Object, Object> skill = (AgentSkill<Object, Object>) rawSkill;
            
            Set<String> requiredTools = skill.getRequiredTools();
            Map<String, AgentTool<?, ?>> availableTools = filterTools(requiredTools, toolRegistry);
            
            return skill.execute(skillContext, availableTools)
                    .onErrorResume(e -> {
                        log.error("Skill {} execution failed: {}", skillName, e.getMessage());
                        return Mono.just(Map.of("error", e.getMessage()));
                    });
        } catch (ClassCastException e) {
            log.error("Skill context type mismatch for skill '{}': {}", skillName, e.getMessage());
            return Mono.just(Map.of("error", "Skill context type mismatch: " + skillName));
        }
    }

    /**
     * Fallback-метод для создания контекста, если агент недоступен.
     */
    protected Map<String, Object> createSkillContextFallback(
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        Map<String, Object> skillContext = new HashMap<>();

        if (testCaseId != null) {
            skillContext.put("testCaseId", testCaseId);
        }
        if (projectId != null) {
            skillContext.put("projectId", projectId);
        }

        if (context.payload() != null) {
            context.payload().forEach((key, value) -> {
                if (!skillContext.containsKey(key)) {
                    skillContext.put(key, value);
                }
            });
        }

        return skillContext;
    }

    /**
     * Фильтрует доступные tools на основе требуемых.
     */
    protected Map<String, AgentTool<?, ?>> filterTools(
            Set<String> requiredToolNames,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        
        if (requiredToolNames == null || requiredToolNames.isEmpty()) {
            return Map.of();
        }

        Map<String, AgentTool<?, ?>> filtered = new HashMap<>();
        for (String toolName : requiredToolNames) {
            AgentTool<?, ?> tool = toolRegistry.get(toolName);
            if (tool != null) {
                filtered.put(toolName, tool);
            }
        }
        return filtered;
    }

    /**
     * Проверяет наличие skill в реестре.
     */
    protected boolean hasSkill(String skillName, Map<String, AgentSkill<?, ?>> skillRegistry) {
        return skillRegistry != null && skillRegistry.containsKey(skillName);
    }

    /**
     * Проверяет наличие всех требуемых tools для skill.
     */
    protected boolean hasRequiredTools(
            String skillName,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        
        AgentSkill<?, ?> skill = skillRegistry.get(skillName);
        if (skill == null) {
            return false;
        }
        
        Set<String> requiredTools = skill.getRequiredTools();
        if (requiredTools == null || requiredTools.isEmpty()) {
            return true;
        }
        
        return requiredTools.stream().allMatch(toolRegistry::containsKey);
    }

    // ==================== Context Helpers ====================

    /**
     * Извлекает имя skill из контекста.
     */
    protected String resolveSkillName(AgentContext context, List<String> defaultSkills) {
        String skillName = (String) context.getInput("skillName");
        if (skillName == null) {
            skillName = (String) context.getInput("analysisType");
        }
        if (skillName == null && defaultSkills != null && !defaultSkills.isEmpty()) {
            skillName = defaultSkills.get(0);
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

    /**
     * Создаёт контекст для skill.
     */
    protected Map<String, Object> createSkillContext(
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        Map<String, Object> skillContext = new HashMap<>();

        if (testCaseId != null) {
            skillContext.put("testCaseId", testCaseId);
        }
        if (projectId != null) {
            skillContext.put("projectId", projectId);
        }

        // Копируем все параметры из контекста агента
        if (context.payload() != null) {
            context.payload().forEach((key, value) -> {
                if (!skillContext.containsKey(key)) {
                    skillContext.put(key, value);
                }
            });
        }

        return skillContext;
    }

    // ==================== Result Building ====================

    /**
     * Строит результат выполнения.
     */
    protected AgentResult buildResult(
            String agentName,
            UUID testCaseId,
            UUID projectId,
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