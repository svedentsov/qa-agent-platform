package com.svedentsov.qa.orchestration.runtime.mode;

import java.util.Set;

/**
 * Ограничивает дочерние агентские запуски и фоновые делегации режима.
 *
 * <p>Политика нужна, чтобы режимы планирования не могли неожиданно породить worker-задачи
 * или чрезмерный parallel fan-out. Конкретный executor обязан проверять эти значения перед
 * созданием дочернего контекста или task-board записи.</p>
 */
public record ModeDelegationPolicy(
    boolean enabled,
    int maxParallelDelegations,
    boolean allowBackgroundTasks,
    boolean allowCustomAgentDelegation,
    Set<String> deniedDelegateTargets
) {

    public ModeDelegationPolicy {
        maxParallelDelegations = Math.max(0, maxParallelDelegations);
        deniedDelegateTargets = cleanSet(deniedDelegateTargets);
    }

    public static ModeDelegationPolicy disabled() {
        return new ModeDelegationPolicy(false, 0, false, false, Set.of());
    }

    public static ModeDelegationPolicy standardAgent() {
        return new ModeDelegationPolicy(true, 4, true, false, Set.of());
    }

    public static ModeDelegationPolicy planningOnly(int maxParallelDelegations) {
        return new ModeDelegationPolicy(true, maxParallelDelegations, false, false, Set.of());
    }

    private static Set<String> cleanSet(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return values.stream()
            .filter(value -> value != null && !value.isBlank())
            .map(String::trim)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
