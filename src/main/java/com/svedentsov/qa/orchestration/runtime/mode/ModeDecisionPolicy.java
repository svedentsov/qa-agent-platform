package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.EnumSet;
import java.util.Set;

/**
 * Ограничивает типы решений, которые planner может вернуть в рамках режима.
 *
 * <p>Эта политика должна применяться до передачи native tool schema модели и повторно
 * перед исполнением решения. Prompt не является достаточной защитой: запрещенный тип
 * решения должен отсутствовать в schema и отклоняться executor-слоем.</p>
 */
public record ModeDecisionPolicy(
    Set<AgentRuntimeDecisionType> allowedDecisionTypes,
    Set<AgentRuntimeDecisionType> deniedDecisionTypes
) {

    public ModeDecisionPolicy {
        allowedDecisionTypes = immutableEnumSet(allowedDecisionTypes);
        deniedDecisionTypes = immutableEnumSet(deniedDecisionTypes);
    }

    public static ModeDecisionPolicy allowAll() {
        return new ModeDecisionPolicy(EnumSet.allOf(AgentRuntimeDecisionType.class), Set.of());
    }

    public static ModeDecisionPolicy allow(Set<AgentRuntimeDecisionType> allowedDecisionTypes) {
        return new ModeDecisionPolicy(allowedDecisionTypes, Set.of());
    }

    public boolean allows(AgentRuntimeDecisionType type) {
        if (type == null || deniedDecisionTypes.contains(type)) {
            return false;
        }
        return allowedDecisionTypes.isEmpty() || allowedDecisionTypes.contains(type);
    }

    private static Set<AgentRuntimeDecisionType> immutableEnumSet(Set<AgentRuntimeDecisionType> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(EnumSet.copyOf(values));
    }
}
