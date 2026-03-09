package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Стратегия автоматического выбора skills на основе контекста.
 * <p>
 * Анализирует контекст запроса и определяет, какие skills нужно выполнить.
 * Использует ключевые слова и тип операции для принятия решения.
 */
@Slf4j
@Component
public class AutoExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.AUTO;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry =
                (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry =
                (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        // Автоматически определяем skills на основе контекста
        List<String> autoSkills = determineAutoSkills(context, config.availableSkills(), skillRegistry, toolRegistry);

        if (autoSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No skills could be automatically determined"));
        }

        log.debug("AutoExecutionStrategy: auto-determined skills: {}", autoSkills);

        // Выполняем как COMBINED с автоматически определёнными skills
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillNames", autoSkills);

        AgentContext modifiedContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        // Создаём обновлённую конфигурацию
        ExecutionConfig modifiedConfig = ExecutionConfig.builder()
                .agentName(config.agentName())
                .testCaseId(config.testCaseId())
                .projectId(config.projectId())
                .availableSkills(autoSkills)
                .skillRegistry(config.skillRegistry())
                .toolRegistry(config.toolRegistry())
                .maxParallelSkills(config.maxParallelSkills())
                .build();

        // Делегируем выполнение CombinedExecutionStrategy
        return executeCombined(modifiedContext, modifiedConfig, skillRegistry, toolRegistry, config.agent());
    }

    /**
     * Определяет skills автоматически на основе контекста.
     */
    private List<String> determineAutoSkills(
            AgentContext context,
            List<String> configuredSkills,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        List<String> skills = new ArrayList<>();
        String query = getQueryFromContext(context);

        for (String skillName : configuredSkills) {
            if (!isSkillAvailable(skillName, skillRegistry, toolRegistry)) {
                continue;
            }

            String lower = skillName.toLowerCase();

            // Приоритет - всегда выполняем если есть testCaseId
            if (lower.contains("priority") && context.getInput("testCaseId") != null) {
                skills.add(skillName);
                continue;
            }

            // Ревью - по флагу или ключевым словам
            if (lower.contains("review") || lower.contains("quality")) {
                Boolean review = (Boolean) context.getInput("review");
                if (Boolean.TRUE.equals(review) || query.contains("ревью") || query.contains("качеств")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Тегирование - по флагу или если нет тегов
            if (lower.contains("tag")) {
                Boolean tagging = (Boolean) context.getInput("tagging");
                @SuppressWarnings("unchecked")
                List<String> existingTags = (List<String>) context.getInput("existingTags");
                if (Boolean.TRUE.equals(tagging) || (existingTags == null || existingTags.isEmpty())) {
                    skills.add(skillName);
                }
                continue;
            }

            // Схожесть/дедупликация - по ключевым словам
            if (lower.contains("similarity") || lower.contains("dedup")) {
                if (query.contains("похож") || query.contains("дубликат") || query.contains("similar")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Кластеризация - по ключевым словам
            if (lower.contains("cluster")) {
                if (query.contains("кластер") || query.contains("групп") || query.contains("cluster")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Генерация - по ключевым словам
            if (lower.contains("generation") || lower.contains("generator")) {
                if (query.contains("генерир") || query.contains("создай") || query.contains("generate")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Интеграции - по ключевым словам
            if (lower.contains("jira") || lower.contains("confluence")) {
                if (query.contains("jira") || query.contains("confluence") ||
                        query.contains("синхрониз") || query.contains("экспорт")) {
                    skills.add(skillName);
                }
            }
        }

        // Если ничего не определили, берём первый доступный
        if (skills.isEmpty() && !configuredSkills.isEmpty()) {
            for (String skillName : configuredSkills) {
                if (isSkillAvailable(skillName, skillRegistry, toolRegistry)) {
                    skills.add(skillName);
                    break;
                }
            }
        }

        return skills;
    }

    /**
     * Извлекает запрос из контекста.
     */
    private String getQueryFromContext(AgentContext context) {
        Object query = context.getInput("query");
        if (query == null) {
            query = context.getInput("userQuery");
        }
        if (query == null) {
            query = context.getInput("question");
        }
        return query != null ? query.toString().toLowerCase() : "";
    }

    /**
     * Проверяет доступность skill.
     */
    private boolean isSkillAvailable(
            String skillName,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        return hasSkill(skillName, skillRegistry) &&
               hasRequiredTools(skillName, skillRegistry, toolRegistry);
    }

    /**
     * Выполняет skills параллельно (аналогично CombinedExecutionStrategy).
     */
    private Mono<AgentResult> executeCombined(
            AgentContext context,
            ExecutionConfig config,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry,
            com.example.ragollama.tms.application.service.agents.UnifiedTmsAgent agent) {

        List<String> skillNames = config.availableSkills();

        // Создаём конфигурацию с агентом
        ExecutionConfig configWithAgent = ExecutionConfig.builder()
                .agentName(config.agentName())
                .testCaseId(config.testCaseId())
                .projectId(config.projectId())
                .availableSkills(skillNames)
                .skillRegistry(config.skillRegistry())
                .toolRegistry(config.toolRegistry())
                .maxParallelSkills(config.maxParallelSkills())
                .agent(agent)
                .build();

        // Выполняем все skills параллельно (контекст создаётся внутри executeSkill через агента)
        List<Mono<Map.Entry<String, Object>>> monos = skillNames.stream()
                .map(skillName -> executeSkill(skillName, context, configWithAgent, skillRegistry, toolRegistry)
                        .map(result -> Map.<String, Object>entry(skillName, result))
                        .onErrorResume(e -> {
                            log.warn("Skill {} failed: {}", skillName, e.getMessage());
                            return Mono.just(Map.entry(skillName, (Object) Map.of("error", e.getMessage())));
                        }))
                .collect(Collectors.toList());

        return Mono.zip(monos, results -> {
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (Object result : results) {
                        @SuppressWarnings("unchecked")
                        Map.Entry<String, Object> entry = (Map.Entry<String, Object>) result;
                        combined.put(entry.getKey(), entry.getValue());
                    }
                    return combined;
                })
                .map(combined -> buildResult(
                        config.agentName(),
                        config.testCaseId(),
                        config.projectId(),
                        combined,
                        getMode()
                ));
    }
}
