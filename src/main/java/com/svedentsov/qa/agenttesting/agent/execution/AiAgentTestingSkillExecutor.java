package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.config.AiAgentTestingExecutionProperties;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkill;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillRegistry;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Slf4j
public class AiAgentTestingSkillExecutor {

    private static final int HISTORY_KEY_LIMIT = 50;

    private final AiAgentTestingSkillRegistry skillRegistry;
    private final AiAgentTestingExecutionProperties executionProperties;

    public AiAgentTestingSkillExecutor(
            AiAgentTestingSkillRegistry skillRegistry,
            AiAgentTestingExecutionProperties executionProperties
    ) {
        this.skillRegistry = skillRegistry;
        this.executionProperties = executionProperties;
    }

    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, String skillName) {
        if (skillName == null || skillName.isBlank()) {
            log.warn("Попытка выполнить навык тестирования ИИ-агентов с пустым именем");
            return Mono.just(AiAgentTestingSkillResult.failure("unnamed", "Требуется имя навыка"));
        }

        return skillRegistry.find(skillName)
                .map(skill -> execute(context, skill))
                .orElseGet(() -> {
                    log.warn("Навык тестирования ИИ-агентов '{}' не найден", skillName);
                    return Mono.just(AiAgentTestingSkillResult.failure(skillName, "Навык не найден"));
                });
    }

    public Mono<List<AiAgentTestingSkillResult>> executeSequential(
            AiAgentTestingContext context,
            List<String> skillNames,
            boolean failFast
    ) {
        List<String> names = executableNames(skillNames);
        if (names.isEmpty()) {
            return Mono.just(List.of(AiAgentTestingSkillResult.failure(
                    "sequential-execution",
                    "Не найдены исполняемые навыки для последовательного выполнения"
            )));
        }

        log.info("Последовательная стратегия тестирования ИИ-агентов выполняет навыков: {}", names.size());
        return executeSequential(context, names, failFast, 0, new ArrayList<>());
    }

    public Mono<List<AiAgentTestingSkillResult>> executeParallel(
            AiAgentTestingContext context,
            List<String> skillNames
    ) {
        List<String> names = executableNames(skillNames);
        if (names.isEmpty()) {
            return Mono.just(List.of(AiAgentTestingSkillResult.failure(
                    "parallel-execution",
                    "Не найдены исполняемые навыки для параллельного выполнения"
            )));
        }

        int maxParallel = Math.max(1, Math.min(executionProperties.maxParallelSkillsOrDefault(), names.size()));
        log.info("Параллельная стратегия тестирования ИИ-агентов выполняет навыков: {}, параллелизм: {}", names.size(), maxParallel);
        return Flux.fromIterable(names)
                .flatMap(name -> execute(context, name), maxParallel)
                .collectList();
    }

    public Optional<String> firstExecutable(List<String> skillNames) {
        return executableNames(skillNames).stream().findFirst();
    }

    public List<String> sortedAvailableSkillNames() {
        return skillRegistry.names().stream().sorted().toList();
    }

    public boolean findPresent(String skillName) {
        return skillRegistry.has(skillName);
    }

    public boolean canExecute(String skillName) {
        return skillRegistry.canExecute(skillName);
    }

    private Mono<List<AiAgentTestingSkillResult>> executeSequential(
            AiAgentTestingContext context,
            List<String> names,
            boolean failFast,
            int index,
            List<AiAgentTestingSkillResult> alreadyExecuted
    ) {
        if (index >= names.size()) {
            return Mono.just(List.copyOf(alreadyExecuted));
        }

        String name = names.get(index);
        return execute(context, name)
                .map(result -> {
                    List<AiAgentTestingSkillResult> next = new ArrayList<>(alreadyExecuted);
                    next.add(result);
                    return next;
                })
                .flatMap(resultList -> {
                    if (failFast && !resultList.isEmpty() && !resultList.get(resultList.size() - 1).success()) {
                        return Mono.just(resultList);
                    }
                    AiAgentTestingSkillResult lastResult = resultList.get(resultList.size() - 1);
                    AiAgentTestingContext enriched = enrichContextWithResult(context, index + 1, lastResult, resultList);
                    return executeSequential(enriched, names, failFast, index + 1, resultList);
                })
                .onErrorResume(error -> {
                    log.error("Последовательное выполнение тестирования AI-агентов завершилось ошибкой для навыка '{}': {}",
                            name,
                            error.getMessage(),
                            error
                    );
                    List<AiAgentTestingSkillResult> errorResult = new ArrayList<>(alreadyExecuted);
                    errorResult.add(AiAgentTestingSkillResult.failure(name, "Последовательное выполнение завершилось ошибкой: " + error.getMessage()));
                    return Mono.just(errorResult);
                });
    }

    private AiAgentTestingContext enrichContextWithResult(
            AiAgentTestingContext context,
            int stepIndex,
            AiAgentTestingSkillResult result,
            List<AiAgentTestingSkillResult> executed
    ) {
        if (!Boolean.TRUE.equals(executionProperties.sequentialContextEnrichment())) {
            return context;
        }

        Map<String, Object> existingHistory = context.metadata() instanceof Map<String, Object> ? context.metadata() : Map.of();
        List<Map<String, Object>> history = extractHistory(existingHistory.get("executionHistory"));

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("step", stepIndex);
        step.put("skillName", result.skillName());
        step.put("success", result.success());
        step.put("score", result.score());
        step.put("summary", result.summary());
        step.put("analyzedAt", result.analyzedAt());
        step.put("executedCount", executed.size());

        Map<String, Object> details = result.details() == null ? Map.of() : result.details();
        step.put("details", details);

        history.add(step);
        if (history.size() > executionProperties.sequentialHistoryLimitOrDefault()) {
            history = history.subList(history.size() - executionProperties.sequentialHistoryLimitOrDefault(), history.size());
        }
        if (history.size() > HISTORY_KEY_LIMIT) {
            history = history.subList(history.size() - HISTORY_KEY_LIMIT, history.size());
        }

        Map<String, Object> additions = Map.of(
                "executionHistory", history,
                "lastSkill", result.skillName(),
                "lastResultAnalyzedAt", result.analyzedAt() == null ? null : result.analyzedAt().toString(),
                "sequentialStepsCompleted", executed.size()
        );

        return context.withMetadata(additions);
    }

    private List<Map<String, Object>> extractHistory(Object value) {
        if (!(value instanceof List<?> values)) {
            return new ArrayList<>();
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Object candidate : values) {
            if (candidate instanceof Map<?, ?> map) {
                Map<String, Object> entry = new LinkedHashMap<>();
                map.forEach((key, mapValue) -> entry.put(String.valueOf(key), mapValue));
                list.add(entry);
            }
        }
        return list;
    }

    private Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, AiAgentTestingSkill skill) {
        Objects.requireNonNull(skill, "skill");

        Set<String> missingTools = skillRegistry.missingTools(skill.getName());
        if (!missingTools.isEmpty()) {
            log.warn("Невозможно выполнить навык '{}': отсутствуют инструменты {}", skill.getName(), missingTools);
            return Mono.just(AiAgentTestingSkillResult.failure(
                    skill.getName(),
                    "Отсутствуют инструменты: " + missingTools
            ));
        }

        log.info("Тестирование AI-агентов начинает выполнение навыка '{}' в {}", skill.getName(), OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS));

        Mono<AiAgentTestingSkillResult> result = skill.execute(context, skillRegistry.toolsFor(skill.getName()));

        result = applyExecutionTimeout(skill.getName(), result);
        result = applyRetries(skill.getName(), result);

        return result.onErrorResume(error -> {
            log.error("Выполнение навыка тестирования AI-агентов '{}' завершилось ошибкой", skill.getName(), error);
            return Mono.just(AiAgentTestingSkillResult.failure(
                    skill.getName(),
                    "Выполнение завершилось ошибкой: " + error.getMessage()
            ));
        });
    }

    private Mono<AiAgentTestingSkillResult> applyExecutionTimeout(
            String skillName,
            Mono<AiAgentTestingSkillResult> result
    ) {
        if (executionProperties.skillTimeout() == null || executionProperties.skillTimeout().isZero() || executionProperties.skillTimeout().isNegative()) {
            return result;
        }
        return result.timeout(executionProperties.skillTimeout())
                .doOnError(error -> log.warn("Истекло время выполнения навыка тестирования AI-агентов '{}' после {}", skillName, executionProperties.skillTimeout()));
    }

    private Mono<AiAgentTestingSkillResult> applyRetries(String skillName, Mono<AiAgentTestingSkillResult> result) {
        int attempts = executionProperties.maxRetryAttemptsOrDefault();
        if (attempts <= 1) {
            return result;
        }

        return result.retryWhen(
                Retry.backoff(attempts - 1, executionProperties.retryBackoff())
                        .doBeforeRetry(signal ->
                                log.warn("AI Agent Testing skill '{}' retrying, attempt {}",
                                        skillName,
                                        signal.totalRetriesInARow() + 1)
                        )
                        .onRetryExhaustedThrow((retrySpec, signal) -> signal.failure())
        );
    }

    private List<String> executableNames(List<String> skillNames) {
        return safeNames(skillNames).stream()
                .filter(skillRegistry::has)
                .filter(skillRegistry::canExecute)
                .distinct()
                .toList();
    }

    private List<String> safeNames(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(name -> !name.isBlank())
                .toList();
    }
}
