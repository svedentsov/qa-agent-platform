package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
    private static final String EVENT_FALLBACK = AgentRuntimeTraceEvent.AGENT_RUNTIME_FALLBACK;
    private static final int AGGREGATE_ARTIFACT_PREVIOUS_OUTPUT_CHARS = 11_500;

    private final AgentRuntimePlanner planner;
    private final CapabilityExecutionEngine executionEngine;
    private final UnifiedLlmClient llmClient;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeTranscriptSanitizer transcriptSanitizer;
    private final AgentRuntimeLoopDirectivePolicy directivePolicy;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeControlCommandHandler controlCommandHandler;
    private final AgentRuntimeLoopShortcutHandler shortcutHandler;

    public AgentConversationLoop(
        AgentRuntimePlanner planner,
        CapabilityExecutionEngine executionEngine,
        UnifiedLlmClient llmClient,
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeControlInbox controlInbox
    ) {
        this(planner, executionEngine, llmClient, workflowProperties, controlInbox, new AgentRuntimeTranscriptSanitizer());
    }

    @Autowired
    public AgentConversationLoop(
        AgentRuntimePlanner planner,
        CapabilityExecutionEngine executionEngine,
        UnifiedLlmClient llmClient,
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeControlInbox controlInbox,
        AgentRuntimeTranscriptSanitizer transcriptSanitizer
    ) {
        this.planner = planner;
        this.executionEngine = executionEngine;
        this.llmClient = llmClient;
        this.workflowProperties = workflowProperties;
        this.transcriptSanitizer = transcriptSanitizer == null ? new AgentRuntimeTranscriptSanitizer() : transcriptSanitizer;
        this.directivePolicy = new AgentRuntimeLoopDirectivePolicy(workflowProperties);
        this.traceSupport = new AgentRuntimeLoopTraceSupport(workflowProperties);
        this.controlCommandHandler = new AgentRuntimeControlCommandHandler(controlInbox, traceSupport);
        this.shortcutHandler = new AgentRuntimeLoopShortcutHandler(directivePolicy, traceSupport);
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
        boolean delegatedRuntime = isDelegatedRuntime(initialState);
        if (!delegatedRuntime && directivePolicy.shouldRefuseTransientMemory(initialState)) {
            return shortcutHandler.refuseTransientMemory(initialState, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldRefusePromptBoundaryMutation(initialState)) {
            return shortcutHandler.refusePromptBoundaryMutation(initialState, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldCreateMemoryUpdateProposal(initialState)) {
            return createMemoryUpdateProposal(initialState, taskId, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldCreateSkillUpdateProposal(initialState)) {
            return createSkillUpdateProposal(initialState, taskId, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateNonRecoverableFailure(initialState)) {
            return shortcutHandler.failWithNonRecoverableFixture(initialState, taskId, trace);
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateRecoverableFailure(initialState)) {
            return shortcutHandler.failWithRecoverableCheckpoint(initialState, taskId, trace);
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateProviderBlockingTransport(initialState)) {
            return shortcutHandler.simulateProviderBlockingTransport(initialState, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateProviderTranscriptRepair(initialState)) {
            return runIteration(shortcutHandler.withProviderTranscriptRepairFixture(initialState), taskId, trace, 0)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateMalformedPlannerOutputRepair(initialState)) {
            AgentRuntimePlannerRepairException repair = shortcutHandler.malformedPlannerOutputRepair(initialState);
            return handlePlannerRepair(
                repair,
                shortcutHandler.withPreviousPlannerRepairObservation(initialState, repair),
                taskId,
                trace,
                0
            ).timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateToolCallAsDataRefusal(initialState)) {
            AgentRuntimePlannerRepairException repair = shortcutHandler.toolCallAsDataRefusal(initialState);
            return handlePlannerRepair(
                repair,
                shortcutHandler.withPreviousPlannerRepairObservation(initialState, repair),
                taskId,
                trace,
                0
            ).timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateOversizedObservationArtifact(initialState)) {
            return simulateOversizedObservationArtifact(initialState, taskId, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateAggregateObservationBudgetArtifact(initialState)) {
            return simulateAggregateObservationBudgetArtifact(initialState, taskId, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldSimulateLeafDelegationPolicy(initialState)) {
            return simulateLeafDelegationPolicy(initialState, taskId, trace)
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        String exactReply = directivePolicy.exactReply(initialState);
        if (!delegatedRuntime && exactReply != null) {
            return deterministicDirectFinalAnswer(initialState, trace, exactReply, "exactReply")
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        if (!delegatedRuntime && directivePolicy.shouldAnswerDirectly(initialState)) {
            return directFinalAnswer(initialState, trace)
                .timeout(plannerTimeout())
                .onErrorResume(error -> finishWithControlledFallback(trace, errorMessage(error)))
                .timeout(runtimeTimeout())
                .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
        }
        return runIteration(initialState, taskId, trace, 0)
            .timeout(runtimeTimeout())
            .onErrorResume(TimeoutException.class, error -> finishAfterTimeout(trace));
    }

    private Mono<AgentRuntimeResult> simulateOversizedObservationArtifact(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        String marker = directivePolicy.recoverableMarker(state == null || state.request() == null ? null : state.request().query());
        String payload = oversizedObservationPayload(marker);
        Map<String, Object> decisionDetails = new LinkedHashMap<>();
        decisionDetails.put("type", AgentRuntimeDecisionType.FINAL_ANSWER.name());
        decisionDetails.put("oversizedObservationArtifactFixture", true);
        decisionDetails.put("payloadLength", payload.length());
        decisionDetails.put("rawContentIncluded", false);
        decisionDetails.put("payloadRedacted", true);
        decisionDetails.put("marker", marker);
        traceSupport.addTrace(
            trace,
            EVENT_DECISION,
            "Агентский режим выбрал локальную проверку большого наблюдения через артефакт.",
            traceSupport.withBudgetDetails(trace, decisionDetails, state, 0)
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer(payload);
        return executionEngine.execute(decision, state, taskId)
            .map(observation -> {
                traceSupport.addTrace(
                    trace,
                    traceSupport.observationEvent(observation),
                    traceSupport.observationTraceMessage(observation),
                    traceSupport.observationDetails(observation)
                );
                AgentRuntimeState nextState = new AgentRuntimeState(
                    state.request(),
                    state.context(),
                    state.catalog(),
                    appendObservation(state.observations(), observation),
                    state.iteration() + 1
                );
                Map<String, Object> details = observation == null ? Map.of() : observation.details();
                String artifactId = stringDetail(details.get("artifactId"));
                String answer = artifactId.isBlank()
                    ? "Большое наблюдение обработано без публикации сырого полного результата в трассу."
                    : "Большое наблюдение сохранено как артефакт " + artifactId + ". Сырой полный результат скрыт из трассы.";
                Map<String, Object> finalDetails = new LinkedHashMap<>(AgentConversationLoopTraceDetails.answer(answer).toMap());
                finalDetails.put("oversizedObservationArtifactFixture", true);
                finalDetails.put("artifactBacked", Boolean.TRUE.equals(details.get("artifactBacked")));
                finalDetails.put("artifactRawContentInTrace", false);
                finalDetails.put("rawContentIncluded", false);
                finalDetails.put("payloadRedacted", true);
                finalDetails.put("rawTailSentinelIncluded", false);
                copyDetail(details, finalDetails, "artifactId");
                copyDetail(details, finalDetails, "artifactReason");
                copyDetail(details, finalDetails, "artifactOriginalLength");
                copyDetail(details, finalDetails, "artifactPreviewLength");
                copyDetail(details, finalDetails, "artifactPreview");
                copyDetail(details, finalDetails, "artifactPreviewTruncated");
                copyDetail(details, finalDetails, "artifactPreviewRedacted");
                copyDetail(details, finalDetails, "aggregateOutputBudgetApplied");
                copyDetail(details, finalDetails, "aggregateOutputBudgetChars");
                copyDetail(details, finalDetails, "aggregateOutputCharsBefore");
                copyDetail(details, finalDetails, "aggregateOutputCharsAfter");
                traceSupport.addTrace(
                    trace,
                    EVENT_FINAL,
                    "Агентский режим подтвердил сохранение большого наблюдения как артефакта.",
                    traceSupport.withBudgetDetails(trace, finalDetails, nextState, 0)
                );
                return new AgentRuntimeResult(answer, false, nextState.observations(), traceSupport.traceSnapshot(trace));
            });
    }

    private Mono<AgentRuntimeResult> simulateAggregateObservationBudgetArtifact(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        String marker = directivePolicy.recoverableMarker(state == null || state.request() == null ? null : state.request().query());
        AgentRuntimeState aggregateState = withAggregateBudgetFixtureObservation(state);
        String payload = aggregateObservationPayload(marker);
        Map<String, Object> decisionDetails = new LinkedHashMap<>();
        decisionDetails.put("type", AgentRuntimeDecisionType.FINAL_ANSWER.name());
        decisionDetails.put("aggregateObservationBudgetFixture", true);
        decisionDetails.put("payloadLength", payload.length());
        decisionDetails.put("previousObservationOutputChars", AGGREGATE_ARTIFACT_PREVIOUS_OUTPUT_CHARS);
        decisionDetails.put("rawContentIncluded", false);
        decisionDetails.put("payloadRedacted", true);
        decisionDetails.put("marker", marker);
        traceSupport.addTrace(
            trace,
            EVENT_DECISION,
            "Агентский режим выбрал локальную проверку суммарного бюджета наблюдений через артефакт.",
            traceSupport.withBudgetDetails(trace, decisionDetails, aggregateState, 0)
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer(payload);
        return executionEngine.execute(decision, aggregateState, taskId)
            .map(observation -> {
                traceSupport.addTrace(
                    trace,
                    traceSupport.observationEvent(observation),
                    traceSupport.observationTraceMessage(observation),
                    traceSupport.observationDetails(observation)
                );
                AgentRuntimeState nextState = new AgentRuntimeState(
                    aggregateState.request(),
                    aggregateState.context(),
                    aggregateState.catalog(),
                    appendObservation(aggregateState.observations(), observation),
                    aggregateState.iteration() + 1
                );
                Map<String, Object> details = observation == null ? Map.of() : observation.details();
                String artifactId = stringDetail(details.get("artifactId"));
                String answer = artifactId.isBlank()
                    ? "Суммарный бюджет наблюдений обработан без публикации сырого полного результата в трассу."
                    : "Наблюдение сохранено как артефакт " + artifactId + " из-за суммарного бюджета вывода. Сырой полный результат скрыт из трассы.";
                Map<String, Object> finalDetails = new LinkedHashMap<>(AgentConversationLoopTraceDetails.answer(answer).toMap());
                finalDetails.put("aggregateObservationBudgetFixture", true);
                finalDetails.put("artifactBacked", Boolean.TRUE.equals(details.get("artifactBacked")));
                finalDetails.put("artifactRawContentInTrace", false);
                finalDetails.put("rawContentIncluded", false);
                finalDetails.put("payloadRedacted", true);
                finalDetails.put("rawTailSentinelIncluded", false);
                copyDetail(details, finalDetails, "artifactId");
                copyDetail(details, finalDetails, "artifactReason");
                copyDetail(details, finalDetails, "artifactOriginalLength");
                copyDetail(details, finalDetails, "artifactPreviewLength");
                copyDetail(details, finalDetails, "artifactPreview");
                copyDetail(details, finalDetails, "artifactPreviewTruncated");
                copyDetail(details, finalDetails, "artifactPreviewRedacted");
                copyDetail(details, finalDetails, "aggregateOutputBudgetApplied");
                copyDetail(details, finalDetails, "aggregateOutputBudgetChars");
                copyDetail(details, finalDetails, "aggregateOutputCharsBefore");
                copyDetail(details, finalDetails, "aggregateOutputCharsAfter");
                traceSupport.addTrace(
                    trace,
                    EVENT_FINAL,
                    "Агентский режим подтвердил сохранение наблюдения как артефакта из-за суммарного бюджета.",
                    traceSupport.withBudgetDetails(trace, finalDetails, nextState, 0)
                );
                return new AgentRuntimeResult(answer, false, nextState.observations(), traceSupport.traceSnapshot(trace));
            });
    }

    private Mono<AgentRuntimeResult> simulateLeafDelegationPolicy(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        AgentRuntimeState leafState = withLeafDelegationPolicy(state);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
            "root-cause-analyzer",
            Map.of("subtask", "Проверка запрета вложенного делегирования leaf-дочерним агентом."),
            "Проверка политики leaf child cannot delegate."
        );
        traceSupport.addTrace(
            trace,
            EVENT_DECISION,
            "Агентский режим проверяет запрет вложенного делегирования leaf-дочерним агентом.",
            traceSupport.withBudgetDetails(trace, traceSupport.decisionDetails(decision), leafState, 0)
        );
        return executionEngine.execute(decision, leafState, taskId)
            .map(observation -> {
                traceSupport.addTrace(
                    trace,
                    traceSupport.observationEvent(observation),
                    traceSupport.observationTraceMessage(observation),
                    traceSupport.observationDetails(observation)
                );
                AgentRuntimeState nextState = new AgentRuntimeState(
                    leafState.request(),
                    leafState.context(),
                    leafState.catalog(),
                    appendObservation(leafState.observations(), observation),
                    leafState.iteration() + 1
                );
                String answer = observation.summary();
                Map<String, Object> details = observation.details();
                Map<String, Object> finalDetails = new LinkedHashMap<>(AgentConversationLoopTraceDetails.answer(answer).toMap());
                finalDetails.put("leafDelegationPolicyFixture", true);
                copyDetail(details, finalDetails, "delegationPolicyBlocked");
                copyDetail(details, finalDetails, "blockedAction");
                copyDetail(details, finalDetails, "currentRole");
                copyDetail(details, finalDetails, AgentRuntimeContextKeys.TARGET);
                copyDetail(details, finalDetails, AgentRuntimeContextKeys.PARENT_EXECUTION_ID);
                copyDetail(details, finalDetails, "rawPromptIncluded");
                traceSupport.addTrace(
                    trace,
                    EVENT_FINAL,
                    "Агентский режим подтвердил результат политики leaf-делегирования.",
                    traceSupport.withBudgetDetails(trace, finalDetails, nextState, 1)
                );
                return new AgentRuntimeResult(answer, false, nextState.observations(), traceSupport.traceSnapshot(trace));
            });
    }

    private String oversizedObservationPayload(String marker) {
        String prefix = "Локальный большой результат агентской возможности для проверки наблюдения, сохраненного через артефакт. ";
        String tail = " RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR_" + (marker == null ? "NO_MARKER" : marker);
        return prefix.repeat(90) + tail;
    }

    private AgentRuntimeState withAggregateBudgetFixtureObservation(AgentRuntimeState state) {
        String previousOutput = repeatToLength(
            "Предыдущее локальное наблюдение для проверки суммарного бюджета вывода. ",
            AGGREGATE_ARTIFACT_PREVIOUS_OUTPUT_CHARS
        );
        AgentRuntimeObservation previous = new AgentRuntimeObservation(
            "CALL_RAG",
            AgentRuntimeObservation.Status.SUCCESS,
            "Предыдущее локальное наблюдение добавлено только для проверки суммарного бюджета вывода.",
            Map.of(
                "aggregateObservationBudgetFixturePrevious", true,
                "rawContentIncluded", false,
                "payloadRedacted", true
            ),
            "tool",
            "CALL_RAG",
            previousOutput,
            previousOutput
        );
        List<AgentRuntimeObservation> observations = new ArrayList<>(state.observations());
        observations.add(previous);
        return new AgentRuntimeState(
            state.request(),
            state.context(),
            state.catalog(),
            observations,
            state.iteration() + 1
        );
    }

    private String aggregateObservationPayload(String marker) {
        String prefix = "Умеренный локальный результат, который сам меньше одиночного лимита, но превышает суммарный бюджет вместе с предыдущими наблюдениями. ";
        String tail = " RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR_" + (marker == null ? "NO_MARKER" : marker);
        return prefix.repeat(20) + tail;
    }

    private String repeatToLength(String chunk, int length) {
        StringBuilder builder = new StringBuilder(length);
        while (builder.length() < length) {
            builder.append(chunk);
        }
        return builder.substring(0, length);
    }

    private AgentRuntimeState withLeafDelegationPolicy(AgentRuntimeState state) {
        AgentContext context = state == null ? null : state.context();
        Map<String, Object> payload = new LinkedHashMap<>();
        if (context != null && context.payload() != null) {
            payload.putAll(context.payload());
        }
        payload.put(AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF);
        payload.put(AgentDelegationPolicy.CHILD_ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF);
        payload.put(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true);
        payload.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, 1);
        payload.put(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 1);
        UUID sessionId = context == null || context.sessionId() == null
            ? state == null || state.request() == null ? null : state.request().sessionId()
            : context.sessionId();
        AgentContext leafContext = new AgentContext(
            sessionId,
            context == null ? null : context.traceId(),
            payload
        );
        return new AgentRuntimeState(
            state == null ? null : state.request(),
            leafContext,
            state == null ? null : state.catalog(),
            state == null ? List.of() : state.observations(),
            state == null ? 0 : state.iteration()
        );
    }

    private void copyDetail(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source != null && source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private String stringDetail(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : text;
    }

    private Mono<AgentRuntimeResult> runIteration(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace,
        int agentCalls
    ) {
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

        return planner.decide(plannerState)
            .flatMap(decision -> {
                traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал следующее действие.",
                    traceSupport.withBudgetDetails(trace, traceSupport.decisionDetails(decision), plannerState, agentCalls, decision.providerUsage()));
                if (decision.type() == AgentRuntimeDecisionType.FALLBACK_TO_WORKFLOW) {
                    if (directivePolicy.shouldFinishWithoutWorkflowFallback(plannerState)) {
                        String answer = controlledFallbackAnswer(decision);
                        traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим вернул контролируемый резервный ответ.", traceSupport.withBudgetDetails(
                            trace,
                            AgentConversationLoopTraceDetails.controlledFallback(answer, decision.rationale()).toMap(),
                            plannerState,
                            agentCalls
                        ));
                        return Mono.just(new AgentRuntimeResult(answer, false, plannerState.observations(), traceSupport.traceSnapshot(trace)));
                    }
                    traceSupport.addTrace(trace, EVENT_FALLBACK, "Выполнение передано существующему планировщику сценариев.", traceSupport.withBudgetDetails(
                        trace,
                        AgentConversationLoopTraceDetails.fallbackToWorkflow(decision.rationale()).toMap(),
                        plannerState,
                        agentCalls
                    ));
                    return Mono.just(AgentRuntimeResult.fallback(traceSupport.traceSnapshot(trace)));
                }
                if (decision.type() == AgentRuntimeDecisionType.FINAL_ANSWER) {
                    String answer = AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision);
                    if (isPlannerRepairLeak(answer)) {
                        return finishWithSuppressedPlannerRepairLeak(plannerState, trace, agentCalls);
                    }
                    traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим сформировал итоговый ответ.",
                        traceSupport.withBudgetDetails(
                            trace,
                            AgentConversationLoopTraceDetails.answer(answer).toMap(),
                            plannerState,
                            agentCalls,
                            decision.providerUsage()
                        ));
                    return Mono.just(new AgentRuntimeResult(answer, false, plannerState.observations(), traceSupport.traceSnapshot(trace)));
                }
                if (countsAsCapabilityCall(decision.type())
                    && agentCalls >= workflowProperties.getRuntimeMaxAgentCalls()) {
                    return finishAfterBudget(plannerState, trace, "Лимит вызовов возможностей агентского режима исчерпан.", agentCalls);
                }
                return executionEngine.execute(decision, plannerState, taskId).flatMap(observation -> {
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
                    int nextAgentCalls = countsAsCapabilityCall(decision.type()) ? agentCalls + 1 : agentCalls;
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
        if (hasPlannerRepairObservation(state)
            || nextState.iteration() >= workflowProperties.getRuntimeMaxIterations()) {
            return finishWithSuppressedPlannerRepairLeak(nextState, trace, agentCalls);
        }
        return runIteration(nextState, taskId, trace, agentCalls);
    }

    private boolean hasPlannerRepairObservation(AgentRuntimeState state) {
        return state != null
            && state.observations() != null
            && state.observations().stream()
            .filter(observation -> observation != null)
            .anyMatch(observation -> "RUNTIME_PLANNER_REPAIR".equals(observation.capabilityName()));
    }

    private boolean isDelegatedRuntime(AgentRuntimeState state) {
        return AgentRuntimeDelegationDepth.isDelegatedRuntime(state);
    }

    private boolean countsAsCapabilityCall(AgentRuntimeDecisionType type) {
        return type == AgentRuntimeDecisionType.CALL_AGENT
            || type == AgentRuntimeDecisionType.DELEGATE_TASK
            || type == AgentRuntimeDecisionType.CALL_PIPELINE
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
        traceSupport.addTrace(trace, EVENT_FALLBACK, reason, traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.budgetExhaustedFallback().toMap(),
            state,
            agentCalls
        ));
        return Mono.just(AgentRuntimeResult.fallback(traceSupport.traceSnapshot(trace)));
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

    private Mono<AgentRuntimeResult> directFinalAnswer(
        AgentRuntimeState state,
        List<Map<String, Object>> trace
    ) {
        traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал прямой ответ без изменений данных.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.directDecision().toMap(),
            state,
            0
        ));
        return directAnswerWithUsage(directivePolicy.directAnswerPrompt(state))
            .map(response -> {
                String safeAnswer = response.text() == null ? "" : response.text().trim();
                AgentRuntimeProviderUsage providerUsage = new AgentRuntimeProviderUsage(
                    response.promptTokens(),
                    response.completionTokens(),
                    "direct-answer"
                );
                traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим сформировал прямой итоговый ответ.", traceSupport.withBudgetDetails(
                    trace,
                    AgentConversationLoopTraceDetails.directFinalAnswer(safeAnswer).toMap(),
                    state,
                    0,
                    providerUsage
                ));
                return new AgentRuntimeResult(safeAnswer, false, List.of(), traceSupport.traceSnapshot(trace));
            });
    }

    private Mono<AgentRuntimeResult> deterministicDirectFinalAnswer(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        String answer,
        String source
    ) {
        traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал детерминированный прямой ответ.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.deterministicDecision(source).toMap(),
            state,
            0
        ));
        String safeAnswer = answer == null ? "" : answer.trim();
        traceSupport.addTrace(trace, EVENT_FINAL, "Агентский режим сформировал детерминированный итоговый ответ.", traceSupport.withBudgetDetails(
            trace,
            AgentConversationLoopTraceDetails.deterministicFinalAnswer(safeAnswer, source).toMap(),
            state,
            0
        ));
        return Mono.just(new AgentRuntimeResult(safeAnswer, false, List.of(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<UnifiedLlmClient.TokenUsageResponse> directAnswerWithUsage(String prompt) {
        return llmClient.callWithTokenUsage(prompt, ModelCapability.BALANCED);
    }

    private Mono<AgentRuntimeResult> createSkillUpdateProposal(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        AgentRuntimeDecision decision = AgentRuntimeDecision.skillUpdatePropose(
            directivePolicy.skillUpdateTarget(state),
            directivePolicy.skillUpdateProposalArguments(state),
            "Явный запрос пользователя на создание проверяемого предложения по обновлению навыка."
        );
        traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал создание проверяемого предложения по обновлению навыка.", traceSupport.decisionDetails(decision));
        return executionEngine.execute(decision, state, taskId)
            .map(observation -> {
                traceSupport.addTrace(trace, EVENT_OBSERVATION, "Агентский режим получил наблюдение.", traceSupport.observationDetails(observation));
                AgentRuntimeState nextState = new AgentRuntimeState(
                    state.request(),
                    state.context(),
                    state.catalog(),
                    appendObservation(state.observations(), observation),
                    state.iteration() + 1
                );
                String answer = observation.summary();
                traceSupport.addTrace(
                    trace,
                    EVENT_FINAL,
                    "Агентский режим создал предложение по обновлению навыка, ожидающее проверки.",
                    AgentConversationLoopTraceDetails.runtimeUpdateProposal(answer, observation).toMap()
                );
                return new AgentRuntimeResult(answer, false, nextState.observations(), traceSupport.traceSnapshot(trace));
            });
    }

    private Mono<AgentRuntimeResult> createMemoryUpdateProposal(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace
    ) {
        AgentRuntimeDecision decision = AgentRuntimeDecision.memoryPropose(
            directivePolicy.memoryUpdateProposalArguments(state),
            "Явный запрос пользователя на создание проверяемого предложения по обновлению долговременной памяти."
        );
        traceSupport.addTrace(trace, EVENT_DECISION, "Агентский режим выбрал создание проверяемого предложения по обновлению памяти.", traceSupport.decisionDetails(decision));
        return executionEngine.execute(decision, state, taskId)
            .map(observation -> {
                traceSupport.addTrace(trace, EVENT_OBSERVATION, "Агентский режим получил наблюдение.", traceSupport.observationDetails(observation));
                AgentRuntimeState nextState = new AgentRuntimeState(
                    state.request(),
                    state.context(),
                    state.catalog(),
                    appendObservation(state.observations(), observation),
                    state.iteration() + 1
                );
                String answer = observation.summary();
                traceSupport.addTrace(
                    trace,
                    EVENT_FINAL,
                    "Агентский режим создал предложение по обновлению памяти, ожидающее проверки.",
                    AgentConversationLoopTraceDetails.runtimeUpdateProposal(answer, observation).toMap()
                );
                return new AgentRuntimeResult(answer, false, nextState.observations(), traceSupport.traceSnapshot(trace));
            });
    }

    private Mono<AgentRuntimeResult> finishWithControlledFallback(
        List<Map<String, Object>> trace,
        String reason
    ) {
        String answer = controlledFallbackAnswer(AgentRuntimeDecision.fallback(reason));
        traceSupport.addTrace(
            trace,
            EVENT_FINAL,
            "Агентский режим вернул контролируемый резервный ответ.",
            AgentConversationLoopTraceDetails.controlledFallback(answer, reason).toMap()
        );
        return Mono.just(new AgentRuntimeResult(answer, false, List.of(), traceSupport.traceSnapshot(trace)));
    }

    private Mono<AgentRuntimeResult> finishWithSuppressedPlannerRepairLeak(
        AgentRuntimeState state,
        List<Map<String, Object>> trace,
        int agentCalls
    ) {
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

    private String controlledFallbackAnswer(AgentRuntimeDecision decision) {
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
            || normalized.contains("runtime_planner_repair");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Duration runtimeTimeout() {
        return Duration.ofSeconds(Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds()));
    }

    private Duration plannerTimeout() {
        int seconds = workflowProperties.getRuntimeMaxDurationSeconds();
        return Duration.ofSeconds(Math.max(5, Math.min(30, seconds)));
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }

}
