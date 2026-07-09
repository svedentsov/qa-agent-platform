package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

/**
 * Итеративный цикл агентского режима.
 *
 * <p>Класс реализует схему {@code decide -> act -> observe -> decide}: вызывает
 * планировщик, передает решения в исполнитель возможностей, накапливает
 * наблюдения и завершает ход финальным ответом, резервным сценарием или контролируемым
 * ожиданием подтверждения. Все короткие ветки, защитные проверки, проверки бюджета и управляющие
 * команды должны сохранять только дополняемую трассу и не обходить политики
 * безопасности для действий с побочными эффектами.</p>
 */
@Service
public class AgentConversationLoop {

    private static final String EVENT_DECISION = AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION;
    private static final String EVENT_OBSERVATION = AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION;
    private static final String EVENT_FINAL = AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER;
    private final AgentRuntimePlanner planner;
    private final CapabilityExecutionEngine executionEngine;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeTranscriptSanitizer transcriptSanitizer;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeControlCommandHandler controlCommandHandler;
    private final AgentRuntimeDecisionPolicy decisionPolicy;

    public AgentConversationLoop(
        AgentRuntimePlanner planner,
        CapabilityExecutionEngine executionEngine,
        UnifiedLlmClient llmClient,
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeControlInbox controlInbox
    ) {
        this(
            planner,
            executionEngine,
            llmClient,
            workflowProperties,
            controlInbox,
            new AgentRuntimeTranscriptSanitizer(),
            new MultilingualDeterministicCommandParser()
        );
    }

    @Autowired
    public AgentConversationLoop(
        AgentRuntimePlanner planner,
        CapabilityExecutionEngine executionEngine,
        UnifiedLlmClient llmClient,
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeControlInbox controlInbox,
        AgentRuntimeTranscriptSanitizer transcriptSanitizer,
        MultilingualDeterministicCommandParser deterministicCommandParser
    ) {
        this.planner = planner;
        this.executionEngine = executionEngine;
        this.workflowProperties = workflowProperties;
        this.transcriptSanitizer = transcriptSanitizer == null ? new AgentRuntimeTranscriptSanitizer() : transcriptSanitizer;
        this.traceSupport = new AgentRuntimeLoopTraceSupport(workflowProperties);
        this.controlCommandHandler = new AgentRuntimeControlCommandHandler(controlInbox, traceSupport);
        this.decisionPolicy = new AgentRuntimeDecisionPolicy(deterministicCommandParser);
    }

    /**
     * Выполняет один агентский ход до финального ответа, резервного сценария, тайм-аута или
     * ожидания подтверждения.
     *
     * <p>Переданный {@code trace} дополняется событиями цикла. Список
     * используется для UI, сохраненной трассы агентского сценария и артефактов траектории, так
     * что новые события должны быть редактируемыми, русскоязычными на
     * пользовательской поверхности и без секретов.</p>
     */
    public Mono<AgentRuntimeResult> run(
        AgentRuntimeState initialState,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        return runIteration(initialState, taskId, trace, 0)
            .timeout(runtimeTimeout())
            .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
    }

