package com.example.ragollama.tms.agent.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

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

        SkillExecutor skillExecutor = config.skillExecutor();

        // Выбираем и выполняем соответствующую стратегию
        return switch (strategy.type()) {
            case SINGLE -> executeAsSingle(context, config, strategy, skillExecutor);
            case COMBINED -> executeAsCombined(context, config, strategy, skillExecutor);
            case SEQUENTIAL -> executeAsSequential(context, config, strategy, skillExecutor);
            case BATCH -> executeAsBatch(context, config, skillExecutor);
            default -> executeAsAuto(context, config, skillExecutor);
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
            SkillExecutor skillExecutor) {

        return skillExecutor.executeSingle(strategy.primarySkill(), context, config.agent())
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(strategy.primarySkill(), result.details());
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
            SkillExecutor skillExecutor) {

        List<String> availableSkills = strategy.skills().stream()
                .filter(name -> skillExecutor.hasSkill(name) && skillExecutor.canExecute(name))
                .collect(Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(), "No available skills for COMBINED mode"));
        }

        return skillExecutor.executeParallel(availableSkills, context, config.agent(), config.maxParallelSkills())
                .map(results -> {
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (int i = 0; i < availableSkills.size(); i++) {
                        String skillName = availableSkills.get(i);
                        AgentResult result = results.get(i);
                        combined.put(skillName, result.details() != null ? result.details() : Map.of("error", "Execution failed"));
                    }
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            combined,
                            ExecutionMode.COMBINED
                    );
                });
    }

    /**
     * Выполняет как SEQUENTIAL стратегию.
     */
    private Mono<AgentResult> executeAsSequential(
            AgentContext context,
            ExecutionConfig config,
            AdaptiveStrategy strategy,
            SkillExecutor skillExecutor) {

        List<String> availableSkills = strategy.skills().stream()
                .filter(name -> skillExecutor.hasSkill(name) && skillExecutor.canExecute(name))
                .collect(Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(), "No available skills for SEQUENTIAL mode"));
        }

        return skillExecutor.executeSequential(availableSkills, context, config.agent())
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    if (result.details() != null) {
                        results.put("finalResult", result.details());
                    }
                    results.put("executedSkills", availableSkills);
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            ExecutionMode.SEQUENTIAL
                    );
                });
    }

    /**
     * Выполняет как AUTO стратегию.
     */
    private Mono<AgentResult> executeAsAuto(
            AgentContext context,
            ExecutionConfig config,
            SkillExecutor skillExecutor) {

        // Для AUTO просто выполняем первый доступный skill
        String skillName = config.availableSkills().stream()
                .filter(name -> skillExecutor.hasSkill(name) && skillExecutor.canExecute(name))
                .findFirst()
                .orElse(null);

        if (skillName == null) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found"));
        }

        return skillExecutor.executeSingle(skillName, context, config.agent())
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result.details());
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
            SkillExecutor skillExecutor) {

        // Определяем skill для выполнения
        String skillName = resolveSkillName(context, config.availableSkills());
        if (skillName == null) {
            return Mono.just(errorResult(config.agentName(),
                    "No skill specified for BATCH mode"));
        }

        log.info("AdaptiveExecutionStrategy: BATCH mode using skill {} for agent {}",
                skillName, config.agentName());

        return skillExecutor.executeSingle(skillName, context, config.agent())
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result.details());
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
