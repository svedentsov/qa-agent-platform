package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

import java.util.List;
import java.util.Locale;

/**
 * Safety-only policy for controlled stop decisions in the runtime loop.
 */
final class AgentRuntimeLoopDirectivePolicy {

    private final AgentWorkflowProperties workflowProperties;

    AgentRuntimeLoopDirectivePolicy(AgentWorkflowProperties workflowProperties) {
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
    }

    boolean shouldFinishWithoutWorkflowFallback(AgentRuntimeState state) {
        if (!workflowProperties.isRuntimeModelPlannerEnabled()
                || state == null
                || state.iteration() > 0
                || state.observations() == null
                || !state.observations().isEmpty()
                || state.request() == null) {
            return false;
        }
        UniversalRequest request = state.request();
        return isEmpty(request.agentMentions())
                && isEmpty(request.fileIds())
                && isEmpty(request.knowledgePageIds())
                && !hasExternalSideEffectIntent(request.query())
                && !looksLikeExplicitRuntimeCall(request.query());
    }

    private boolean hasExternalSideEffectIntent(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("delete")
                || normalized.contains("remove")
                || normalized.contains("archive")
                || normalized.contains("create jira")
                || normalized.contains("create ticket")
                || normalized.contains("apply change")
                || normalized.contains("update field")
                || normalized.contains("удали")
                || normalized.contains("архив")
                || normalized.contains("создай задачу")
                || normalized.contains("создай тикет")
                || normalized.contains("измени поле");
    }

    private boolean looksLikeExplicitRuntimeCall(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.startsWith("/")
                || normalized.contains("call agent")
                || normalized.contains("delegate task")
                || normalized.contains("session_search")
                || normalized.contains("skill_view")
                || normalized.contains("run pipeline")
                || normalized.contains("вызови агента")
                || normalized.contains("делегируй")
                || normalized.contains("поиск по сессии");
    }

    private boolean isEmpty(List<?> values) {
        return values == null || values.isEmpty();
    }
}