    private Mono<AgentRuntimeResult> runIteration(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace,
        int agentCalls
    ) {
        String terminalObservationAnswer = terminalObservationAnswer(state);
        if (hasText(terminalObservationAnswer)) {
            return finishWithTerminalObservation(state, trace, agentCalls, terminalObservationAnswer);
        }

        if (state.iteration() >= workflowProperties.getRuntimeMaxIterations()) {
            return finishAfterBudget(state, trace, "Лимит итераций агентского режима исчерпан.", agentCalls);
        }

        AgentRuntimeControlCommandHandler.ControlHandlingResult controlHandling =
            controlCommandHandler.handle(state, taskId, trace);
        if (controlHandling.terminalResult() != null) {
            return controlHandling.terminalResult();
        }
        if (controlHandling.state() != state) {
            return runIteration(controlHandling.state(), taskId, trace, agentCalls);
        }

        AgentRuntimeTranscriptSanitizer.SanitizationResult sanitization = transcriptSanitizer.sanitize(state);
        AgentRuntimeState plannerState = sanitization.state();
        if (sanitization.repaired()) {
            traceSupport.addTrace(
                trace,
                AgentRuntimeTraceEvent.RUNTIME_TRANSCRIPT_REPAIRED,
                "Агентский режим восстановил историю наблюдений, видимую провайдеру, перед вызовом планировщика.",
                traceSupport.withBudgetDetails(trace, sanitization.traceDetails(), plannerState, agentCalls)
            );
        }

        Mono<AgentRuntimeDecision> decisionMono = decisionPolicy.prePlannerDecision(plannerState)
            .map(Mono::just)
            .orElseGet(() -> planner.decide(plannerState));

        return decisionMono
            .flatMap(decision -> {
                AgentRuntimeDecision effectiveDecision = decisionPolicy.enforce(decision, plannerState);
                traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал следующее действие.",
                    traceSupport.withBudgetDetails(trace, traceSupport.decisionDetails(effectiveDecision), plannerState, agentCalls, effectiveDecision.providerUsage()));
                if (effectiveDecision.type() == AgentRuntimeDecisionType.CONTROLLED_STOP) {
                    String answer = controlledStopAnswer(effectiveDecision);
                    traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим вернул контролируемый резервный ответ без запуска legacy workflow.", traceSupport.withBudgetDetails(
                        trace,
                        AgentConversationLoopTraceDetails.controlledStop(answer, effectiveDecision.rationale()).toMap(),
                        plannerState,
                        agentCalls
                    ));
                    return Mono.just(new AgentRuntimeResult(answer, false, plannerState.observations(), traceSupport.traceSnapshot(trace)));
                }
                if (effectiveDecision.type() == AgentRuntimeDecisionType.FINAL_ANSWER) {
                    String answer = AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(effectiveDecision);
                    if (isPlannerRepairLeak(answer)) {
                        return finishWithSuppressedPlannerRepairLeak(plannerState, trace, agentCalls);
                    }
                    traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим сформировал итоговый ответ.",
                        traceSupport.withBudgetDetails(
                            trace,
                            AgentConversationLoopTraceDetails.answer(answer).toMap(),
                            plannerState,
                            agentCalls,
                            effectiveDecision.providerUsage()
                        ));
                    return Mono.just(new AgentRuntimeResult(answer, false, plannerState.observations(), traceSupport.traceSnapshot(trace)));
                }
                if (countsAsCapabilityCall(effectiveDecision.type())
                    && agentCalls >= workflowProperties.getRuntimeMaxAgentCalls()) {
                    return finishAfterBudget(plannerState, trace, "Лимит вызовов возможностей агентского режима исчерпан.", agentCalls);
                }
                return executionEngine.execute(effectiveDecision, plannerState, taskId).flatMap(observation -> {
                    traceSupport.addTrace(
                        trace,
                        traceSupport.observationEvent(observation),
                        traceSupport.observationTraceMessage(observation),
                        traceSupport.observationDetails(observation)
                    );
                    AgentRuntimeState nextState = new AgentRuntimeState(
                        plannerState.request(),
                        plannerState.context(),
                        plannerState.catalog(),
                        appendObservation(plannerState.observations(), observation),
                        plannerState.iteration() + 1
                    );
                    if (observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
                        return finishPendingApproval(nextState, trace, observation);
                    }
                    int nextAgentCalls = countsAsCapabilityCall(effectiveDecision.type()) ? agentCalls + 1 : agentCalls;
                    return runIteration(nextState, taskId, trace, nextAgentCalls);
                });
            })
            .onErrorResume(AgentRuntimePlannerRepairException.class,
                error -> handlePlannerRepair(error, state, taskId, trace, agentCalls));
    }

    private Mono<AgentRuntimeResult> handlePlannerRepair(
        AgentRuntimePlannerRepairException error,
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace,
        int agentCalls
    ) {
        AgentRuntimeObservation observation = error.observation();
        traceSupport.addTrace(trace, EVENT_OBSERVATION, "Агентский режим зафиксировал наблюдение для восстановления планировщика.",
            traceSupport.withBudgetDetails(trace, traceSupport.observationDetails(observation), state, agentCalls));
        AgentRuntimeState nextState = new AgentRuntimeState(
            state.request(),
            state.context(),
            state.catalog(),
            appendObservation(state.observations(), observation),
            state.iteration() + 1
        );
        if (nextState.iteration() >= workflowProperties.getRuntimeMaxIterations()) {
            return finishWithSuppressedPlannerRepairLeak(nextState, trace, agentCalls);
        }
        return runIteration(nextState, taskId, trace, agentCalls);
    }

    private Mono<AgentRuntimeResult> finishWithTerminalObservation(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        int agentCalls,
        String answer
    ) {
        traceSupport.addTrace(trace, EVENT_FINAL, "Agent runtime returned terminal read-only evidence as the final answer.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.answer(answer).toMap(),
            state,
            agentCalls
        ));
        return Mono.just(new AgentRuntimeResult(answer, false, state.observations(), traceSupport.traceSnapshot(trace)));
    }

    private boolean isDelegatedRuntime(AgentRuntimeState state) {
        return AgentRuntimeDelegationDepth.isDelegatedRuntime(state);
    }

    private boolean countsAsCapabilityCall(AgentRuntimeDecisionType type) {
        return type == AgentRuntimeDecisionType.CALL_AGENT
            || type == AgentRuntimeDecisionType.DELEGATE_TASK
            || type == AgentRuntimeDecisionType.CALL_PIPELINE
            || type == AgentRuntimeDecisionType.DETERMINISTIC_COMMAND
            || type == AgentRuntimeDecisionType.CALL_RAG
            || type == AgentRuntimeDecisionType.SESSION_SEARCH
            || type == AgentRuntimeDecisionType.SKILL_VIEW
            || type == AgentRuntimeDecisionType.MEMORY_PROPOSE
            || type == AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE;
    }

    private Mono<AgentRuntimeResult> finishAfterBudget(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        String reason,
        int agentCalls
    ) {
        String answer = lastObservationSummary(state);
        if (answer != null && !answer.isBlank()) {
            traceSupport.addTrace(trace, EVENT_FINAL, reason, traceSupport.withBudgetDetails(
                trace,
                AgentConversationLoopTraceDetails.budgetExhaustedAnswer(answer).toMap(),
                state,
                agentCalls
            ));
            return Mono.just(new AgentRuntimeResult(answer, false, state.observations(), traceSupport.traceSnapshot(trace)));
        }
        String fallbackAnswer = "Агентский режим остановлен: " + reason
            + " Повторите запрос с более узким контекстом или выберите конкретного агента.";
        traceSupport.addTrace(trace, EVENT_FINAL, reason, traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.budgetExhaustedAnswer(fallbackAnswer).toMap(),
            state,
            agentCalls
        ));
        return Mono.just(new AgentRuntimeResult(fallbackAnswer, false, state.observations(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<AgentRuntimeResult> finishPendingApproval(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        AgentRuntimeObservation observation
    ) {
        String answer = observation.summary();
        traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим приостановлен перед выполнением действия с побочным эффектом.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.pendingApproval(answer, observation).toMap(),
            state,
            0
        ));
        return Mono.just(new AgentRuntimeResult(answer, false, state.observations(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<AgentRuntimeResult> finishWithControlledStop(
        List<Map<String, Object>> trace,
        String reason
    ) {
        String answer = controlledStopAnswer(AgentRuntimeDecision.controlledStop(reason));
        traceSupport.addTrace(
            trace,
            EVENT_FINAL,
            "Агентский режим вернул контролируемый резервный ответ.",
            AgentConversationLoopTraceDetails.controlledStop(answer, reason).toMap()
        );
        return Mono.just(new AgentRuntimeResult(answer, false, List.of(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<AgentRuntimeResult> finishWithSuppressedPlannerRepairLeak(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        int agentCalls
    ) {
        String observedAnswer = lastSuccessfulObservationSummary(state);
        if (hasText(observedAnswer)) {
            traceSupport.addTrace(trace, EVENT_FINAL, "Agent runtime returned the last successful observation after planner repair was exhausted.", traceSupport.withBudgetDetails(
                trace,
                AgentConversationLoopTraceDetails.plannerRepairLeakSuppressed(observedAnswer).toMap(),
                state,
                agentCalls
            ));
            return Mono.just(new AgentRuntimeResult(observedAnswer, false, state.observations(), traceSupport.traceSnapshot(trace)));
        }
        String answer = "Агентский режим активен, но планировщик не смог выбрать корректное следующее действие для этого хода. "
            + "Переформулируйте запрос, выберите конкретного агента или задайте прямой вопрос в чат.";
        traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим скрыл внутреннее сообщение восстановления планировщика.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.plannerRepairLeakSuppressed(answer).toMap(),
            state,
            agentCalls
        ));
        return Mono.just(new AgentRuntimeResult(answer, false, state.observations(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<AgentRuntimeResult> finishAfterTimeout(List<Map<String, Object>> trace) {
        String answer = "Агентский режим превысил жесткий лимит времени "
            + workflowProperties.getRuntimeMaxDurationSeconds()
            + " сек. до формирования итогового ответа.";
        traceSupport.addTrace(
            trace,
            EVENT_FINAL,
            answer,
            AgentConversationLoopTraceDetails.timeout(workflowProperties.getRuntimeMaxDurationSeconds()).toMap()
        );
        return Mono.just(new AgentRuntimeResult(answer, false, List.of(), traceSupport.traceSnapshot(trace)));
    }

    private List<AgentRuntimeObservation> appendObservation(
        List<AgentRuntimeObservation> observations,
        AgentRuntimeObservation observation
    ) {
        List<AgentRuntimeObservation> next = new ArrayList<>(observations == null ? List.of() : observations);
        next.add(observation);
        return next;
    }

    private String lastObservationSummary(AgentRuntimeState state) {
        if (state.observations().isEmpty()) {
            return null;
        }
        return state.observations().getLast().summary();
    }

    private String lastSuccessfulObservationSummary(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return null;
        }
        for (int index = state.observations().size() - 1; index >= 0; index--) {
            AgentRuntimeObservation observation = state.observations().get(index);
            if (observation != null
                && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                && hasText(observation.summary())) {
                return observation.summary();
            }
        }
        return null;
    }

    private String terminalObservationAnswer(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return null;
        }
        AgentRuntimeObservation observation = state.observations().getLast();
        if (observation == null
            || observation.details() == null
            || !isTrue(observation.details().get("terminalAnswer"))) {
            return null;
        }
        return observation.summary();
    }

    private boolean isTrue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && "true".equalsIgnoreCase(value.toString());
    }

    private String controlledStopAnswer(AgentRuntimeDecision decision) {
        String rationale = decision == null || decision.rationale() == null ? "" : decision.rationale();
        if (!rationale.isBlank()) {
            return "Агентский режим активен, но среда выполнения не смогла выбрать безопасный инструментальный сценарий для этого хода: "
                + rationale
                + " Выберите конкретного агента, добавьте проектный контекст или задайте прямой вопрос в чат.";
        }
        return "Агентский режим активен, но среда выполнения не смогла выбрать безопасный инструментальный сценарий для этого хода. "
            + "Выберите конкретного агента, добавьте проектный контекст или задайте прямой вопрос в чат.";
    }

    private boolean isPlannerRepairLeak(String answer) {
        if (!hasText(answer)) {
            return false;
        }
        String normalized = answer.toLowerCase(Locale.ROOT);
        return normalized.contains("предыдущее решение планировщика некорректно")
            || normalized.contains("планировщик вернул пустой тип решения")
            || normalized.contains("previous planner output is invalid")
            || normalized.contains("fresh valid planner json object")
            || normalized.contains("runtime_planner_repair");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Duration runtimeTimeout() {
        return Duration.ofSeconds(Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds()));
    }

}
