package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Адаптивная стратегия выполнения.
 * <p>
 * Анализирует контекст запроса и автоматически выбирает оптимальную стратегию:
 * - SINGLE для конкретного запроса (похожие, дубликаты, кластеризация)
 * - COMBINED для анализа и ревью
 * - SEQUENTIAL для интеграций
 * - AUTO для остальных случаев
 */
@Slf4j
@Component
public class AdaptiveExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.ADAPTIVE;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        // Анализируем контекст и определяем стратегию
        AdaptiveStrategy strategy = determineAdaptiveStrategy(context, enrichmentContext, config.availableSkills());

        log.debug("AdaptiveExecutionStrategy: selected strategy {} for agent {}. Reason: {}",
                strategy.type(), config.agentName(), strategy.reason());

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry =
                (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry =
                (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        // Выбираем и выполняем соответствующую стратегию
        return switch (strategy.type()) {
            case SINGLE -> executeAsSingle(context, config, strategy, skillRegistry, toolRegistry);
            case COMBINED -> executeAsCombined(context, config, strategy, skillRegistry, toolRegistry);
            case SEQUENTIAL -> executeAsSequential(context, config, strategy, skillRegistry, toolRegistry);
            case BATCH -> executeAsBatch(context, config, skillRegistry, toolRegistry);
            default -> executeAsAuto(context, config, skillRegistry, toolRegistry);
        };
    }

    /**
     * Определяет адаптивную стратегию на основе анализа контекста.
     */
    private AdaptiveStrategy determineAdaptiveStrategy(
            AgentContext context,
            EnrichmentContext enrichmentContext,
            List<String> availableSkills) {

        String query = enrichmentContext.getUserQuery();
        if (query == null) {
            query = "";
        }
        String lowerQuery = query.toLowerCase();

        // Один конкретный skill
        if (lowerQuery.contains("похож") || lowerQuery.contains("similar")) {
            String skillName = findSkillByKeyword(availableSkills, "similarity");
            if (skillName != null) {
                return new AdaptiveStrategy(ExecutionMode.SINGLE, skillName,
                        List.of(skillName), "Query indicates similarity search");
            }
        }

        if (lowerQuery.contains("дубликат") || lowerQuery.contains("duplicate")) {
            String skillName = findSkillByKeyword(availableSkills, "dedup");
            if (skillName != null) {
                return new AdaptiveStrategy(ExecutionMode.SINGLE, skillName,
                        List.of(skillName), "Query indicates deduplication");
            }
        }

        if (lowerQuery.contains("кластер") || lowerQuery.contains("cluster")) {
            String skillName = findSkillByKeyword(availableSkills, "cluster");
            if (skillName != null) {
                return new AdaptiveStrategy(ExecutionMode.SINGLE, skillName,
                        List.of(skillName), "Query indicates clustering");
            }
        }

        if (lowerQuery.contains("генерир") || lowerQuery.contains("создай") || lowerQuery.contains("generate")) {
            String skillName = findSkillByKeyword(availableSkills, "generation");
            if (skillName != null) {
                return new AdaptiveStrategy(ExecutionMode.SINGLE, skillName,
                        List.of(skillName), "Query indicates generation");
            }
        }

        if (lowerQuery.contains("ревью") || lowerQuery.contains("review") || lowerQuery.contains("качеств")) {
            List<String> qualitySkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("review") ||
                            s.toLowerCase().contains("quality") ||
                            s.toLowerCase().contains("gate"))
                    .collect(Collectors.toList());
            if (!qualitySkills.isEmpty()) {
                return new AdaptiveStrategy(ExecutionMode.COMBINED, qualitySkills.get(0),
                        qualitySkills, "Query indicates quality review");
            }
        }

        if (lowerQuery.contains("анализ") || lowerQuery.contains("analysis")) {
            List<String> analysisSkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("analysis") ||
                            s.toLowerCase().contains("priority") ||
                            s.toLowerCase().contains("tagging"))
                    .collect(Collectors.toList());
            if (!analysisSkills.isEmpty()) {
                return new AdaptiveStrategy(ExecutionMode.COMBINED, analysisSkills.get(0),
                        analysisSkills, "Query indicates analysis");
            }
        }

        if (lowerQuery.contains("jira") || lowerQuery.contains("confluence")) {
            List<String> integrationSkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("jira") ||
                            s.toLowerCase().contains("confluence"))
                    .collect(Collectors.toList());
            if (!integrationSkills.isEmpty()) {
                return new AdaptiveStrategy(ExecutionMode.SEQUENTIAL, integrationSkills.get(0),
                        integrationSkills, "Query indicates integration");
            }
        }

        // По умолчанию - AUTO режим
        return new AdaptiveStrategy(ExecutionMode.AUTO, null, availableSkills, "Default adaptive strategy");
    }

    /**
     * Находит skill по ключевому слову.
     */
    private String findSkillByKeyword(List<String> skills, String keyword) {
        return skills.stream()
                .filter(s -> s.toLowerCase().contains(keyword))
                .findFirst()
                .orElse(null);
    }

    /**
     * Выполняет как SINGLE стратегию.
     */
    private Mono<AgentResult> executeAsSingle(
            AgentContext context,
            ExecutionConfig config,
            AdaptiveStrategy strategy,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillName", strategy.primarySkill());

        AgentContext singleContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        return executeSkill(strategy.primarySkill(), singleContext, config, skillRegistry, toolRegistry)
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(strategy.primarySkill(), result);
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            ExecutionMode.SINGLE
                    );
                })
                .onErrorResume(e -> {
                    log.error("Adaptive SINGLE execution failed for skill {}: {}",
                            strategy.primarySkill(), e.getMessage());
                    return Mono.just(errorResult(config.agentName(),
                            "Skill " + strategy.primarySkill() + " failed: " + e.getMessage()));
                });
    }

    /**
     * Выполняет как COMBINED стратегию.
     */
    private Mono<AgentResult> executeAsCombined(
            AgentContext context,
            ExecutionConfig config,
            AdaptiveStrategy strategy,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillNames", strategy.skills());

        AgentContext combinedContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        List<Mono<Map.Entry<String, Object>>> monos = strategy.skills().stream()
                .filter(name -> isSkillAvailable(name, skillRegistry, toolRegistry))
                .map(skillName -> executeSkill(skillName, combinedContext, config, skillRegistry, toolRegistry)
                        .map(result -> Map.<String, Object>entry(skillName, result))
                        .onErrorResume(e -> {
                            log.warn("Skill {} failed: {}", skillName, e.getMessage());
                            return Mono.just(Map.entry(skillName, (Object) Map.of("error", e.getMessage())));
                        }))
                .collect(Collectors.toList());

        if (monos.isEmpty()) {
            return Mono.just(errorResult(config.agentName(), "No available skills for COMBINED mode"));
        }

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
                        ExecutionMode.COMBINED
                ));
    }

    /**
     * Выполняет как SEQUENTIAL стратегию.
     */
    private Mono<AgentResult> executeAsSequential(
            AgentContext context,
            ExecutionConfig config,
            AdaptiveStrategy strategy,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillNames", strategy.skills());

        AgentContext seqContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        List<String> availableSkills = strategy.skills().stream()
                .filter(name -> isSkillAvailable(name, skillRegistry, toolRegistry))
                .collect(Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(), "No available skills for SEQUENTIAL mode"));
        }

        Mono<Map<String, Object>> pipeline = Mono.just(new LinkedHashMap<String, Object>());
        final AgentContext[] currentAgentContext = new AgentContext[]{seqContext};

        for (String skillName : availableSkills) {
            final String currentSkillName = skillName;

            pipeline = pipeline.flatMap(accumulatedResults ->
                    executeSkill(currentSkillName, currentAgentContext[0], config, skillRegistry, toolRegistry)
                            .map(result -> {
                                accumulatedResults.put(currentSkillName, result);

                                if (result instanceof Map) {
                                    @SuppressWarnings("unchecked")
                                    Map<String, Object> resultMap = (Map<String, Object>) result;
                                    Map<String, Object> newPayload = new HashMap<>(currentAgentContext[0].payload() != null ? currentAgentContext[0].payload() : Map.of());
                                    newPayload.putAll(resultMap);
                                    newPayload.put("previousSkill", currentSkillName);
                                    currentAgentContext[0] = AgentContext.builder().payload(newPayload).build();
                                }

                                return accumulatedResults;
                            })
                            .onErrorResume(e -> {
                                log.warn("Sequential skill {} failed: {}", currentSkillName, e.getMessage());
                                accumulatedResults.put(currentSkillName, Map.of("error", e.getMessage()));
                                return Mono.just(accumulatedResults);
                            })
            );
        }

        return pipeline.map(combined -> buildResult(
                config.agentName(),
                config.testCaseId(),
                config.projectId(),
                combined,
                ExecutionMode.SEQUENTIAL
        ));
    }

    /**
     * Выполняет как AUTO стратегию.
     */
    private Mono<AgentResult> executeAsAuto(
            AgentContext context,
            ExecutionConfig config,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        // Для AUTO просто выполняем первый доступный skill
        String skillName = config.availableSkills().stream()
                .filter(name -> isSkillAvailable(name, skillRegistry, toolRegistry))
                .findFirst()
                .orElse(null);

        if (skillName == null) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found"));
        }

        return executeSkill(skillName, context, config, skillRegistry, toolRegistry)
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result);
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            ExecutionMode.AUTO
                    );
                });
    }

    /**
     * Выполняет как BATCH стратегию.
     */
    private Mono<AgentResult> executeAsBatch(
            AgentContext context,
            ExecutionConfig config,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {

        // Определяем skill для выполнения
        String skillName = resolveSkillName(context, config.availableSkills());
        if (skillName == null) {
            return Mono.just(errorResult(config.agentName(),
                    "No skill specified for BATCH mode"));
        }

        log.info("AdaptiveExecutionStrategy: BATCH mode using skill {} for agent {}",
                skillName, config.agentName());

        // Выполняем skill с полным контекстом (включая testCaseIds)
        return executeSkill(skillName, context, config, skillRegistry, toolRegistry)
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result);
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            ExecutionMode.BATCH
                    );
                })
                .onErrorResume(e -> {
                    log.error("Adaptive BATCH execution failed for skill {}: {}",
                            skillName, e.getMessage());
                    return Mono.just(errorResult(config.agentName(),
                            "Batch execution failed: " + e.getMessage()));
                });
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
     * Запись с информацией об адаптивной стратегии.
     */
    private record AdaptiveStrategy(
            ExecutionMode type,
            String primarySkill,
            List<String> skills,
            String reason
    ) {
    }
}
