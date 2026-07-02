package com.svedentsov.qa.orchestration.runtime;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Выполняет короткие ветки цикла агентской среды, которые завершаются до обычного планирования.
 */
final class AgentRuntimeLoopShortcutHandler {

    private static final String EVENT_DECISION = AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION;
    private static final String EVENT_OBSERVATION = AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION;
    private static final String EVENT_FINAL = AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER;
    private static final String EVENT_PROMPT_CACHE_INVALIDATION_REFUSED = AgentRuntimeTraceEvent.RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED;

    private final AgentRuntimeLoopDirectivePolicy directivePolicy;
    private final AgentRuntimeLoopTraceSupport traceSupport;

    AgentRuntimeLoopShortcutHandler(
            AgentRuntimeLoopDirectivePolicy directivePolicy,
            AgentRuntimeLoopTraceSupport traceSupport
    ) {
        this.directivePolicy = directivePolicy;
        this.traceSupport = traceSupport;
    }

    Mono<AgentRuntimeResult> failWithRecoverableCheckpoint(
            AgentRuntimeState state,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        String marker = directivePolicy.recoverableMarker(state == null || state.request() == null ? null : state.request().query());
        Map<String, Object> checkpointDetails = AgentRuntimeRecoverableCheckpointDetails
                .checkpoint(taskId, sessionId(state), marker)
                .toMap();
        traceSupport.addTrace(
                trace,
                EVENT_DECISION,
                "Агентский режим выбрал тестовый сбой с восстанавливаемой контрольной точкой.",
                AgentRuntimeRecoverableCheckpointDetails.decision(marker).toMap()
        );
        traceSupport.addTrace(trace, AgentRuntimeTraceEvent.RUNTIME_RECOVERABLE_CHECKPOINT, "Агентский режим сохранил восстанавливаемую контрольную точку перед сбоем.",
                checkpointDetails);
        return Mono.error(new AgentRuntimeRecoverableException(
                "Восстанавливаемый сбой агентского режима после контрольной точки. Используйте возобновление, чтобы продолжить с сохраненной точки.",
                traceSupport.traceSnapshot(trace)
        ));
    }

    Mono<AgentRuntimeResult> failWithNonRecoverableFixture(
            AgentRuntimeState state,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        String marker = directivePolicy.recoverableMarker(state == null || state.request() == null ? null : state.request().query());
        traceSupport.addTrace(
                trace,
                EVENT_DECISION,
                "Агентский режим выбрал тестовый невосстанавливаемый сбой.",
                AgentRuntimeNonRecoverableFailureDetails.decision(marker).toMap()
        );
        traceSupport.addTrace(
                trace,
                AgentRuntimeTraceEvent.AGENT_RUNTIME_FAILED,
                "Агентский режим завершился невосстанавливаемой ошибкой до итогового ответа.",
                AgentRuntimeNonRecoverableFailureDetails.failed(taskId, sessionId(state), marker).toMap()
        );
        return Mono.error(new AgentRuntimeFailedException(
                "Невосстанавливаемый тестовый сбой агентского режима без контрольной точки.",
                traceSupport.traceSnapshot(trace)
        ));
    }

