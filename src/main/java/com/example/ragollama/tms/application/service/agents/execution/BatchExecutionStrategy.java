package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Стратегия для пакетной обработки.
 * <p>
 * Используется для операций над списком сущностей, например:
 * - Поиск дубликатов среди списка тест-кейсов
 * - Массовый анализ схожести
 * - Пакетная кластеризация
 * <p>
 * Ключевое отличие от других режимов - передаёт testCaseIds в skill context.
 */
@Slf4j
@Component
public class BatchExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.BATCH;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context, ExecutionConfig config, EnrichmentContext enrichmentContext) {

        log.info("BatchExecutionStrategy: executing batch operation for agent {}", config.agentName());

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry = (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry = (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        // Определяем skill для выполнения
        String resolvedSkillName = resolveSkillName(context, config.availableSkills());

        // Если skill не указан явно, используем первый доступный из конфигурации агента
        if (resolvedSkillName == null && config.availableSkills() != null && !config.availableSkills().isEmpty()) {
            resolvedSkillName = config.availableSkills().get(0);
            log.info("BatchExecutionStrategy: No explicit skill specified, using first available: {}", resolvedSkillName);
        }

        if (resolvedSkillName == null) {
            log.warn("BatchExecutionStrategy: No skill found. Available skills: {}, context input keys: {}", config.availableSkills(), context.payload() != null ? context.payload().keySet() : "null");
            return Mono.just(errorResult(config.agentName(), "No skill specified for BATCH mode"));
        }

        final String skillName = resolvedSkillName;

        log.info("BatchExecutionStrategy: using skill {} for batch processing", skillName);

        // Проверяем наличие testCaseIds
        Object testCaseIdsFromInput = context.getInput("testCaseIds");
        log.info("BatchExecutionStrategy: testCaseIds from getInput: {}", testCaseIdsFromInput);

        final Object testCaseIdsObj;
        if (testCaseIdsFromInput == null) {
            log.warn("BatchExecutionStrategy: testCaseIds not found in context, checking payload");
            testCaseIdsObj = context.payload() != null ? context.payload().get("testCaseIds") : null;
            log.info("BatchExecutionStrategy: testCaseIds from payload: {}", testCaseIdsObj);
        } else {
            testCaseIdsObj = testCaseIdsFromInput;
        }

        if (testCaseIdsObj == null) {
            log.error("BatchExecutionStrategy: testCaseIds is null. Context payload: {}", context.payload());
            return Mono.just(errorResult(config.agentName(), "testCaseIds is required for BATCH mode"));
        }

        log.info("BatchExecutionStrategy: processing {} items", testCaseIdsObj instanceof List<?> list ? list.size() : "unknown");

        // Выполняем skill с полным контекстом (включая testCaseIds)
        return executeSkill(skillName, context, config, skillRegistry, toolRegistry)
                .map(skillResult -> {
                    // Преобразуем результат skill в Map для корректной сериализации
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, skillResult);

                    // Извлекаем данные из record-результата для фронтенда
                    Map<String, Object> extractedData = extractRecordData(skillResult);

                    return buildBatchResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            extractedData,
                            ExecutionMode.BATCH
                    );
                })
                .onErrorResume(e -> {
                    log.error("BatchExecutionStrategy failed for skill {}: {}", skillName, e.getMessage(), e);
                    return Mono.just(errorResult(config.agentName(), "Batch execution failed: " + e.getMessage()));
                });
    }

    /**
     * Извлекает данные из record-результата skill.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> extractRecordData(Object skillResult) {
        Map<String, Object> data = new LinkedHashMap<>();

        if (skillResult == null) {
            return data;
        }

        // Если результат уже Map - возвращаем как есть
        if (skillResult instanceof Map) {
            return (Map<String, Object>) skillResult;
        }

        // Для record-типов извлекаем поля через reflection
        try {
            Class<?> clazz = skillResult.getClass();
            if (clazz.isRecord()) {
                for (var component : clazz.getRecordComponents()) {
                    String name = component.getName();
                    Object value = component.getAccessor().invoke(skillResult);
                    data.put(name, value);
                }
            } else {
                // Для обычных классов пытаемся извлечь через геттеры
                for (var method : clazz.getMethods()) {
                    if (method.getName().startsWith("get") && method.getParameterCount() == 0
                            && !method.getName().equals("getClass")) {
                        String name = method.getName().substring(3);
                        name = Character.toLowerCase(name.charAt(0)) + name.substring(1);
                        Object value = method.invoke(skillResult);
                        data.put(name, value);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to extract data from skill result: {}", e.getMessage());
        }

        return data;
    }

    /**
     * Строит результат для BATCH режима с прямым доступом к данным.
     */
    private AgentResult buildBatchResult(
            String agentName,
            java.util.UUID testCaseId,
            java.util.UUID projectId,
            Map<String, Object> results,
            Map<String, Object> extractedData,
            ExecutionMode mode) {

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("mode", mode.name());
        summary.put("agentName", agentName);
        summary.putAll(extractedData);

        var builder = com.example.ragollama.tms.application.service.agents.support.AgentResultBuilder.create(agentName)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .data("mode", mode.name())
                .data("skills", results.keySet())
                .data("results", results)
                .data("summary", summary)
                .analyzedAt();

        // Добавляем все извлечённые данные напрямую в data для фронтенда
        extractedData.forEach(builder::data);

        return builder.buildWithTiming();
    }
}
