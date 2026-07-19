package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Планировщик агентской среды, который выбирает действия на стороне модели.
 *
 * <p>Планировщик выбирает следующий {@link AgentRuntimeDecision} на основе
 * текущего запроса, каталога возможностей и предыдущих наблюдений. Локальный
 * controlled stop не выбирает конкретную capability: он только завершает попытку
 * контролируемым runtime-ответом.</p>
 */
@Slf4j
@Primary
@Service
public class ModelNativeAgentRuntimePlanner implements AgentRuntimePlanner {

    private static final String PROVIDER_ERROR_PUBLIC_ANSWER =
            "Не удалось получить ответ от модели. Повторите попытку позже.";

    private static final int MAX_REPAIR_OBSERVATIONS = 3;
    private static final int MAX_EMPTY_RESPONSE_REPAIR_OBSERVATIONS = 2;

    private final AgentRuntimePlannerModelPort modelPort;
    private final AgentRuntimeProviderDecisionAdapter providerDecisionAdapter;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeModeMetrics runtimeModeMetrics;
    private final OrchestrationTelemetry telemetry;
    private final AgentRuntimePlannerCapabilityLookup capabilityLookup = new AgentRuntimePlannerCapabilityLookup();
    private final AgentRuntimePlannerDecisionMapper decisionMapper = new AgentRuntimePlannerDecisionMapper(capabilityLookup);

    @Autowired
    public ModelNativeAgentRuntimePlanner(
            AgentRuntimePlannerModelPort modelPort,
            AgentRuntimeProviderDecisionAdapter providerDecisionAdapter,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            DefaultAgentRuntimePlanner fallbackPlanner,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeModeMetrics runtimeModeMetrics,
            OrchestrationTelemetry telemetry
    ) {
        this.modelPort = java.util.Objects.requireNonNull(modelPort, "modelPort");
        this.providerDecisionAdapter = java.util.Objects.requireNonNull(
                providerDecisionAdapter, "providerDecisionAdapter");
        this.objectMapper = java.util.Objects.requireNonNull(objectMapper, "objectMapper");
        this.jsonExtractorUtil = java.util.Objects.requireNonNull(jsonExtractorUtil, "jsonExtractorUtil");
        this.workflowProperties = java.util.Objects.requireNonNull(workflowProperties, "workflowProperties");
        this.runtimeModeMetrics = java.util.Objects.requireNonNull(runtimeModeMetrics, "runtimeModeMetrics");
        this.telemetry = java.util.Objects.requireNonNull(telemetry, "telemetry");
    }

