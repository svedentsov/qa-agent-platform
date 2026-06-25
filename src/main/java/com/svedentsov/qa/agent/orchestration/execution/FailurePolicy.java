package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class FailurePolicy {

    public static final String WORKFLOW_GOAL_KEY = "workflowGoal";
    public static final String WORKFLOW_RECOVERY_KEY = "workflowRecovery";
    public static final String WORKFLOW_RECOVERY_TRACE_KEY = "workflowRecoveryTrace";
    public static final String WORKFLOW_RECOVERY_ATTEMPTS_KEY = "workflowRecoveryAttempts";
    public static final String LAST_FAILURE_REPORT_KEY = "lastWorkflowFailureReport";

    private static final String AGENT_MODE = "AGENT";
    private static final String OUTPUT_CONTRACT_PREFIX = "Agent output contract violation";

    private final AgentExecutionSafetyPolicy safetyPolicy;

    public RecoveryDecision handleFailure(
            ComputableGraph.Node node,
            AgentResult result,
            ExecutionState state,
            AgentDefinition definition,
            FailureOrigin origin
    ) {
        FailureOrigin effectiveOrigin = effectiveOrigin(result, origin);
        RecoverySettings settings = resolveSettings(state);
        boolean replanEligible = canReplan(settings, state, definition, effectiveOrigin);
        int attempt = nextAttemptNumber(state);
        WorkflowFailureReport report = report(node, result, effectiveOrigin.name(), false, replanEligible, attempt);

        if (replanEligible && consumeAttempt(state)) {
            appendTrace(state, report, RecoveryAction.REPLAN);
            return new RecoveryDecision(RecoveryAction.REPLAN, result, report);
        }

        appendTrace(state, report, RecoveryAction.STOP);
        return new RecoveryDecision(RecoveryAction.STOP, result, report);
    }

    public RecoveryDecision handleException(
            ComputableGraph.Node node,
            Throwable error,
            ExecutionState state,
            AgentDefinition definition
    ) {
        RecoverySettings settings = resolveSettings(state);
        boolean retryable = isTransient(error) && canRetry(settings, definition);
        int attempt = nextAttemptNumber(state);
        WorkflowFailureReport report = report(node, error, retryable, false, attempt);
        AgentResult failure = exceptionFailureResult(node, error, report);

        if (retryable && consumeAttempt(state)) {
            appendTrace(state, report, RecoveryAction.RETRY);
            return new RecoveryDecision(RecoveryAction.RETRY, failure, report);
        }

        appendTrace(state, report, RecoveryAction.STOP);
        return new RecoveryDecision(RecoveryAction.STOP, failure, report);
    }

    private boolean canRetry(RecoverySettings settings, AgentDefinition definition) {
        return settings.enabled()
                && settings.retryTransientErrors()
                && !requiresControlledExecution(definition)
                && hasRemainingAttempts(settings);
    }

    private boolean canReplan(
            RecoverySettings settings,
            ExecutionState state,
            AgentDefinition definition,
            FailureOrigin origin
    ) {
        return settings.enabled()
                && settings.replanOnPlanErrors()
                && hasWorkflowGoal(state)
                && !requiresControlledExecution(definition)
                && hasRemainingAttempts(settings)
                && (origin == FailureOrigin.PREFLIGHT || origin == FailureOrigin.OUTPUT_CONTRACT);
    }

    private boolean consumeAttempt(ExecutionState state) {
        Map<String, Object> context = context(state);
        RecoverySettings settings = resolveSettings(state);
        int current = currentAttempts(context);
        if (current >= settings.maxAttempts()) {
            return false;
        }
        context.put(WORKFLOW_RECOVERY_ATTEMPTS_KEY, current + 1);
        return true;
    }

    private boolean hasRemainingAttempts(RecoverySettings settings) {
        return settings.currentAttempts() < settings.maxAttempts();
    }

    private boolean requiresControlledExecution(AgentDefinition definition) {
        return definition != null && safetyPolicy.requiresControlledExecution(definition);
    }

    private boolean hasWorkflowGoal(ExecutionState state) {
        Object value = context(state).get(WORKFLOW_GOAL_KEY);
        return value != null && !String.valueOf(value).isBlank();
    }

    private FailureOrigin effectiveOrigin(AgentResult result, FailureOrigin origin) {
        if (result != null && result.summary() != null && result.summary().startsWith(OUTPUT_CONTRACT_PREFIX)) {
            return FailureOrigin.OUTPUT_CONTRACT;
        }
        return origin == null ? FailureOrigin.AGENT_RESULT : origin;
    }

    private WorkflowFailureReport report(
            ComputableGraph.Node node,
            AgentResult result,
            String failureType,
            boolean retryable,
            boolean replanEligible,
            int attempt
    ) {
        return new WorkflowFailureReport(
                node == null ? null : node.id(),
                agentName(node, result == null ? null : result.agentName()),
                failureType,
                result == null || result.summary() == null ? "Agent step failed." : result.summary(),
                result == null || result.details() == null ? Map.of() : result.details(),
                retryable,
                replanEligible,
                attempt,
                OffsetDateTime.now().toString()
        );
    }

    private WorkflowFailureReport report(
            ComputableGraph.Node node,
            Throwable error,
            boolean retryable,
            boolean replanEligible,
            int attempt
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("exceptionClass", error == null ? "unknown" : error.getClass().getName());
        details.put("message", error == null ? "unknown error" : safeMessage(error));
        return new WorkflowFailureReport(
                node == null ? null : node.id(),
                agentName(node, null),
                retryable ? FailureOrigin.TRANSIENT_EXCEPTION.name() : FailureOrigin.EXCEPTION.name(),
                "Agent execution failed: " + (error == null ? "unknown error" : safeMessage(error)),
                details,
                retryable,
                replanEligible,
                attempt,
                OffsetDateTime.now().toString()
        );
    }

    private AgentResult exceptionFailureResult(ComputableGraph.Node node, Throwable error, WorkflowFailureReport report) {
        return new AgentResult(
                agentName(node, null),
                AgentResult.Status.FAILURE,
                "Agent execution failed: " + (error == null ? "unknown error" : safeMessage(error)),
                Map.of("failureReport", report.toMap())
        );
    }

    @SuppressWarnings("unchecked")
    private void appendTrace(ExecutionState state, WorkflowFailureReport report, RecoveryAction action) {
        Map<String, Object> context = context(state);
        Object rawTrace = context.get(WORKFLOW_RECOVERY_TRACE_KEY);
        List<Map<String, Object>> trace = rawTrace instanceof List<?>
                ? new ArrayList<>((List<Map<String, Object>>) rawTrace)
                : new ArrayList<>();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("action", action.name());
        event.put("report", report.toMap());
        trace.add(event);

        context.put(WORKFLOW_RECOVERY_TRACE_KEY, trace);
        context.put(LAST_FAILURE_REPORT_KEY, report.toMap());
    }

    private RecoverySettings resolveSettings(ExecutionState state) {
        Map<String, Object> context = context(state);
        boolean agentMode = isAgentMode(context);
        Object raw = context.get(WORKFLOW_RECOVERY_KEY);
        if (!(raw instanceof Map<?, ?> settings)) {
            boolean enabled = agentMode;
            int currentAttempts = currentAttempts(context);
            return new RecoverySettings(enabled, 1, true, true, currentAttempts);
        }

        boolean enabled = booleanValue(settings.get("enabled"), agentMode);
        int maxAttempts = positiveInt(settings.get("maxAttempts"), 1);
        boolean retryTransientErrors = booleanValue(settings.get("retryTransientErrors"), true);
        boolean replanOnPlanErrors = booleanValue(settings.get("replanOnPlanErrors"), true);
        int currentAttempts = currentAttempts(context);
        return new RecoverySettings(enabled, maxAttempts, retryTransientErrors, replanOnPlanErrors, currentAttempts);
    }

    private boolean isTransient(Throwable error) {
        if (error == null) {
            return false;
        }
        String className = error.getClass().getName().toLowerCase(Locale.ROOT);
        String message = safeMessage(error).toLowerCase(Locale.ROOT);
        return className.contains("timeout")
                || className.contains("connect")
                || className.contains("ioexception")
                || message.contains("timeout")
                || message.contains("temporar")
                || message.contains("connection reset")
                || message.contains("connection refused");
    }

    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private String agentName(ComputableGraph.Node node, String fallback) {
        if (node != null && node.agentName() != null && !node.agentName().isBlank()) {
            return node.agentName();
        }
        return fallback == null || fallback.isBlank() ? "workflow-step" : fallback;
    }

    private int nextAttemptNumber(ExecutionState state) {
        return currentAttempts(context(state)) + 1;
    }

    private int currentAttempts(Map<String, Object> context) {
        Object raw = context.get(WORKFLOW_RECOVERY_ATTEMPTS_KEY);
        if (raw instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        if (raw instanceof String string && !string.isBlank()) {
            try {
                return Math.max(0, Integer.parseInt(string.trim()));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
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
        if (value instanceof Number number && number.intValue() >= 0) {
            return number.intValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                int parsed = Integer.parseInt(string.trim());
                return parsed >= 0 ? parsed : defaultValue;
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private boolean isAgentMode(Map<String, Object> context) {
        Object mode = context.get("mode");
        return mode != null && AGENT_MODE.equalsIgnoreCase(String.valueOf(mode));
    }

    private Map<String, Object> context(ExecutionState state) {
        if (state.getAccumulatedContext() == null) {
            state.setAccumulatedContext(new LinkedHashMap<>());
        }
        return state.getAccumulatedContext();
    }

    public enum FailureOrigin {
        PREFLIGHT,
        OUTPUT_CONTRACT,
        AGENT_RESULT,
        TRANSIENT_EXCEPTION,
        EXCEPTION,
        BUDGET
    }

    public enum RecoveryAction {
        STOP,
        RETRY,
        REPLAN
    }

    public record RecoveryDecision(
            RecoveryAction action,
            AgentResult failureResult,
            WorkflowFailureReport report
    ) {
    }

    private record RecoverySettings(
            boolean enabled,
            int maxAttempts,
            boolean retryTransientErrors,
            boolean replanOnPlanErrors,
            int currentAttempts
    ) {
    }
}
