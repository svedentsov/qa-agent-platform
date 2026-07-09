package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Политика делегирования между родительской агентской средой и дочерними агентами.
 *
 * <p>Дочерний агент по умолчанию получает роль {@code leaf}: он может решать
 * переданную подзадачу, но не может запускать новые подзадачи, писать память,
 * менять навыки или управлять родительским loop. Это удерживает дерево агентов
 * от неконтролируемого ветвления.</p>
 */
@Component
public class AgentDelegationPolicy {

    public static final String ROLE_KEY = "agentRuntimeDelegationRole";
    public static final String CHILD_ROLE_KEY = "agentRuntimeChildDelegationRole";
    public static final String ALLOWED_TOOLSETS_KEY = "agentRuntimeAllowedToolsets";
    public static final String CHILD_CAN_DELEGATE_KEY = "agentRuntimeChildCanDelegate";
    public static final String CHILD_CAN_WRITE_MEMORY_KEY = "agentRuntimeChildCanWriteMemory";
    public static final String CHILD_CAN_WRITE_SKILLS_KEY = "agentRuntimeChildCanWriteSkills";
    public static final String PARENT_CONTROL_TOOLS_VISIBLE_KEY = "agentRuntimeParentControlToolsVisible";

    public static final String ROLE_LEAF = "leaf";
    public static final String ROLE_ORCHESTRATOR = "orchestrator";

    private static final List<String> LEAF_RESTRICTED_ACTIONS = List.of(
            "delegate",
            "clarify",
            "memory_write",
            "skill_write",
            "parent_control"
    );

    public Optional<AgentRuntimeObservation> denyIfBlocked(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean background,
            boolean parallel
    ) {
        if (!ROLE_LEAF.equals(role(state))) {
            return Optional.empty();
        }
        Map<String, Object> details = AgentDelegationPolicyBlockedTraceDetails.from(
                decision,
                parentExecutionId,
                background,
                parallel,
                LEAF_RESTRICTED_ACTIONS
        ).toMap();
        return Optional.of(new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.FAILURE,
                "Делегирование заблокировано политикой: дочерний агент с ролью leaf не может запускать новые подзадачи.",
                details
        ));
    }

    public Map<String, Object> childContextMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(ROLE_KEY, ROLE_LEAF);
        metadata.put(CHILD_ROLE_KEY, ROLE_LEAF);
        metadata.put(ALLOWED_TOOLSETS_KEY, List.of("read_only_child"));
        metadata.put(CHILD_CAN_DELEGATE_KEY, false);
        metadata.put(CHILD_CAN_WRITE_MEMORY_KEY, false);
        metadata.put(CHILD_CAN_WRITE_SKILLS_KEY, false);
        metadata.put(PARENT_CONTROL_TOOLS_VISIBLE_KEY, false);
        metadata.put("rawPromptIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }

    public Map<String, Object> parentTraceMetadata(boolean background, boolean parallel) {
        return new AgentDelegationParentTraceDetails(background, parallel).toMap();
    }

    private String role(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return ROLE_ORCHESTRATOR;
        }
        Object role = state.context().payload().get(ROLE_KEY);
        String normalized = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(role);
        normalized = normalized == null ? null : normalized.trim();
        return normalized == null || normalized.isBlank() ? ROLE_ORCHESTRATOR : normalized;
    }

}