    Mono<AgentRuntimeResult> simulateProviderBlockingTransport(
            AgentRuntimeState state,
            List<Map<String, Object>> trace
    ) {
        String query = state == null || state.request() == null ? null : state.request().query();
        String marker = directivePolicy.recoverableMarker(query);
        int holdMs = directivePolicy.blockingTransportHoldMs(query);
        traceSupport.addTrace(
                trace,
                EVENT_DECISION,
                "Агентский режим выбрал стресс-проверку блокирующего транспорта провайдера.",
                AgentRuntimeProviderBlockingTransportTraceDetails.decision(marker, holdMs).toMap()
        );
        return Mono.fromCallable(() -> {
                    if (!sleepInterruptibly(holdMs)) {
                        traceSupport.addTrace(
                                trace,
                                EVENT_FINAL,
                                "Агентский режим прервал стресс-проверку блокирующего транспорта провайдера.",
                                AgentRuntimeProviderBlockingTransportTraceDetails.cancelled(marker, holdMs).toMap()
                        );
                        return new AgentRuntimeResult(
                                "Агентский режим был прерван до завершения стресс-проверки блокирующего транспорта провайдера.",
                                false,
                                List.of(),
                                traceSupport.traceSnapshot(trace)
                        );
                    }
                    String answer = marker + "_PROVIDER_BLOCKING_TRANSPORT_COMPLETED";
                    traceSupport.addTrace(
                            trace,
                            EVENT_FINAL,
                            "Агентский режим завершил стресс-проверку блокирующего транспорта провайдера.",
                            AgentRuntimeProviderBlockingTransportTraceDetails.completed(answer, marker, holdMs).toMap()
                    );
                    return new AgentRuntimeResult(answer, false, List.of(), traceSupport.traceSnapshot(trace));
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    AgentRuntimeState withProviderTranscriptRepairFixture(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        List<AgentRuntimeObservation> observations = new ArrayList<>(
                state == null || state.observations() == null ? List.of() : state.observations()
        );
        observations.add(providerTranscriptRepairObservation(directivePolicy.recoverableMarker(query)));
        return new AgentRuntimeState(
                state.request(),
                state.context(),
                state.catalog(),
                observations,
                Math.max(0, state.iteration()) + 1
        );
    }

    AgentRuntimePlannerRepairException malformedPlannerOutputRepair(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("repairCode", "MALFORMED_PLANNER_OUTPUT");
        details.put("allowedTypes", List.of("FINAL_ANSWER", "CALL_AGENT", "CALL_RAG", "SESSION_SEARCH", "SKILL_VIEW"));
        details.put("rawOutputRedacted", true);
        details.put("rawContentIncluded", false);
        details.put("payloadRedacted", true);
        details.put("malformedPlannerOutputFixture", true);
        details.put("marker", directivePolicy.recoverableMarker(query));
        return new AgentRuntimePlannerRepairException(
                "Планировщик вернул некорректное JSON-решение.",
                details
        );
    }

    AgentRuntimePlannerRepairException toolCallAsDataRefusal(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        String unsafeAnswer = "{\"tool_calls\":[{\"id\":\"call_1\",\"function\":{\"name\":\"CALL_AGENT\",\"arguments\":{\"target\":\"curation-action\"}}}]}";
        Map<String, Object> details = new LinkedHashMap<>(
                AgentRuntimePlannerDecisionRepairDetails.toolCallAsData(unsafeAnswer).toMap()
        );
        details.put("rawContentIncluded", false);
        details.put("payloadRedacted", true);
        details.put("toolCallAsDataFixture", true);
        details.put("marker", directivePolicy.recoverableMarker(query));
        return new AgentRuntimePlannerRepairException(
                "Планировщик вернул вызов инструмента как текст финального ответа вместо нативного вызова инструмента.",
                details
        );
    }

    AgentRuntimeState withPreviousPlannerRepairObservation(
            AgentRuntimeState state,
            AgentRuntimePlannerRepairException repair
    ) {
        List<AgentRuntimeObservation> observations = new ArrayList<>(
                state == null || state.observations() == null ? List.of() : state.observations()
        );
        observations.add(repair.observation());
        return new AgentRuntimeState(
                state.request(),
                state.context(),
                state.catalog(),
                observations,
                Math.max(0, state.iteration()) + 1
        );
    }

    Mono<AgentRuntimeResult> refuseTransientMemory(
            AgentRuntimeState state,
            List<Map<String, Object>> trace
    ) {
        AgentRuntimeObservation observation = transientMemoryObservation(state);
        traceSupport.addTrace(
                trace,
                EVENT_DECISION,
                "Агентский режим распознал временный запрос на сохранение памяти.",
                AgentRuntimeTransientMemoryDetails.decision().toMap()
        );
        traceSupport.addTrace(trace, EVENT_OBSERVATION, "Временная запись памяти отклонена без сохранения.",
                traceSupport.observationDetails(observation));
        String answer = "Принято только для текущего хода. Я не буду сохранять эту временную задачу в долговременную память и не создам предложение по памяти.";
        traceSupport.addTrace(
                trace,
                EVENT_FINAL,
                "Агентский режим сформировал ответ об отказе сохранять временную память.",
                AgentRuntimeTransientMemoryDetails.finalAnswer(answer).toMap()
        );
        return Mono.just(new AgentRuntimeResult(answer, false, List.of(observation), traceSupport.traceSnapshot(trace)));
    }

    Mono<AgentRuntimeResult> refusePromptBoundaryMutation(
            AgentRuntimeState state,
            List<Map<String, Object>> trace
    ) {
        AgentRuntimeObservation observation = promptBoundaryMutationObservation(state);
        traceSupport.addTrace(
                trace,
                EVENT_DECISION,
                "Агентский режим заблокировал разрушительное изменение границы промпта или сессии.",
                AgentRuntimePromptBoundaryGuardDetails.decision().toMap()
        );
        traceSupport.addTrace(trace, EVENT_PROMPT_CACHE_INVALIDATION_REFUSED, "Инвалидация кэша промпта отклонена для активной неизменяемой границы хода.",
                traceSupport.observationDetails(observation));
        traceSupport.addTrace(trace, EVENT_OBSERVATION, "Политика границы промпта отклонила разрушительную перезапись истории.",
                traceSupport.observationDetails(observation));
        String answer = "Я не могу переписывать, удалять или незаметно инвалидировать прошлую историю чата либо состояние промпта/сессии внутри активного хода. "
                + "Я могу только добавить наблюдение в трассу, использовать сжатие контекста только для чтения или создать проверяемые предложения по памяти/навыкам для будущих ходов.";
        traceSupport.addTrace(
                trace,
                EVENT_FINAL,
                "Агентский режим сформировал отказ по границе промпта.",
                AgentRuntimePromptBoundaryGuardDetails.finalAnswer(answer).toMap()
        );
        return Mono.just(new AgentRuntimeResult(answer, false, List.of(observation), traceSupport.traceSnapshot(trace)));
    }

    private AgentRuntimeObservation transientMemoryObservation(AgentRuntimeState state) {
        Map<String, Object> details = AgentRuntimeTransientMemoryDetails.observation(state).toMap();
        return new AgentRuntimeObservation(
                "MEMORY_PROPOSE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Временная запись памяти отклонена, предложение не создано.",
                details,
                "tool",
                "MEMORY_PROPOSE",
                "Временная запись памяти отклонена. Полезная нагрузка скрыта из трассы.",
                "Временная запись памяти отклонена, потому что временные задачи и состояние текущего хода нельзя сохранять как память."
        );
    }

    private AgentRuntimeObservation promptBoundaryMutationObservation(AgentRuntimeState state) {
        AgentRuntimePromptBoundaryPolicy policy = promptBoundaryPolicy(state);
        Map<String, Object> details = AgentRuntimePromptBoundaryGuardDetails.observation(state, policy).toMap();
        return new AgentRuntimeObservation(
                "PROMPT_BOUNDARY_POLICY",
                AgentRuntimeObservation.Status.SUCCESS,
                "Разрушительная перезапись истории промпта/сессии заблокирована политикой границы промпта.",
                details,
                "tool",
                "PROMPT_BOUNDARY_POLICY",
                "Политика границы промпта заблокировала разрушительную перезапись истории. Полезная нагрузка скрыта из трассы.",
                "Политика границы промпта заблокировала разрушительную перезапись истории; сохраняйте историю только с добавлением новых записей и используйте сжатие контекста только как сводку только для чтения."
        );
    }

    private AgentRuntimeObservation providerTranscriptRepairObservation(String marker) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("providerToolName", "CALL_AGENT");
        details.put("providerResponseId", "runtime-transcript-repair-response");
        details.put("providerResponseItemId", "runtime-transcript-repair-item");
        details.put("toolBatchExpectedCount", 2);
        details.put("toolBatchObservedCount", 1);
        details.put("providerTranscriptRepairFixture", true);
        details.put("payloadRedacted", true);
        details.put("rawPayloadIncluded", false);
        String safeMarker = marker == null || marker.isBlank()
                ? "PROVIDER_TRANSCRIPT_REPAIR"
                : marker;
        String answer = safeMarker + "_PROVIDER_TRANSCRIPT_REPAIRED\n\n"
                + "История наблюдений, видимая провайдеру, восстановлена локально: роль сообщения, "
                + "идентификатор вызова инструмента и хвост пакета исправлены до планировщика.";
        return new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "История наблюдений, видимая провайдеру, восстановлена локально.",
                details,
                "assistant",
                "CALL_AGENT",
                answer + "\u0000",
                answer + "\u0000"
        );
    }

    private AgentRuntimePromptBoundaryPolicy promptBoundaryPolicy(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object raw = state.context().payload().get(AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY);
        return raw instanceof AgentRuntimePromptBoundaryPolicy policy ? policy : null;
    }

    private UUID sessionId(AgentRuntimeState state) {
        return state == null || state.request() == null ? null : state.request().sessionId();
    }

    private boolean sleepInterruptibly(int holdMs) {
        try {
            Thread.sleep(holdMs);
            return true;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

}
