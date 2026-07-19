package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Sole owner of terminal runtime results and their final trace event. */
@Component
class AgentRuntimeCompletionStep {
    private static final String EVENT_FINAL = AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER;

    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentWorkflowProperties properties;

    AgentRuntimeCompletionStep(
            AgentRuntimeLoopTraceSupport traceSupport,
            AgentWorkflowProperties properties
    ) {
        this.traceSupport = traceSupport;
        this.properties = properties;
    }

    <T extends AgentRuntimeResult> Mono<T> verify(T result) {
        if (result == null || result.status() == null) {
            return Mono.error(new IllegalStateException("runtime loop produced no typed result"));
        }
        if (result.status().terminal() == (result.status() == AgentRuntimeStatus.PENDING_APPROVAL)) {
            return Mono.error(new IllegalStateException("runtime status terminality invariant failed"));
        }
        return Mono.just(result);
    }

    Mono<AgentRuntimeResult> cancelled(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            AgentRuntimeControlCommand command,
            String answer
    ) {
        addFinal(trace, "Агентский режим остановлен после управляющей команды.",
                AgentRuntimeControlFinalTraceDetails.from(answer, command).toMap(),
                AgentRuntimeStatus.CANCELLED, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.CANCELLED, List.of());
    }

    Mono<AgentRuntimeResult> controlledStop(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            AgentRuntimeDecision decision
    ) {
        String answer = controlledStopAnswer(decision);
        AgentRuntimeStatus status = controlledStopStatus(decision);
        addFinal(trace, "Агентский режим вернул контролируемый резервный ответ без запуска legacy workflow.",
                AgentConversationLoopTraceDetails.controlledStop(answer).toMap(), status,
                state, agentCalls, decision.providerUsage());
        return result(answer, state, trace, status, List.of());
    }

    Mono<AgentRuntimeResult> finalAnswer(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            AgentRuntimeDecision decision,
            String answer,
            List<UUID> usedEvidenceIds
    ) {
        addFinal(trace, "Агентский режим сформировал итоговый ответ.",
                AgentConversationLoopTraceDetails.answer(answer).toMap(), AgentRuntimeStatus.COMPLETED,
                state, agentCalls, decision.providerUsage());
        return result(answer, state, trace, AgentRuntimeStatus.COMPLETED, usedEvidenceIds);
    }

    Mono<AgentRuntimeResult> terminalObservation(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            TerminalObservation terminal
    ) {
        AgentRuntimeStatus status = terminal.status();
        addFinal(trace, "Agent runtime returned terminal read-only evidence as the final answer.",
                AgentConversationLoopTraceDetails.answer(terminal.answer()).toMap(), status,
                state, agentCalls, null);
        return result(terminal.answer(), state, trace, status, List.of());
    }

    Mono<AgentRuntimeResult> afterBudget(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            String reason,
            int agentCalls
    ) {
        String answer = lastObservationSummary(state);
        if (!hasText(answer)) {
            answer = "Агентский режим остановлен: " + reason
                    + " Повторите запрос с более узким контекстом или выберите конкретного агента.";
        }
        addFinal(trace, reason, AgentConversationLoopTraceDetails.budgetExhaustedAnswer(answer).toMap(),
                AgentRuntimeStatus.BUDGET_EXHAUSTED, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.BUDGET_EXHAUSTED, List.of());
    }

    Mono<AgentRuntimeResult> pendingApproval(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            AgentRuntimeObservation observation,
            int agentCalls
    ) {
        String answer = observation.summary();
        addFinal(trace, "Агентский режим приостановлен перед выполнением действия с побочным эффектом.",
                AgentConversationLoopTraceDetails.pendingApproval(answer, observation).toMap(),
                AgentRuntimeStatus.PENDING_APPROVAL, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.PENDING_APPROVAL,
                AgentRuntimePendingApprovalEvidenceManifest.from(state, properties));
    }

    Mono<AgentRuntimeResult> plannerRepairObservation(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            String answer
    ) {
        addFinal(trace, "Agent runtime returned the last successful observation after planner repair was exhausted.",
                AgentConversationLoopTraceDetails.plannerRepairLeakSuppressed(answer).toMap(),
                AgentRuntimeStatus.COMPLETED, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.COMPLETED, List.of());
    }

    Mono<AgentRuntimeResult> plannerRepairFailure(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls
    ) {
        String answer = "Агентский режим активен, но планировщик не смог выбрать корректное следующее действие для этого хода. "
                + "Переформулируйте запрос, выберите конкретного агента или задайте прямой вопрос в чат.";
        addFinal(trace, "Агентский режим скрыл внутреннее сообщение восстановления планировщика.",
                AgentConversationLoopTraceDetails.plannerRepairLeakSuppressed(answer).toMap(),
                AgentRuntimeStatus.CONTROLLED_STOP, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.CONTROLLED_STOP, List.of());
    }

    Mono<AgentRuntimeResult> groundingFailure(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            int agentCalls,
            String reasonCode
    ) {
        String reason = hasText(reasonCode) ? reasonCode : "GROUNDING_REQUIRED";
        String answer = "Не удалось сформировать подтверждённый ответ по источнику: "
                + reason + ". Повторите запрос после проверки доступности и индексации источника.";
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("groundedFinalBlocked", true);
        details.put("failureCode", reason);
        details.put("answerLength", answer.length());
        addFinal(trace, "Agent runtime terminated without success because durable source evidence was unavailable.",
                details, AgentRuntimeStatus.FAILED, state, agentCalls, null);
        return result(answer, state, trace, AgentRuntimeStatus.FAILED, List.of());
    }

