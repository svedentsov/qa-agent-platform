package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitSkillViewArguments;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.AgentCapabilityTargetResolver.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DirectAgentInvocationResolver.*;

/** Explicit skill metadata view decisions. */
final class SkillViewDecisionSupport {

    static Optional<AgentRuntimeDecision> explicitSkillView(AgentRuntimeState state, String query) {
        if (!looksLikeExplicitSkillView(query)) {
            return Optional.empty();
        }
        Optional<String> requestedTarget = requestedSkillViewTarget(query);
        Optional<String> resolvedTarget = requestedTarget
            .flatMap(target -> resolveSkillCapability(state, target))
            .or(() -> mentionedSkillCapability(state, query));
        Optional<String> target = resolvedTarget.or(() -> requestedTarget);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> arguments = new LinkedHashMap<>(
            new AgentRuntimeExplicitSkillViewArguments(requestedTarget.orElse(target.get())).toMap()
        );
        arguments.put("policyOverride", "EXPLICIT_SKILL_VIEW_BEFORE_MODEL_PLANNING");
        arguments.put("terminalAnswer", true);
        arguments.put("terminalAnswerReason", "EXPLICIT_SKILL_VIEW_SUCCESS");
        arguments.put("terminalFailureReason", "EXPLICIT_SKILL_VIEW_FAILURE");
        return Optional.of(AgentRuntimeDecision.skillView(
            target.get(),
            arguments,
            "Explicit SKILL_VIEW command should inspect the selected skill before model planning."
        ));
    }
}
