package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentWorkflowIntentHandler implements IntentHandler {

    private static final String WORKFLOW_CONTEXT_RETRIEVED = "workflow_context_retrieved";
    private static final String WORKFLOW_COMPLETED = "workflow_completed";
    private static final String WORKFLOW_FAILED = "workflow_failed";
    private static final String WORKFLOW_CANCELLED = "workflow_cancelled";
    private static final String AGENT_WORKFLOW_DISABLED_MESSAGE = "Агентский режим отключен конфигурацией.";
    private static final String WORKFLOW_STATUS_PREPARING = "Подготавливаю контекст агентского сценария...";
    private static final String WORKFLOW_STATUS_RUNNING = "Планирую и выполняю агентский сценарий...";
    private static final String WORKFLOW_STATUS_SAVING = "Сохраняю результат агентского сценария...";
    private static final String WORKFLOW_CANCELLED_MESSAGE = "Агентский сценарий остановлен пользователем.";

    private final AgentOrchestratorService orchestratorService;
    private final DialogManager dialogManager;
    private final AgentWorkflowContextEnricher contextEnricher;
    private final AgentWorkflowProperties workflowProperties;
    private final AtomicBoolean rolloutWarningLogged = new AtomicBoolean();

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
                .flatMap(session -> contextEnricher.enrich(request)
                        .map(context -> withTaskId(context, taskId))
                        .flatMap(context -> orchestratorService.invokeWorkflow(request.query(), context, taskId)
                                .flatMap(results -> {
                                    String answer = summarizeResults(results);
                                    UniversalResponse.Sources sources = knowledgeContextSources(context);
                                    String finalPrompt = sources != null ? sources.finalPrompt() : null;
                                    List<Map<String, Object>> workflowTrace = workflowTracePayload(results);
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
                                })))
                .doOnCancel(() -> cancelWorkflow(taskId));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        if (!workflowProperties.isEnabled()) {
            return Flux.just(new UniversalResponse.Error(AGENT_WORKFLOW_DISABLED_MESSAGE));
        }
        logRolloutWarning(request, taskId);
        return Flux.deferContextual(contextView -> Flux.concat(
                        Flux.<UniversalResponse>just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_PREPARING)),
                        dialogManager.findOrCreateSession(request.sessionId())
                                .flatMapMany(session -> contextEnricher.enrich(request)
                                        .map(context -> withTaskId(context, taskId))
                                        .flatMapMany(context -> {
                                            UniversalResponse.Sources sources = knowledgeContextSources(context);
                                            String finalPrompt = sources != null ? sources.finalPrompt() : null;
                                            return Flux.concat(
                                                    knowledgeTraceEvents(sources),
                                                    Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_RUNNING)),
                                                    orchestratorService.invokeWorkflow(request.query(), context, taskId)
                                                            .flatMapMany(results -> {
                                                                String answer = summarizeResults(results);
                                                                List<Map<String, Object>> workflowTrace = workflowTracePayload(results);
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
                                                                        .thenMany(Flux.concat(
                                                                                workflowTraceEvents(workflowTrace),
                                                                                Flux.<UniversalResponse>just(
                                                                                        new UniversalResponse.Content(answer),
                                                                                    new UniversalResponse.Done("Агентский сценарий завершен.")
                                                                                )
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
                    log.error("Агентский сценарий завершился ошибкой: {}", error.getMessage(), error);
                    return persistWorkflowError(request, taskId, error);
                })
                .doOnCancel(() -> cancelWorkflow(request, taskId, contextView)));
    }

    private Flux<UniversalResponse> persistWorkflowError(UniversalRequest request, UUID taskId, Throwable error) {
        String message = "Ошибка агентского сценария: " + errorMessage(error);
        List<Map<String, Object>> workflowTrace = workflowErrorTrace(error);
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
                        .thenMany(Flux.concat(
                                workflowTraceEvents(workflowTrace),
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
                    "Агентский сценарий включен в rollout-режиме; read-only сценарии разрешены, а действия с внешними эффектами ограничены строгой предварительной проверкой. taskId={}, sessionId={}, strictSideEffectPreflight={}",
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
        cancelWorkflow(taskId);
        if (request == null) {
            return;
        }
        List<Map<String, Object>> workflowTrace = workflowCancellationTrace();
        dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        request.query(),
                        WORKFLOW_CANCELLED_MESSAGE,
                        taskId,
                        null,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        request.mode(),
                        workflowTrace
                ))
                .contextWrite(context -> contextView == null ? context : context.putAll(contextView))
                .subscribe(
                        ignored -> {
                        },
                        error -> log.warn("Не удалось сохранить сообщение об остановке агентского сценария: {}", error.getMessage(), error)
                );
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

    private Flux<UniversalResponse> knowledgeTraceEvents(UniversalResponse.Sources sources) {
        if (sources == null || sources.sources().isEmpty()) {
            return Flux.empty();
        }
        return Flux.just(
                new UniversalResponse.StatusUpdate(WORKFLOW_CONTEXT_RETRIEVED + ": " + sources.sources().size() + " source(s)"),
                sources
        );
    }

    private Flux<UniversalResponse> workflowTraceEvents(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return Flux.empty();
        }
        return Flux.fromIterable(trace)
                .map(event -> new UniversalResponse.WorkflowTrace(
                        stringValue(event.get("event")),
                        stringValue(event.get("message")),
                        detailsValue(event.get("details"))
                ));
    }

    private List<Map<String, Object>> workflowErrorTrace(Throwable error) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("errorType", error.getClass().getSimpleName());
        details.put("message", errorMessage(error));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_FAILED);
        event.put("message", "Агентский сценарий завершился ошибкой");
        event.put("details", details);
        return List.of(event);
    }

    private List<Map<String, Object>> workflowCancellationTrace() {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "CANCELLED");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_CANCELLED);
        event.put("message", WORKFLOW_CANCELLED_MESSAGE);
        event.put("details", details);
        return List.of(event);
    }

    private List<Map<String, Object>> workflowTracePayload(List<AgentResult> results) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }
        Optional<AgentResult> traceResult = workflowTraceResult(results);
        if (traceResult.isEmpty()) {
            return null;
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", WORKFLOW_COMPLETED);
        event.put("message", "Трассировка агентского сценария");
        event.put("details", traceResult.get().details() == null ? Map.of() : traceResult.get().details());
        return List.of(event);
    }

    private Optional<AgentResult> workflowTraceResult(List<AgentResult> results) {
        if (results == null) {
            return Optional.empty();
        }
        return results.stream()
                .filter(result -> AgentOrchestratorService.WORKFLOW_TRACE_AGENT.equals(result.agentName()))
                .findFirst();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> detailsValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private UniversalResponse.Sources knowledgeContextSources(AgentContext context) {
        Object raw = context.payload().get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
        if (!(raw instanceof Map<?, ?> knowledgeContext)) {
            return null;
        }

        List<SourceCitation> citations = sourceCitations(knowledgeContext);
        if (citations.isEmpty()) {
            return null;
        }

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("event", WORKFLOW_CONTEXT_RETRIEVED);
        trace.put("sourceCount", knowledgeContext.get("sourceCount"));
        trace.put("truncated", knowledgeContext.get("truncated"));
        trace.put("policy", knowledgeContext.get("policy"));
        trace.put("sources", sourceDescriptors(knowledgeContext));

        List<QueryFormationStep> history = List.of(new QueryFormationStep(
                WORKFLOW_CONTEXT_RETRIEVED,
                "Loaded explicit knowledge/file context for the agent workflow planner.",
                trace
        ));
        return new UniversalResponse.Sources(citations, history, tracePrompt(trace));
    }

    private List<SourceCitation> sourceCitations(Map<?, ?> knowledgeContext) {
        Object rawSnippets = knowledgeContext.get("snippets");
        if (!(rawSnippets instanceof List<?> snippets)) {
            return List.of();
        }

        List<SourceCitation> citations = new ArrayList<>();
        for (Object rawSnippet : snippets) {
            if (rawSnippet instanceof Map<?, ?> snippet) {
                SourceCitation citation = sourceCitation(snippet, knowledgeContext);
                if (citation != null) {
                    citations.add(citation);
                }
            }
        }
        return citations;
    }

    private SourceCitation sourceCitation(Map<?, ?> snippet, Map<?, ?> knowledgeContext) {
        String text = stringValue(snippet.get("text"));
        if (text == null || text.isBlank()) {
            return null;
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("event", WORKFLOW_CONTEXT_RETRIEVED);
        metadata.put("policy", knowledgeContext.get("policy"));
        copyIfPresent(snippet, metadata, "ordinal");
        copyIfPresent(snippet, metadata, "source");
        copyIfPresent(snippet, metadata, "docType");
        copyIfPresent(snippet, metadata, "pageId");
        copyIfPresent(snippet, metadata, "fileId");
        copyIfPresent(snippet, metadata, "truncated");

        return new SourceCitation(
                sourceName(snippet),
                text,
                metadata,
                stringValue(snippet.get("chunkId")),
                null
        );
    }

    private List<Map<String, Object>> sourceDescriptors(Map<?, ?> knowledgeContext) {
        Object rawSources = knowledgeContext.get("sources");
        if (!(rawSources instanceof List<?> sources)) {
            return List.of();
        }
        List<Map<String, Object>> descriptors = new ArrayList<>();
        for (Object rawSource : sources) {
            if (rawSource instanceof Map<?, ?> source) {
                Map<String, Object> descriptor = new LinkedHashMap<>();
                copyIfPresent(source, descriptor, "ordinal");
                copyIfPresent(source, descriptor, "source");
                copyIfPresent(source, descriptor, "docType");
                copyIfPresent(source, descriptor, "chunkId");
                copyIfPresent(source, descriptor, "pageId");
                copyIfPresent(source, descriptor, "fileId");
                descriptors.add(descriptor);
            }
        }
        return descriptors;
    }

    private String tracePrompt(Map<String, Object> trace) {
        return WORKFLOW_CONTEXT_RETRIEVED
                + "\nsourceCount: " + Objects.toString(trace.get("sourceCount"), "0")
                + "\ntruncated: " + Objects.toString(trace.get("truncated"), "false")
                + "\npolicy: " + Objects.toString(trace.get("policy"), "");
    }

    private String sourceName(Map<?, ?> snippet) {
        String source = stringValue(snippet.get("source"));
        if (source != null && !source.isBlank()) {
            return source;
        }
        String docType = stringValue(snippet.get("docType"));
        return docType != null && !docType.isBlank() ? docType : "agent-workflow-context";
    }

    private void copyIfPresent(Map<?, ?> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : Objects.toString(value);
    }

    private String summarizeResults(List<AgentResult> results) {
        List<AgentResult> userResults = userVisibleResults(results);
        if (userResults.isEmpty()) {
            return "Агентский сценарий завершился без результата.";
        }
        if (userResults.size() == 1) {
            return summaryOrStatus(userResults.getFirst());
        }

        StringBuilder summary = new StringBuilder("Агентский сценарий завершен:\n");
        for (AgentResult result : userResults) {
            String agentName = result.agentName() == null || result.agentName().isBlank()
                    ? "agent"
                    : result.agentName();
            summary.append("- ")
                    .append(agentName)
                    .append(": ")
                    .append(summaryOrStatus(result))
                    .append('\n');
        }
        return summary.toString().trim();
    }

    private List<AgentResult> userVisibleResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .filter(result -> !AgentOrchestratorService.WORKFLOW_TRACE_AGENT.equals(result.agentName()))
                .toList();
    }

    private String summaryOrStatus(AgentResult result) {
        String primaryDetailsText = primaryDetailsText(result.details());
        if (primaryDetailsText != null) {
            return primaryDetailsText;
        }
        if (result.summary() != null && !result.summary().isBlank()) {
            return result.summary();
        }
        return "Статус: " + result.status();
    }

    private String primaryDetailsText(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        for (String key : List.of("explanation", "response", "answer", "result", "message", "summary")) {
            String value = stringValue(details.get(key));
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        Object data = details.get("data");
        if (data instanceof Map<?, ?> dataMap) {
            Map<String, Object> nested = new LinkedHashMap<>();
            dataMap.forEach((key, value) -> {
                if (key instanceof String stringKey) {
                    nested.put(stringKey, value);
                }
            });
            return primaryDetailsText(nested);
        }
        return null;
    }

    private String errorMessage(Throwable error) {
        if (error == null) {
            return "Unknown error";
        }
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