    /**
     * Возвращает следующее действие цикла агентской среды.
     *
     * <p>Метод обращается к планировщику на стороне модели. Любая ошибка
     * формата решения должна превращаться в наблюдаемое восстановление или
     * controlled stop, а не в немой сбой чата.</p>
     */
    @Override
    public Mono<AgentRuntimeDecision> decide(AgentRuntimeState state) {
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.PLANNER_CALL,
                correlation(state),
                decideInternal(state)
        );
    }

    private Mono<AgentRuntimeDecision> decideInternal(AgentRuntimeState state) {
        if (!workflowProperties.isRuntimeModelPlannerEnabled()) {
            return Mono.just(controlledStopDecision("Модельный планировщик агентского режима отключен конфигурацией."));
        }
        if (repairObservationCount(state) >= MAX_REPAIR_OBSERVATIONS) {
            return Mono.just(controlledStopDecision(
                    "Планировщик исчерпал лимит исправлений решения; действие не выполнялось."));
        }
        if (emptyResponseRepairObservationCount(state) >= MAX_EMPTY_RESPONSE_REPAIR_OBSERVATIONS) {
            return Mono.just(providerErrorDecision());
        }
        return Mono.defer(() -> enforcePlannerDeadline(
                                () -> callPlannerWithUsage(
                                        prompt(state),
                                        workflowProperties.getRuntimePlannerCapability(),
                                        state
                                ),
                                state
                        )
                        .map(response -> decisionRepairService().parseDecision(response.text(), state)
                                .withProviderUsage(new AgentRuntimeProviderUsage(
                                        response.promptTokens(),
                                        response.completionTokens(),
                                        "runtime-planner"
                                ))))
                .onErrorResume(error -> {
                    if (error instanceof AgentRuntimeDeadlineExceededException) {
                        return Mono.error(error);
                    }
                    if (error instanceof AgentRuntimePlannerRepairException) {
                        return Mono.error(error);
                    }
                    log.warn(
                            "Планировщик модели агентского режима завершился ошибкой; используется controlled stop: errorType={}",
                            providerErrorType(error)
                    );
                    return Mono.just(providerErrorDecision());
                });
    }

    private String correlation(AgentRuntimeState state) {
        if (state == null || state.context() == null) return null;
        if (state.context().traceId() != null && !state.context().traceId().isBlank()) {
            return state.context().traceId();
        }
        return state.context().sessionId() == null ? null : state.context().sessionId().toString();
    }

    private AgentRuntimeDecision controlledStopDecision(String reason) {
        String safeReason = reason == null || reason.isBlank()
                ? "Планировщик модели не смог выбрать безопасное действие."
                : reason;
        return AgentRuntimeDecision.controlledStop(safeReason);
    }

    private AgentRuntimeDecision providerErrorDecision() {
        return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                null,
                Map.of(
                        "runtimeStatus", AgentRuntimeStatus.PROVIDER_ERROR.name(),
                        "answer", PROVIDER_ERROR_PUBLIC_ANSWER
                ),
                "Провайдер планировщика модели завершился ошибкой; действие не выполнялось."
        );
    }

    private String providerErrorType(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current == null ? "UnknownProviderError" : current.getClass().getSimpleName();
    }

    private Mono<AgentRuntimePlannerModelResponse> callPlannerWithUsage(
            String prompt,
            ModelCapability capability,
            AgentRuntimeState state
    ) {
        return modelPort.plan(prompt, capability, state);
    }

    private String prompt(AgentRuntimeState state) {
        AgentRuntimePlannerPromptFactory promptFactory = new AgentRuntimePlannerPromptFactory(objectMapper);
        if (shouldUseFinalAnswerRepairPrompt(state)) {
            return promptFactory.finalAnswerRepairPrompt(state);
        }
        return promptFactory.prompt(state);
    }

    private boolean shouldUseFinalAnswerRepairPrompt(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        AgentRuntimeObservation latestObservation = state.observations().get(state.observations().size() - 1);
        return state.observations().stream().allMatch(this::isPlannerRepairObservation)
                && isFinalAnswerMissingRepair(latestObservation);
    }

    private boolean isPlannerRepairObservation(AgentRuntimeObservation observation) {
        return observation != null && "RUNTIME_PLANNER_REPAIR".equals(observation.capabilityName());
    }

    private boolean isFinalAnswerMissingRepair(AgentRuntimeObservation observation) {
        if (!isPlannerRepairObservation(observation) || observation.details() == null) {
            return false;
        }
        Object decisionType = observation.details().get("decisionType");
        Object repairCode = observation.details().get("repairCode");
        return decisionType != null
                && "FINAL_ANSWER".equalsIgnoreCase(decisionType.toString())
                && repairCode == null;
    }

    private AgentRuntimeDecisionRepairService decisionRepairService() {
        return new AgentRuntimeDecisionRepairService(
                objectMapper, jsonExtractorUtil, decisionMapper, providerDecisionAdapter);
    }

    private long repairObservationCount(AgentRuntimeState state) {
        return state == null || state.observations() == null ? 0 : state.observations().stream()
                .filter(this::isPlannerRepairObservation)
                .count();
    }

    private long emptyResponseRepairObservationCount(AgentRuntimeState state) {
        return state == null || state.observations() == null ? 0 : state.observations().stream()
                .filter(this::isEmptyResponseRepairObservation)
                .count();
    }

    private boolean isEmptyResponseRepairObservation(AgentRuntimeObservation observation) {
        if (!isPlannerRepairObservation(observation) || observation.details() == null) {
            return false;
        }
        Map<String, Object> details = observation.details();
        Object rawResponsePreview = details.get("rawResponsePreview");
        boolean hasResponsePreview = rawResponsePreview != null
                && !rawResponsePreview.toString().isBlank();
        return !hasResponsePreview
                && details.containsKey("error")
                && !details.containsKey("repairCode")
                && !details.containsKey("decisionType");
    }

    private Duration plannerTimeout() {
        int callSeconds = Math.max(1, workflowProperties.getRuntimePlannerCallTimeoutSeconds());
        int runtimeSeconds = Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds());
        return Duration.ofSeconds(Math.min(callSeconds, runtimeSeconds));
    }

    private <T> Mono<T> enforcePlannerDeadline(Supplier<Mono<T>> source, AgentRuntimeState state) {
        Mono<T> boundedCall = Mono.defer(source).timeout(plannerTimeout());
        return AgentRuntimeDeadline.from(state)
                .map(deadline -> deadline.enforce(boundedCall, "planner-model"))
                .orElse(boundedCall);
    }
}