    Mono<AgentRuntimeResult> timeout(
            AgentRuntimeState state,
            List<Map<String, Object>> trace,
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeDeadline deadline,
            AgentRuntimeDeadlineExceededException error
    ) {
        String answer = "Агентский режим превысил жесткий лимит времени до формирования итогового ответа.";
        Map<String, Object> details = new LinkedHashMap<>(
                AgentConversationLoopTraceDetails.timeout(properties.getRuntimeMaxDurationSeconds()).toMap());
        details.put("absoluteDeadline", true);
        details.put("deadlineAt", deadline.expiresAt().toString());
        details.put("remainingDurationMs", 0L);
        details.put("timeoutStage", error.stage());
        traceSupport.addTrace(trace, EVENT_FINAL, answer,
                runtimeStatusDetails(details, AgentRuntimeStatus.TIMEOUT),
                correlation == null ? null : correlation.withoutToolCallId());
        return result(answer, state, trace, AgentRuntimeStatus.TIMEOUT, List.of());
    }

    TerminalObservation terminalObservation(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) return null;
        AgentRuntimeObservation observation = state.observations().getLast();
        if (observation == null || observation.details() == null
                || !isTrue(observation.details().get("terminalAnswer"))) return null;
        String answer = hasText(observation.messageContent())
                ? observation.messageContent()
                : observation.summary();
        if (!hasText(answer)) return null;
        AgentRuntimeStatus status = switch (observation.status()) {
            case SUCCESS -> AgentRuntimeStatus.COMPLETED;
            case PENDING_APPROVAL -> AgentRuntimeStatus.PENDING_APPROVAL;
            case FAILURE -> AgentRuntimeStatus.FAILED;
            case UNSUPPORTED -> AgentRuntimeStatus.INCOMPLETE;
        };
        return new TerminalObservation(answer, status);
    }

    String lastSuccessfulObservationSummary(AgentRuntimeState state) {
        if (state == null || state.observations() == null) return null;
        for (int index = state.observations().size() - 1; index >= 0; index--) {
            AgentRuntimeObservation observation = state.observations().get(index);
            if (observation != null && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                    && hasText(observation.summary())) return observation.summary();
        }
        return null;
    }

    boolean isPlannerRepairLeak(String answer) {
        if (!hasText(answer)) return false;
        String normalized = answer.toLowerCase(Locale.ROOT);
        return normalized.contains("предыдущее решение планировщика некорректно")
                || normalized.contains("планировщик вернул пустой тип решения")
                || normalized.contains("previous planner output is invalid")
                || normalized.contains("fresh valid planner json object")
                || normalized.contains("runtime_planner_repair");
    }

    private Mono<AgentRuntimeResult> result(
            String answer, AgentRuntimeState state, List<Map<String, Object>> trace,
            AgentRuntimeStatus status, List<UUID> usedEvidenceIds
    ) {
        return Mono.just(new AgentRuntimeResult(answer, !status.successful(),
                state == null ? List.of() : state.observations(), traceSupport.traceSnapshot(trace),
                status, usedEvidenceIds));
    }

    private void addFinal(
            List<Map<String, Object>> trace, String message, Map<String, Object> details,
            AgentRuntimeStatus status, AgentRuntimeState state, int agentCalls,
            AgentRuntimeProviderUsage providerUsage
    ) {
        Map<String, Object> statusDetails = runtimeStatusDetails(details, status);
        Map<String, Object> budgetDetails = providerUsage == null
                ? traceSupport.withBudgetDetails(trace, statusDetails, state, agentCalls)
                : traceSupport.withBudgetDetails(trace, statusDetails, state, agentCalls, providerUsage);
        traceSupport.addTrace(trace, EVENT_FINAL, message, budgetDetails);
    }

    private String lastObservationSummary(AgentRuntimeState state) {
        return state == null || state.observations() == null || state.observations().isEmpty()
                ? null : state.observations().getLast().summary();
    }

    private AgentRuntimeStatus controlledStopStatus(AgentRuntimeDecision decision) {
        Object raw = AgentRuntimeDecisionArgumentsSnapshot.from(decision).value("runtimeStatus");
        return raw != null && AgentRuntimeStatus.PROVIDER_ERROR.name().equalsIgnoreCase(raw.toString())
                ? AgentRuntimeStatus.PROVIDER_ERROR : AgentRuntimeStatus.CONTROLLED_STOP;
    }

    private String controlledStopAnswer(AgentRuntimeDecision decision) {
        String answer = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                AgentRuntimeDecisionArgumentsSnapshot.from(decision).value("answer"));
        return hasText(answer) ? answer.trim()
                : "Агентский режим активен, но среда выполнения не смогла выбрать безопасный инструментальный сценарий для этого хода. "
                + "Выберите конкретного агента, добавьте проектный контекст или задайте прямой вопрос в чат.";
    }

    private Map<String, Object> runtimeStatusDetails(Map<String, Object> details, AgentRuntimeStatus status) {
        Map<String, Object> result = new LinkedHashMap<>(details == null ? Map.of() : details);
        AgentRuntimeStatus effective = status == null ? AgentRuntimeStatus.INCOMPLETE : status;
        result.put("runtimeStatus", effective.name());
        result.put("status", effective.name());
        result.put("runtimeSuccessful", effective.successful());
        result.put("runtimeTerminal", effective.terminal());
        return Map.copyOf(result);
    }

    private boolean isTrue(Object value) {
        return value instanceof Boolean bool ? bool : value != null && "true".equalsIgnoreCase(value.toString());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    record TerminalObservation(String answer, AgentRuntimeStatus status) {
        boolean successful() {
            return status == AgentRuntimeStatus.COMPLETED;
        }
    }
}
