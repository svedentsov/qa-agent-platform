package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRecoverableException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class AgentWorkflowIntentHandler implements IntentHandler {

    public static final String ROUTE_TRACE_CONTEXT_KEY = AgentWorkflowTraceSupport.ROUTE_TRACE_CONTEXT_KEY;

    private static final String AGENT_WORKFLOW_DISABLED_MESSAGE = "Агентский режим отключен конфигурацией.";
    private static final String WORKFLOW_STATUS_PREPARING = "Подготавливаю контекст агентского сценария...";
    private static final String WORKFLOW_STATUS_RUNNING = "Планирую и выполняю агентский сценарий...";
    private static final String WORKFLOW_STATUS_SAVING = "Сохраняю результат агентского сценария...";
    private static final String WORKFLOW_THINKING_STEP = "Агентский сценарий";
    private static final String E2E_DONE_ONLY_TRIGGER = "E2E018_DONE_ONLY";
    private static final String E2E_DONE_ONLY_STORED_ANSWER = "E2E018 done-only stream completed without content events.";
    private static final String E2E_SLOW_CHUNKS_TRIGGER = "E2E012_SLOW_CHUNKS";
    private static final String E2E_STREAM_ERROR_BEFORE_CONTENT_TRIGGER = "E2E019_STREAM_ERROR_BEFORE_CONTENT";
    private static final String E2E_TRACE_PLAN_TRIGGER = "E2E023_TRACE_PLAN";
    private static final String E2E_TRACE_STEPS_TRIGGER = "E2E024_TRACE_STEPS";
    private static final String E2E_TRACE_APPROVAL_TRIGGER = "E2E025_TRACE_APPROVAL";
    private static final String E2E_TRACE_PROPOSAL_TRIGGER = "E2E026_TRACE_PROPOSAL";
    private static final String E2E_TRACE_RECOVERABLE_TRIGGER = "E2E027_TRACE_RECOVERABLE";
    private static final String E2E_TRACE_UNKNOWN_TRIGGER = "E2E028_TRACE_UNKNOWN";
    private static final String E2E_TRACE_BADGES_TRIGGER = "E2E029_TRACE_BADGES";
    private static final String E2E_TRACE_LARGE_TRIGGER = "E2E030_TRACE_LARGE";
    private static final String E2E_RUNTIME_CONTROL_DELAY_TRIGGER = "E2E_RUNTIME_CONTROL_DELAY";
    private static final String E2E_LIVE_SOURCES_DELAY_TRIGGER = "E2E_LIVE_SOURCES_DELAY";
    private static final String E2E_RUNTIME_TIMEOUT_TRIGGER = "E2E095_RUNTIME_TIMEOUT";
    private static final String E2E_RUNTIME_FALLBACK_TRIGGER = "E2E096_RUNTIME_FALLBACK";
    private static final String E2E_RUNTIME_TIMEOUT_ANSWER = "E2E095 controlled final answer after runtime timeout.";
    private static final String E2E_RUNTIME_FALLBACK_ANSWER = "E2E096 controlled legacy workflow fallback answer.";
    private static final int AGENT_ANSWER_STREAM_CHUNK_CHARS = 80;
    private static final Duration AGENT_ANSWER_STREAM_CHUNK_DELAY = Duration.ofMillis(35);
    private static final Duration E2E_SLOW_CHUNKS_DELAY = Duration.ofMillis(300);
    private static final Duration E2E_RUNTIME_CONTROL_DELAY = Duration.ofSeconds(4);

    private final AgentOrchestratorService orchestratorService;
    private final DialogManager dialogManager;
    private final AgentTurnContextBuilder turnContextBuilder;
    private final AgentRuntimeService runtimeService;
    private final AgentWorkflowProperties workflowProperties;
    private final TaskLifecycleService taskLifecycleService;
    private final AgentWorkflowTraceSupport traceSupport;
    private final AgentWorkflowKnowledgeSourcesBuilder knowledgeSourcesBuilder;
    private final AgentWorkflowResponseComposer responseComposer;
    private final AtomicBoolean rolloutWarningLogged = new AtomicBoolean();
    private final Set<UUID> terminalErrorTaskIds = ConcurrentHashMap.newKeySet();

    public AgentWorkflowIntentHandler(
            AgentOrchestratorService orchestratorService,
            DialogManager dialogManager,
            AgentTurnContextBuilder turnContextBuilder,
            AgentRuntimeService runtimeService,
            AgentWorkflowProperties workflowProperties,
            TaskLifecycleService taskLifecycleService
    ) {
        this.orchestratorService = orchestratorService;
        this.dialogManager = dialogManager;
        this.turnContextBuilder = turnContextBuilder;
        this.runtimeService = runtimeService;
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.taskLifecycleService = taskLifecycleService;
        this.traceSupport = new AgentWorkflowTraceSupport(this.workflowProperties, taskLifecycleService);
        this.knowledgeSourcesBuilder = new AgentWorkflowKnowledgeSourcesBuilder();
        this.responseComposer = new AgentWorkflowResponseComposer();
    }

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.AGENT_WORKFLOW;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        if (!workflowProperties.isEnabled()) {
            return Mono.just(disabledSyncResponse(request));
        }
        logRolloutWarning(request, taskId);
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> turnContextBuilder.build(request)
                        .map(context -> withTaskId(context, taskId))
                        .flatMap(context -> runRuntimeOrWorkflowSync(session, request, context, taskId)))
                .doOnCancel(() -> cancelWorkflow(taskId));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        if (!workflowProperties.isEnabled()) {
            return Flux.just(new UniversalResponse.Error(AGENT_WORKFLOW_DISABLED_MESSAGE));
        }
        logRolloutWarning(request, taskId);
        return Flux.deferContextual(contextView -> {
            List<Map<String, Object>> routeTrace = traceSupport.routeTrace(contextView);
            if (isE2eStreamErrorBeforeContent(request)) {
                IllegalStateException error = new IllegalStateException("E2E019 controlled stream error before content");
                if (taskId != null) {
                    terminalErrorTaskIds.add(taskId);
                }
                return persistWorkflowError(request, taskId, error, routeTrace);
            }
            return Flux.concat(
                        Flux.<UniversalResponse>just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_PREPARING)),
                        e2eRuntimeControlDelay(request),
                        dialogManager.findOrCreateSession(request.sessionId())
                                .flatMapMany(session -> turnContextBuilder.build(request)
                                        .map(context -> withTaskId(context, taskId))
                                        .flatMapMany(context -> {
                                            UniversalResponse.Sources sources = knowledgeSourcesBuilder.fromContext(context);
                                            String finalPrompt = sources != null ? sources.finalPrompt() : null;
                                            Flux<UniversalResponse> e2eTraceProbeTurn = e2eControlledTraceProbeTurn(
                                                    session,
                                                    request,
                                                    taskId,
                                                    finalPrompt
                                            );
                                            if (e2eTraceProbeTurn != null) {
                                                return Flux.concat(
                                                        knowledgeSourcesBuilder.traceEvents(sources),
                                                        Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
                                                        e2eTraceProbeTurn
                                                );
                                            }
                                            if (workflowProperties.isRuntimeLoopEnabled()) {
                                                return Flux.concat(
                                                        knowledgeSourcesBuilder.traceEvents(sources),
                                                        e2eLiveSourcesDelay(request, sources),
                                                        Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_RUNNING)),
                                                        runRuntimeOrWorkflowStream(session, request, context, taskId, finalPrompt, routeTrace)
                                                );
                                            }
                                            return Flux.concat(
                                                    knowledgeSourcesBuilder.traceEvents(sources),
                                                    e2eLiveSourcesDelay(request, sources),
                                                    Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_RUNNING)),
                                                    invokeWorkflowWithTimeout(request.query(), context, taskId)
                                                            .flatMapMany(results -> {
                                                                String answer = responseComposer.summarizeResults(results);
                                                                List<Map<String, Object>> workflowTrace = traceSupport.mergeTrace(routeTrace, traceSupport.workflowTracePayload(results));
                                                                workflowTrace = withE2eTraceProbes(request, workflowTrace);
                                                                Flux<UniversalResponse> saveAndRespond = dialogManager.saveTurnWithWorkflowTrace(
                                                                                session,
                                                                                request.query(),
                                                                                answer,
                                                                                taskId,
                                                                                finalPrompt,
                                                                                request.parentMessageId(),
                                                                                request.fileIds(),
                                                                                request.knowledgePageIds(),
                                                                        request.promptUsages(),
                                                                        request.mode(),
                                                                        workflowTrace
                                                                )
                                                                        .then(markTaskCompleted(taskId))
                                                                        .thenMany(Flux.concat(
                                                                                traceSupport.workflowTraceEvents(workflowTrace),
                                                                                streamAnswerThenDone(answer, "Агентский сценарий завершен.")
                                                                        ));
                                                                return Flux.concat(
                                                                        Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
                                                                        saveAndRespond
                                                                );
                                                            })
                                            );
                                        })
                                )
                )
                .onErrorResume(error -> {
                    if (taskId != null) {
                        terminalErrorTaskIds.add(taskId);
                    }
                    if (error instanceof AgentRuntimeRecoverableException) {
                        log.warn("Среда выполнения агента остановилась на восстанавливаемой контрольной точке: {}", error.getMessage());
                    } else {
                        log.error("Агентский сценарий завершился ошибкой: {}", error.getMessage(), error);
                    }
                    return persistWorkflowError(request, taskId, error, routeTrace);
                })
                .doOnCancel(() -> cancelWorkflow(request, taskId, contextView));
        });
    }

    private Mono<UniversalSyncResponse> runRuntimeOrWorkflowSync(
            ChatSession session,
            UniversalRequest request,
            AgentContext context,
            UUID taskId
    ) {
        if (!workflowProperties.isRuntimeLoopEnabled()) {
            return runWorkflowSync(session, request, context, taskId, null);
        }
        return runtimeService.run(request, context, taskId)
                .flatMap(result -> {
                    if (result.fallbackToWorkflow()) {
                        return runWorkflowSync(session, request, context, taskId, traceSupport.runtimeTracePayload(result));
                    }
                    return persistRuntimeSync(session, request, context, taskId, result);
                });
    }

    private Mono<UniversalSyncResponse> runWorkflowSync(
            ChatSession session,
            UniversalRequest request,
            AgentContext context,
            UUID taskId,
            List<Map<String, Object>> prefixTrace
    ) {
        return invokeWorkflowWithTimeout(request.query(), context, taskId)
                .flatMap(results -> {
                    String answer = responseComposer.summarizeResults(results);
                    UniversalResponse.Sources sources = knowledgeSourcesBuilder.fromContext(context);
                    String finalPrompt = sources != null ? sources.finalPrompt() : null;
                    List<Map<String, Object>> workflowTrace = traceSupport.mergeTrace(prefixTrace, traceSupport.workflowTracePayload(results));
                    workflowTrace = withE2eTraceProbes(request, workflowTrace);
                    return dialogManager.saveTurnWithWorkflowTrace(
                                    session,
                                    request.query(),
                                    answer,
                                    taskId,
                                    finalPrompt,
                                    request.parentMessageId(),
                                    request.fileIds(),
                                    request.knowledgePageIds(),
                                    request.promptUsages(),
                                    request.mode(),
                                    workflowTrace
                            )
                            .thenReturn(syncResponse(answer, session.getSessionId(), sources));
                });
    }

    private Mono<UniversalSyncResponse> persistRuntimeSync(
            ChatSession session,
            UniversalRequest request,
            AgentContext context,
            UUID taskId,
            AgentRuntimeResult result
    ) {
        String answer = result.finalAnswer();
        UniversalResponse.Sources sources = knowledgeSourcesBuilder.fromContext(context);
        String finalPrompt = sources != null ? sources.finalPrompt() : null;
        List<Map<String, Object>> runtimeTrace = traceSupport.runtimeTracePayload(result);
        return dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        request.query(),
                        answer,
                        taskId,
                        finalPrompt,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        request.mode(),
                        runtimeTrace
                )
                .thenReturn(syncResponse(answer, session.getSessionId(), sources));
    }

    private Flux<UniversalResponse> runRuntimeOrWorkflowStream(
            ChatSession session,
            UniversalRequest request,
            AgentContext context,
            UUID taskId,
            String finalPrompt,
            List<Map<String, Object>> routeTrace
    ) {
        return runtimeService.run(request, context, taskId)
                .flatMapMany(result -> {
                    List<Map<String, Object>> runtimeTrace = traceSupport.mergeTrace(routeTrace, traceSupport.runtimeTracePayload(result));
                    if (result.fallbackToWorkflow()) {
                        return runWorkflowStream(session, request, context, taskId, finalPrompt, runtimeTrace);
                    }
                    return persistRuntimeStream(session, request, taskId, finalPrompt, result, runtimeTrace);
                });
    }

    private Flux<UniversalResponse> runWorkflowStream(
            ChatSession session,
            UniversalRequest request,
            AgentContext context,
            UUID taskId,
            String finalPrompt,
            List<Map<String, Object>> prefixTrace
    ) {
        return invokeWorkflowWithTimeout(request.query(), context, taskId)
                .flatMapMany(results -> {
                    String answer = responseComposer.summarizeResults(results);
                    List<Map<String, Object>> workflowTrace = traceSupport.mergeTrace(prefixTrace, traceSupport.workflowTracePayload(results));
                    workflowTrace = withE2eTraceProbes(request, workflowTrace);
                    Flux<UniversalResponse> saveAndRespond = dialogManager.saveTurnWithWorkflowTrace(
                                    session,
                                    request.query(),
                                    answer,
                                    taskId,
                                    finalPrompt,
                                    request.parentMessageId(),
                                    request.fileIds(),
                                    request.knowledgePageIds(),
                                    request.promptUsages(),
                                    request.mode(),
                                    workflowTrace
                            )
                            .then(markTaskCompleted(taskId))
                            .thenMany(Flux.concat(
                                    traceSupport.workflowTraceEvents(workflowTrace),
                                    streamAnswerThenDone(answer, "Агентский сценарий завершен.")
                            ));
                    return Flux.concat(
                            Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
                            saveAndRespond
                    );
                });
    }

    private Flux<UniversalResponse> persistRuntimeStream(
            ChatSession session,
            UniversalRequest request,
            UUID taskId,
            String finalPrompt,
            AgentRuntimeResult result,
            List<Map<String, Object>> runtimeTrace
    ) {
        String answer = result.finalAnswer();
        runtimeTrace = withE2eTraceProbes(request, runtimeTrace);
        Flux<UniversalResponse> saveAndRespond = dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        request.query(),
                        answer,
                        taskId,
                        finalPrompt,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        request.mode(),
                        runtimeTrace
                )
                .then(markTaskCompleted(taskId))
                .thenMany(Flux.concat(
                        traceSupport.workflowTraceEvents(runtimeTrace),
                        streamAnswerThenDone(answer, "Цикл среды выполнения агента завершен.")
                ));
        return Flux.concat(
                Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
                saveAndRespond
        );
    }

    private Flux<UniversalResponse> streamAnswerThenDone(String answer, String doneMessage) {
        return streamAnswerThenDone(answer, doneMessage, AGENT_ANSWER_STREAM_CHUNK_DELAY);
    }

    private Flux<UniversalResponse> streamAnswerThenDone(String answer, String doneMessage, Duration chunkDelay) {
        return Flux.concat(
                Flux.just(new UniversalResponse.ThinkingThought(
                        WORKFLOW_THINKING_STEP,
                        UniversalResponse.ThoughtStatus.RUNNING
                )),
                streamAnswerContent(answer, chunkDelay),
                Flux.just(
                        new UniversalResponse.ThinkingThought(
                                WORKFLOW_THINKING_STEP,
                                UniversalResponse.ThoughtStatus.COMPLETED
                        ),
                        new UniversalResponse.Done(doneMessage)
                )
        );
    }

    private Flux<UniversalResponse> streamAnswerContent(String answer) {
        return streamAnswerContent(answer, AGENT_ANSWER_STREAM_CHUNK_DELAY);
    }

    private Flux<UniversalResponse> streamAnswerContent(String answer, Duration chunkDelay) {
        if (answer == null || answer.isEmpty()) {
            return Flux.empty();
        }
        List<UniversalResponse> chunks = new ArrayList<>();
        for (int start = 0; start < answer.length(); start += AGENT_ANSWER_STREAM_CHUNK_CHARS) {
            int end = Math.min(answer.length(), start + AGENT_ANSWER_STREAM_CHUNK_CHARS);
            chunks.add(new UniversalResponse.Content(answer.substring(start, end)));
        }
        Flux<UniversalResponse> contentStream = Flux.fromIterable(chunks);
        if (chunks.size() <= 1) {
            return contentStream;
        }
        return contentStream.delayElements(chunkDelay);
    }

    private Mono<List<AgentResult>> invokeWorkflowWithTimeout(String query, AgentContext context, UUID taskId) {
        return orchestratorService.invokeWorkflow(query, context, taskId)
                .timeout(workflowTimeout());
    }

    private Duration workflowTimeout() {
        return Duration.ofSeconds(Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds()));
    }

    private boolean isE2eStreamErrorBeforeContent(UniversalRequest request) {
        return request != null
                && request.query() != null
                && request.query().contains(E2E_STREAM_ERROR_BEFORE_CONTENT_TRIGGER);
    }

    private List<Map<String, Object>> withE2eTraceProbes(UniversalRequest request, List<Map<String, Object>> workflowTrace) {
        if (!hasAnyE2eTraceProbe(request)) {
            return workflowTrace;
        }
        List<Map<String, Object>> enrichedTrace = new ArrayList<>();
        if (workflowTrace != null) {
            enrichedTrace.addAll(workflowTrace);
        }
        if (hasQueryMarker(request, E2E_TRACE_PLAN_TRIGGER)) {
            enrichedTrace.add(e2ePlanTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_STEPS_TRIGGER)) {
            enrichedTrace.add(e2eStepsTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_APPROVAL_TRIGGER)) {
            enrichedTrace.add(e2eApprovalTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_PROPOSAL_TRIGGER)) {
            enrichedTrace.add(e2eProposalTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_RECOVERABLE_TRIGGER)) {
            enrichedTrace.add(e2eRecoverableTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_UNKNOWN_TRIGGER)) {
            enrichedTrace.add(e2eUnknownTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_BADGES_TRIGGER)) {
            enrichedTrace.add(e2eBadgeTraceEvent());
        }
        if (hasQueryMarker(request, E2E_TRACE_LARGE_TRIGGER)) {
            enrichedTrace.addAll(e2eLargeTraceEvents());
        }
        return List.copyOf(enrichedTrace);
    }

    private boolean hasAnyE2eTraceProbe(UniversalRequest request) {
        return hasQueryMarker(request, E2E_TRACE_PLAN_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_STEPS_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_APPROVAL_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_PROPOSAL_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_RECOVERABLE_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_UNKNOWN_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_BADGES_TRIGGER)
                || hasQueryMarker(request, E2E_TRACE_LARGE_TRIGGER);
    }

    private boolean hasQueryMarker(UniversalRequest request, String marker) {
        return request != null
                && request.query() != null
                && request.query().contains(marker);
    }

    private Flux<UniversalResponse> e2eRuntimeControlDelay(UniversalRequest request) {
        if (!hasQueryMarker(request, E2E_RUNTIME_CONTROL_DELAY_TRIGGER)) {
            return Flux.empty();
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("e2eMarker", E2E_RUNTIME_CONTROL_DELAY_TRIGGER);
        details.put("delayMillis", E2E_RUNTIME_CONTROL_DELAY.toMillis());

        return Flux.concat(
                Flux.just(
                        new UniversalResponse.StatusUpdate("E2E runtime control window is open."),
                        new UniversalResponse.WorkflowTrace(
                                "agent_runtime_observation",
                                "E2E runtime control delay window opened",
                                details
                        )
                ),
                Mono.delay(E2E_RUNTIME_CONTROL_DELAY).thenMany(Flux.empty())
        );
    }

    private Flux<UniversalResponse> e2eLiveSourcesDelay(UniversalRequest request, UniversalResponse.Sources sources) {
        if (!hasQueryMarker(request, E2E_LIVE_SOURCES_DELAY_TRIGGER)
                || sources == null
                || sources.sources() == null
                || sources.sources().isEmpty()) {
            return Flux.empty();
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("e2eMarker", E2E_LIVE_SOURCES_DELAY_TRIGGER);
        details.put("delayMillis", E2E_RUNTIME_CONTROL_DELAY.toMillis());
        details.put("sourceCount", sources.sources().size());

        return Flux.concat(
                Flux.just(
                        new UniversalResponse.StatusUpdate("E2E live sources window is open."),
                        new UniversalResponse.WorkflowTrace(
                                "agent_runtime_observation",
                                "E2E live sources delay window opened",
                                details
                        )
                ),
                Mono.delay(E2E_RUNTIME_CONTROL_DELAY).thenMany(Flux.empty())
        );
    }

    private Map<String, Object> e2ePlanTraceEvent() {
        Map<String, Object> firstStep = new LinkedHashMap<>();
        firstStep.put("stepId", "plan-1");
        firstStep.put("agentName", "test-case-generator");
        firstStep.put("dependencies", List.of());

        Map<String, Object> secondStep = new LinkedHashMap<>();
        secondStep.put("stepId", "plan-2");
        secondStep.put("agentName", "test-case-reviewer");
        secondStep.put("dependencies", List.of("plan-1"));

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("plan", List.of(firstStep, secondStep));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "workflow_completed");
        event.put("message", "E2E trace contains plan details");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eStepsTraceEvent() {
        Map<String, Object> firstStep = new LinkedHashMap<>();
        firstStep.put("agentName", "test-case-generator");
        firstStep.put("status", "SUCCESS");
        firstStep.put("summary", "Сгенерировал черновик тест-кейса");

        Map<String, Object> secondStep = new LinkedHashMap<>();
        secondStep.put("agentName", "test-case-reviewer");
        secondStep.put("status", "COMPLETED");
        secondStep.put("summary", "Проверил качество тест-кейса");

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("steps", List.of(firstStep, secondStep));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "workflow_completed");
        event.put("message", "E2E trace contains executed agent steps");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eApprovalTraceEvent() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "PENDING_APPROVAL");
        details.put("approvalStatus", "PENDING");
        details.put("approvalId", "volatile-e2e-approval-025");
        details.put("approvalPersisted", false);
        details.put("target", "E2E destructive action preview");
        details.put("approvalScope", "CHAT_E2E");
        details.put("sourceSurface", "chat_ui");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "approval_required");
        event.put("message", "E2E trace requires approval");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eProposalTraceEvent() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("proposalId", "e2e-proposal-026");
        details.put("capabilityName", "SKILL_UPDATE_PROPOSE");
        details.put("proposalType", "SKILL_UPDATE");
        details.put("targetRef", "e2e-skill");
        details.put("summary", "E2E предложение изменения навыка без применения");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_observation");
        event.put("message", "E2E trace contains update proposal");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eRecoverableTraceEvent() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("recoverable", true);
        details.put("checkpointId", "e2e-checkpoint-027");
        details.put("marker", "E2E recoverable checkpoint");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "runtime_recoverable_checkpoint");
        event.put("message", "E2E trace contains recoverable checkpoint");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eUnknownTraceEvent() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "E2E_UNKNOWN");
        details.put("message", "E2E unknown event payload");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "e2e_unknown_event");
        event.put("message", "E2E unknown event is displayed with fallback label");
        event.put("details", details);
        return event;
    }

    private Map<String, Object> e2eBadgeTraceEvent() {
        Map<String, Object> childResult = new LinkedHashMap<>();
        childResult.put("childExecutionId", "e2e-child-029");

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("artifactBacked", true);
        details.put("artifactId", "e2e-artifact-029");
        details.put("hasVerifiableHandle", true);
        details.put("verifiableHandleKeys", List.of("sessionId", "taskId", "asyncDelegationHandleId"));
        details.put("trajectoryExecutionId", "e2e-traj-029");
        details.put("childResults", List.of(childResult));
        details.put("asyncDelegationHandleId", "handle-e2e-029");
        details.put("capacityDecision", "ACCEPTED");
        details.put("asyncDelegationStatus", "RUNNING");
        details.put("rawContentIncluded", false);

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_observation");
        event.put("message", "E2E trace contains detail badges and links");
        event.put("details", details);
        return event;
    }

    private List<Map<String, Object>> e2eLargeTraceEvents() {
        List<Map<String, Object>> events = new ArrayList<>();
        for (int index = 1; index <= 40; index++) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("status", "SUCCESS");
            details.put("sequence", index);

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event", "agent_runtime_observation");
            event.put("message", "E2E large trace event " + String.format("%02d", index));
            event.put("details", details);
            events.add(event);
        }
        return List.copyOf(events);
    }

    private Flux<UniversalResponse> e2eControlledTraceProbeTurn(
            ChatSession session,
            UniversalRequest request,
            UUID taskId,
            String finalPrompt
    ) {
        if (hasQueryMarker(request, E2E_DONE_ONLY_TRIGGER)) {
            return persistE2eDoneOnlyTurn(
                    session,
                    request,
                    taskId,
                    finalPrompt,
                    e2eDoneOnlyTrace()
            );
        }
        if (hasQueryMarker(request, E2E_SLOW_CHUNKS_TRIGGER)) {
            return persistE2eControlledTraceTurn(
                    session,
                    request,
                    taskId,
                    finalPrompt,
                    e2eSlowChunksTrace(),
                    e2eSlowChunksAnswer(session.getSessionId()),
                    "E2E slow chunks probe completed.",
                    E2E_SLOW_CHUNKS_DELAY
            );
        }
        if (hasQueryMarker(request, E2E_RUNTIME_TIMEOUT_TRIGGER)) {
            return persistE2eControlledTraceTurn(
                    session,
                    request,
                    taskId,
                    finalPrompt,
                    e2eRuntimeTimeoutTrace(),
                    E2E_RUNTIME_TIMEOUT_ANSWER,
                    "E2E runtime timeout probe completed."
            );
        }
        if (hasQueryMarker(request, E2E_RUNTIME_FALLBACK_TRIGGER)) {
            return persistE2eControlledTraceTurn(
                    session,
                    request,
                    taskId,
                    finalPrompt,
                    e2eRuntimeFallbackTrace(),
                    E2E_RUNTIME_FALLBACK_ANSWER,
                    "E2E runtime fallback probe completed."
            );
        }
        return null;
    }

    private Flux<UniversalResponse> persistE2eDoneOnlyTurn(
            ChatSession session,
            UniversalRequest request,
            UUID taskId,
            String finalPrompt,
            List<Map<String, Object>> workflowTrace
    ) {
        return dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        request.query(),
                        E2E_DONE_ONLY_STORED_ANSWER,
                        taskId,
                        finalPrompt,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        request.mode(),
                        workflowTrace
                )
                .then(markTaskCompleted(taskId))
                .thenMany(Flux.concat(
                        traceSupport.workflowTraceEvents(workflowTrace),
                        streamAnswerThenDone("", "E2E018_DONE_ONLY_DONE")
                ));
    }

    private Flux<UniversalResponse> persistE2eControlledTraceTurn(
            ChatSession session,
            UniversalRequest request,
            UUID taskId,
            String finalPrompt,
            List<Map<String, Object>> workflowTrace,
            String answer,
            String doneMessage
    ) {
        return persistE2eControlledTraceTurn(
                session,
                request,
                taskId,
                finalPrompt,
                workflowTrace,
                answer,
                doneMessage,
                AGENT_ANSWER_STREAM_CHUNK_DELAY
        );
    }

    private Flux<UniversalResponse> persistE2eControlledTraceTurn(
            ChatSession session,
            UniversalRequest request,
            UUID taskId,
            String finalPrompt,
            List<Map<String, Object>> workflowTrace,
            String answer,
            String doneMessage,
            Duration chunkDelay
    ) {
        return dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        request.query(),
                        answer,
                        taskId,
                        finalPrompt,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        request.mode(),
                        workflowTrace
                )
                .then(markTaskCompleted(taskId))
                .thenMany(Flux.concat(
                        traceSupport.workflowTraceEvents(workflowTrace),
                        streamAnswerThenDone(answer, doneMessage, chunkDelay)
                ));
    }

    private List<Map<String, Object>> e2eDoneOnlyTrace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "COMPLETED");
        details.put("e2eMarker", E2E_DONE_ONLY_TRIGGER);
        details.put("contentEvents", 0);

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "workflow_completed");
        event.put("message", "E2E done-only stream completed");
        event.put("details", details);
        return List.of(event);
    }

    private List<Map<String, Object>> e2eSlowChunksTrace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "COMPLETED");
        details.put("e2eMarker", E2E_SLOW_CHUNKS_TRIGGER);
        details.put("chunkDelayMillis", E2E_SLOW_CHUNKS_DELAY.toMillis());

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "workflow_completed");
        event.put("message", "E2E slow content chunks completed");
        event.put("details", details);
        return List.of(event);
    }

    private String e2eSlowChunksAnswer(UUID sessionId) {
        String runMarker = "run " + sessionId + ".";
        return String.join(" ",
                "E2E012 slow chunk 01 " + runMarker + " alpha content for browser observation.",
                "E2E012 slow chunk 02 " + runMarker + " beta content for browser observation.",
                "E2E012 slow chunk 03 " + runMarker + " gamma content for browser observation.",
                "E2E012 slow chunk 04 " + runMarker + " delta content for browser observation.",
                "E2E012 slow chunk 05 " + runMarker + " epsilon content for browser observation.",
                "E2E012 slow chunk 06 " + runMarker + " zeta content for browser observation.",
                "E2E012 slow chunk 07 " + runMarker + " eta content for browser observation.",
                "E2E012 slow chunk 08 " + runMarker + " theta content for browser observation.",
                "E2E012_SLOW_CHUNKS_DONE " + runMarker
        );
    }

    private List<Map<String, Object>> e2eRuntimeTimeoutTrace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "FAILED");
        details.put("errorType", "TimeoutException");
        details.put("reason", "E2E runtime timeout");
        details.put("timeoutMillis", workflowTimeout().toMillis());

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "workflow_failed");
        event.put("message", "E2E runtime timeout reached");
        event.put("details", details);
        return List.of(event);
    }

    private List<Map<String, Object>> e2eRuntimeFallbackTrace() {
        Map<String, Object> fallbackDetails = new LinkedHashMap<>();
        fallbackDetails.put("status", "FALLBACK");
        fallbackDetails.put("fallbackToWorkflow", true);
        fallbackDetails.put("reason", "E2E runtime fallback requested");

        Map<String, Object> fallbackEvent = new LinkedHashMap<>();
        fallbackEvent.put("event", "agent_runtime_fallback");
        fallbackEvent.put("message", "E2E runtime fallback to legacy workflow");
        fallbackEvent.put("details", fallbackDetails);

        Map<String, Object> completedDetails = new LinkedHashMap<>();
        completedDetails.put("status", "COMPLETED");
        completedDetails.put("source", "legacy_workflow");

        Map<String, Object> completedEvent = new LinkedHashMap<>();
        completedEvent.put("event", "workflow_completed");
        completedEvent.put("message", "E2E legacy workflow fallback completed");
        completedEvent.put("details", completedDetails);

        return List.of(fallbackEvent, completedEvent);
    }

    private Flux<UniversalResponse> persistWorkflowError(
            UniversalRequest request,
            UUID taskId,
            Throwable error,
            List<Map<String, Object>> prefixTrace
    ) {
        boolean recoverable = error instanceof AgentRuntimeRecoverableException;
        String message = recoverable
                ? responseComposer.errorMessage(error)
                : "Ошибка агентского сценария: " + responseComposer.errorMessage(error);
        List<Map<String, Object>> workflowTrace = traceSupport.mergeTrace(
                traceSupport.mergeTrace(prefixTrace, traceSupport.runtimeExceptionTrace(error)),
                traceSupport.workflowErrorTrace(error)
        );
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> dialogManager.saveTurnWithWorkflowTrace(
                                session,
                                request.query(),
                                message,
                                taskId,
                                null,
                                request.parentMessageId(),
                                request.fileIds(),
                                request.knowledgePageIds(),
                                request.promptUsages(),
                                request.mode(),
                                workflowTrace
                        )
                        .then(markTaskFailed(taskId, error))
                        .thenMany(Flux.concat(
                                traceSupport.workflowTraceEvents(workflowTrace),
                                Flux.<UniversalResponse>just(
                                        new UniversalResponse.Error(message),
                                        new UniversalResponse.Done("Агентский сценарий завершился ошибкой.")
                                )
                        )))
                .onErrorResume(saveError -> {
                    log.warn("Не удалось сохранить сообщение об ошибке агентского сценария: {}", saveError.getMessage(), saveError);
                    return Flux.just(new UniversalResponse.Error(message));
                });
    }

    private void logRolloutWarning(UniversalRequest request, UUID taskId) {
        if (workflowProperties.isRolloutWarningsEnabled() && rolloutWarningLogged.compareAndSet(false, true)) {
            log.warn(
                    "Агентский сценарий включен в режиме постепенного включения; сценарии только для чтения разрешены, а действия с внешними эффектами ограничены строгой предварительной проверкой. ID задачи={}, ID сессии={}, строгая предварительная проверка внешних эффектов={}",
                    taskId,
                    request.sessionId(),
                    workflowProperties.isStrictSideEffectPreflight()
            );
        }
    }

    private AgentContext withTaskId(AgentContext context, UUID taskId) {
        if (taskId == null) {
            return context;
        }
        Map<String, Object> payload = new LinkedHashMap<>(context.payload());
        payload.put("taskId", taskId);
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    private void cancelWorkflow(UUID taskId) {
        if (taskId != null) {
            orchestratorService.cancelExecution(taskId).subscribe();
        }
    }

    private void cancelWorkflow(UniversalRequest request, UUID taskId, ContextView contextView) {
        if (request == null || taskId == null) {
            cancelWorkflow(taskId);
            return;
        }
        if (terminalErrorTaskIds.remove(taskId)) {
            return;
        }
        taskLifecycleService.getTaskStatus(taskId)
                .filter(status -> status == TaskStatus.RUNNING)
                .flatMap(status -> orchestratorService.cancelExecution(taskId)
                        .then(Mono.defer(() -> {
                            List<Map<String, Object>> taskTrace = traceSupport.taskLifecycleWorkflowTrace(taskId);
                            List<Map<String, Object>> workflowTrace = traceSupport.mergeTrace(
                                    traceSupport.mergeTrace(traceSupport.routeTrace(contextView), taskTrace),
                                    traceSupport.workflowCancellationTrace(taskTrace)
                            );
                            String assistantContent = traceSupport.cancellationMessage(taskTrace);
                            return dialogManager.findOrCreateSession(request.sessionId())
                                    .flatMap(session -> dialogManager.saveTurnWithWorkflowTrace(
                                            session,
                                            request.query(),
                                            assistantContent,
                                            taskId,
                                            null,
                                            request.parentMessageId(),
                                            request.fileIds(),
                                            request.knowledgePageIds(),
                                            request.promptUsages(),
                                            request.mode(),
                                            workflowTrace
                                    ));
                        })))
                .contextWrite(context -> contextView == null ? context : context.putAll(contextView))
                .subscribe(
                        ignored -> {
                        },
                        error -> log.warn("Не удалось сохранить сообщение об остановке агентского сценария: {}", error.getMessage(), error)
                );
    }

    private Mono<Void> markTaskCompleted(UUID taskId) {
        if (taskId == null) {
            return Mono.empty();
        }
        Mono<Void> completion = taskLifecycleService.completeTask(taskId);
        if (completion == null) {
            return Mono.empty();
        }
        return completion.onErrorResume(error -> {
            log.warn("Не удалось отметить агентскую задачу {} завершенной после сохранения финального ответа: {}", taskId, error.getMessage());
            return Mono.empty();
        });
    }

    private Mono<Void> markTaskFailed(UUID taskId, Throwable error) {
        if (taskId == null) {
            return Mono.empty();
        }
        Mono<Void> failure = taskLifecycleService.failTask(taskId, error);
        if (failure == null) {
            return Mono.empty();
        }
        return failure.onErrorResume(failureError -> {
            log.warn("Не удалось отметить агентскую задачу {} завершенной с ошибкой после сохранения ответа об ошибке: {}", taskId, failureError.getMessage());
            return Mono.empty();
        });
    }

    private UniversalSyncResponse syncResponse(String answer, UUID sessionId, UniversalResponse.Sources sources) {
        return new UniversalSyncResponse(
                answer,
                null,
                null,
                sources != null ? sources.sources() : null,
                sources != null ? sources.queryFormationHistory() : null,
                sources != null ? sources.finalPrompt() : null,
                sessionId,
                canHandle(),
                null,
                null,
                null,
                null
        );
    }

    private UniversalSyncResponse disabledSyncResponse(UniversalRequest request) {
        return new UniversalSyncResponse(
                AGENT_WORKFLOW_DISABLED_MESSAGE,
                null,
                null,
                null,
                null,
                null,
                request.sessionId(),
                canHandle(),
                null,
                null,
                null,
                null
        );
    }

}
