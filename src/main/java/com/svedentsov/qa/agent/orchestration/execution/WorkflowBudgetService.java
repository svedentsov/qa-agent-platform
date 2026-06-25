package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

@Component
public class WorkflowBudgetService {

    public static final String WORKFLOW_BUDGET_KEY = "workflowBudget";
    private static final String AGENT_MODE = "AGENT";
    private static final String BUDGET_AGENT = "workflow-budget";

    public Optional<AgentResult> validatePlan(ComputableGraph graph, AgentContext context) {
        WorkflowBudget budget = resolveBudget(context == null ? Map.of() : context.payload());
        if (!budget.enabled()) {
            return Optional.empty();
        }

        int planSize = graph == null || graph.nodes() == null ? 0 : graph.nodes().size();
        if (planSize > budget.maxSteps()) {
            return Optional.of(violation(
                    "Workflow budget exceeded: plan has " + planSize + " steps, max allowed is " + budget.maxSteps(),
                    Map.of(
                            "reason", "maxStepsExceeded",
                            "planSteps", planSize,
                            "maxSteps", budget.maxSteps()
                    )
            ));
        }
        return Optional.empty();
    }

    public Optional<AgentResult> validateBeforeStep(ExecutionState state) {
        if (state == null) {
            return Optional.empty();
        }

        WorkflowBudget budget = resolveBudget(state.getAccumulatedContext());
        if (!budget.enabled()) {
            return Optional.empty();
        }

        if (state.getCurrentStepIndex() >= budget.maxAgentCalls()) {
            return Optional.of(violation(
                    "Workflow budget exceeded: agent call limit " + budget.maxAgentCalls() + " reached",
                    Map.of(
                            "reason", "maxAgentCallsExceeded",
                            "currentStepIndex", state.getCurrentStepIndex(),
                            "maxAgentCalls", budget.maxAgentCalls()
                    )
            ));
        }

        OffsetDateTime createdAt = state.getCreatedAt();
        if (createdAt != null && budget.maxDurationMs() < Long.MAX_VALUE) {
            long elapsedMs = Duration.between(createdAt, OffsetDateTime.now()).toMillis();
            if (elapsedMs > budget.maxDurationMs()) {
                return Optional.of(violation(
                        "Workflow budget exceeded: duration " + elapsedMs + "ms, max allowed is " + budget.maxDurationMs() + "ms",
                        Map.of(
                                "reason", "maxDurationExceeded",
                                "elapsedMs", elapsedMs,
                                "maxDurationMs", budget.maxDurationMs()
                        )
                ));
            }
        }

        return Optional.empty();
    }

    WorkflowBudget resolveBudget(Map<String, Object> context) {
        boolean agentMode = isAgentMode(context);
        Object rawBudget = context == null ? null : context.get(WORKFLOW_BUDGET_KEY);
        if (!(rawBudget instanceof Map<?, ?> budgetMap)) {
            return agentMode ? WorkflowBudget.agentModeDefault() : WorkflowBudget.disabled();
        }

        WorkflowBudget defaults = agentMode ? WorkflowBudget.agentModeDefault() : new WorkflowBudget(true, 20, 20, 300_000);
        boolean enabled = booleanValue(budgetMap.get("enabled"), true);
        if (!enabled) {
            return WorkflowBudget.disabled();
        }
        return new WorkflowBudget(
                true,
                positiveInt(budgetMap.get("maxSteps"), defaults.maxSteps()),
                positiveInt(budgetMap.get("maxAgentCalls"), defaults.maxAgentCalls()),
                positiveLong(firstPresent(budgetMap.get("maxDurationMs"), secondsToMs(budgetMap.get("maxDurationSeconds"))), defaults.maxDurationMs())
        );
    }

    private AgentResult violation(String message, Map<String, Object> details) {
        return new AgentResult(BUDGET_AGENT, AgentResult.Status.FAILURE, message, details);
    }

    private boolean isAgentMode(Map<String, Object> context) {
        Object mode = context == null ? null : context.get("mode");
        return mode != null && AGENT_MODE.equalsIgnoreCase(mode.toString());
    }

    private boolean booleanValue(Object value, boolean defaultValue) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String string && !string.isBlank()) {
            return Boolean.parseBoolean(string);
        }
        return defaultValue;
    }

    private int positiveInt(Object value, int defaultValue) {
        if (value instanceof Number number && number.intValue() > 0) {
            return number.intValue();
        }
        if (value instanceof String string) {
            try {
                int parsed = Integer.parseInt(string.trim());
                return parsed > 0 ? parsed : defaultValue;
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private long positiveLong(Object value, long defaultValue) {
        if (value instanceof Number number && number.longValue() > 0) {
            return number.longValue();
        }
        if (value instanceof String string) {
            try {
                long parsed = Long.parseLong(string.trim());
                return parsed > 0 ? parsed : defaultValue;
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private Object firstPresent(Object preferred, Object fallback) {
        return preferred != null ? preferred : fallback;
    }

    private Long secondsToMs(Object seconds) {
        if (seconds == null) {
            return null;
        }
        long parsed = positiveLong(seconds, -1);
        return parsed > 0 ? parsed * 1_000 : null;
    }
}
