package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.ResultProducingJobHandler;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Адаптер между общим движком расписаний и агентской средой.
 *
 * <p>Обработчик валидирует профиль безопасности плановой задачи, удерживает блокировку повторного запуска,
 * запускает агентскую среду с параметрами расписания и сохраняет результат как трассу и траекторию без
 * участия чатового интерфейса.</p>
 */
@Component
public class ScheduledAgentRuntimeJobHandler implements ResultProducingJobHandler, JobHandlerMetadata {

    private final Supplier<AgentRuntimeService> runtimeService;
    private final AgentTurnContextBuilder contextBuilder;
    private final ObjectMapper objectMapper;
    private final ScheduledAgentRuntimeRequestFactory requestFactory;
    private final ScheduledAgentSafetyProfile safetyProfile;
    private final ScheduledAgentRuntimeLeaseRegistry leaseRegistry = new ScheduledAgentRuntimeLeaseRegistry();
    private final ScheduledAgentRuntimeTrajectoryRecorder trajectoryRecorder;
    private final ScheduledExecutionModeResolver executionModeResolver = new ScheduledExecutionModeResolver();
    private final ScheduledGateResultParser gateResultParser = new ScheduledGateResultParser();
    private final ScheduledDeterministicJobDispatcher deterministicDispatcher;
    private final ScheduledAgentRuntimeMetrics metrics;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;

    @Autowired
    public ScheduledAgentRuntimeJobHandler(
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            AgentTurnContextBuilder contextBuilder,
            ObjectMapper objectMapper,
            ScheduledAgentSafetyProfile safetyProfile,
            ObjectProvider<JobHandlerRegistry> jobHandlerRegistryProvider,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            @Nullable ScheduledAgentRuntimeMetrics metrics,
            BackgroundTaskSupervisor backgroundTaskSupervisor
    ) {
        this.runtimeService = runtimeServiceProvider::getObject;
        this.contextBuilder = contextBuilder;
        this.objectMapper = objectMapper;
        this.requestFactory = new ScheduledAgentRuntimeRequestFactory(objectMapper);
        this.safetyProfile = safetyProfile;
        this.deterministicDispatcher = new ScheduledDeterministicJobDispatcher(jobHandlerRegistryProvider::getObject, objectMapper);
        this.backgroundTaskSupervisor = backgroundTaskSupervisor;
        this.trajectoryRecorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService, leaseRegistry, backgroundTaskSupervisor);
        this.metrics = metrics == null ? ScheduledAgentRuntimeMetrics.noop() : metrics;
    }

    public ScheduledAgentRuntimeJobHandler(
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            ObjectMapper objectMapper,
            ScheduledAgentSafetyProfile safetyProfile,
            JobHandlerRegistry jobHandlerRegistry,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this.runtimeService = () -> runtimeService;
        this.contextBuilder = contextBuilder;
        this.objectMapper = objectMapper;
        this.requestFactory = new ScheduledAgentRuntimeRequestFactory(objectMapper);
        this.safetyProfile = safetyProfile;
        this.deterministicDispatcher = new ScheduledDeterministicJobDispatcher(jobHandlerRegistry, objectMapper);
        this.backgroundTaskSupervisor = new OrchestrationBackgroundProcessSupervisor();
        this.trajectoryRecorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService, leaseRegistry, backgroundTaskSupervisor);
        this.metrics = ScheduledAgentRuntimeMetrics.noop();
    }

    public ScheduledAgentRuntimeJobHandler(
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this(runtimeService, contextBuilder, objectMapper, new ScheduledAgentSafetyProfile(), new JobHandlerRegistry(List.of()), trajectoryService);
    }

    @Override
    public JobExecutionResult executeWithResult(ScheduledJob job) throws Exception {
        Instant startedAt = Instant.now();
        UUID runId = UUID.randomUUID();
        Long jobId = job == null ? null : job.getId();
        if (!leaseRegistry.claim(jobId, runId, startedAt, leaseRegistry.claimTtl(job))) {
            JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt,
                    "Плановая задача агентского режима уже выполняется.",
                    "DUPLICATE_RUN_LOCK"
            );
            return recordResult(job, null, executionResult);
        }
        ScheduledExecutionMode executionMode = null;
        try {
            Map<String, Object> parameters = requestFactory.parameters(job);
            executionMode = executionModeResolver.resolve(job, parameters);
            if (executionMode == ScheduledExecutionMode.NO_AGENT) {
                return recordResult(job, executionMode, executeNoAgent(startedAt, job, runId, parameters));
            }
            if (executionMode == ScheduledExecutionMode.GATED_AGENT) {
                return recordResult(job, executionMode, executeGatedAgent(startedAt, job, runId, parameters));
            }
            UniversalRequest request = requestFactory.request(job, parameters);
            ScheduledAgentSafetyProfile.SafetyDecision safetyDecision = safetyProfile.evaluate(job, parameters, request);
            if (!safetyDecision.allowed()) {
                JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.safetyBlocked(
                        startedAt,
                        job,
                        runId,
                        request,
                        safetyDecision,
                        leaseRegistry.reliabilityMetadata(job, runId)
                );
                AgentRuntimeResult syntheticResult = AgentRuntimeResult.incompleteAnswer(
                        executionResult.message(),
                        List.of(),
                        ScheduledAgentRuntimeTraceDataReader.traceFromData(executionResult.data())
                );
                trajectoryRecorder.record(job, request, runId, syntheticResult, executionResult);
                return recordResult(job, executionMode, executionResult);
            }
            AgentRuntimeResult result = backgroundTaskSupervisor.await(
                    "scheduled-agent-runtime:" + runId,
                    contextBuilder.build(request)
                    .map(context -> requestFactory.withScheduleMetadata(
                            context,
                            job,
                            runId,
                            parameters,
                            safetyProfile.runtimeMetadata(),
                            leaseRegistry.reliabilityMetadata(job, runId)
                    ))
                    .flatMap(context -> runtimeService.get().run(request, context, runId)),
                    leaseRegistry.timeout(job));
            JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                    startedAt,
                    job,
                    runId,
                    result,
                    leaseRegistry.reliabilityMetadata(job, runId)
            );
            trajectoryRecorder.record(job, request, runId, result, executionResult);
            return recordResult(job, executionMode, executionResult);
        } catch (JsonProcessingException ex) {
            JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt,
                    "Параметры планового запуска агента некорректны: JSON должен быть объектом с поддерживаемыми полями.",
                    ScheduledAgentRuntimeRequestValidationException.FAILURE_TYPE
            );
            return recordResult(job, executionMode, executionResult);
        } catch (ScheduledExecutionModeException ex) {
            return recordResult(job, executionMode, ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt, ex.safeMessage(), ex.failureType()));
        } catch (ScheduledAgentRuntimeRequestValidationException ex) {
            return recordResult(job, executionMode, ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt, ex.safeMessage(), ex.failureType()));
        } finally {
            leaseRegistry.release(jobId, runId);
        }
    }

    private JobExecutionResult recordResult(ScheduledJob job, ScheduledExecutionMode mode, JobExecutionResult result) {
        metrics.record(job, mode, result);
        return result;
    }

    private JobExecutionResult executeNoAgent(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            Map<String, Object> parameters
    ) {
        String handlerClass = firstNonBlank(
                stringValue(job == null ? null : job.getDeterministicHandlerClass()),
                stringValue(parameters.get("noAgentHandlerClass")),
                stringValue(parameters.get("deterministicHandlerClass"))
        );
        try {
            JobExecutionResult handlerResult = deterministicDispatcher.execute(
                    job,
                    handlerClass,
                    parameters,
                    ScheduledExecutionMode.NO_AGENT
            );
            return ScheduledAgentRuntimeExecutionResultRenderer.noAgentResult(
                    startedAt,
                    job,
                    runId,
                    handlerClass,
                    handlerResult,
                    executionMetadata(job, runId, ScheduledExecutionMode.NO_AGENT, Map.of("agentSkipped", true))
            );
        } catch (ScheduledExecutionModeException ex) {
            throw ex;
        } catch (Exception ex) {
            String safeFailure = ImprovementContractValues.safeErrorSummary(ex);
            JobExecutionResult handlerFailure = new JobExecutionResult(
                    false,
                    safeFailure,
                    Map.of("error", safeFailure),
                    0L,
                    1L,
                    false,
                    ScheduledAgentRuntimeFailureTypes.NO_AGENT_HANDLER_EXCEPTION
            );
            return ScheduledAgentRuntimeExecutionResultRenderer.noAgentResult(
                    startedAt,
                    job,
                    runId,
                    handlerClass,
                    handlerFailure,
                    executionMetadata(job, runId, ScheduledExecutionMode.NO_AGENT, Map.of("agentSkipped", true))
            );
        }
    }

    private JobExecutionResult executeGatedAgent(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            Map<String, Object> parameters
    ) throws Exception {
        String gateHandlerClass = firstNonBlank(
                stringValue(job == null ? null : job.getGateHandlerClass()),
                stringValue(parameters.get("gateHandlerClass"))
        );
        JobExecutionResult gateExecutionResult;
        try {
            gateExecutionResult = deterministicDispatcher.execute(
                    job,
                    gateHandlerClass,
                    parameters,
                    ScheduledExecutionMode.GATED_AGENT
            );
        } catch (ScheduledExecutionModeException ex) {
            throw ex;
        } catch (Exception ex) {
            return ScheduledAgentRuntimeExecutionResultRenderer.gatedFailure(
                    startedAt,
                    job,
                    runId,
                    gateHandlerClass,
                    ImprovementContractValues.safeErrorSummary(ex),
                    ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_EXCEPTION,
                    null,
                    executionMetadata(job, runId, ScheduledExecutionMode.GATED_AGENT, Map.of("agentSkipped", true))
            );
        }
        if (!gateExecutionResult.success()) {
            return ScheduledAgentRuntimeExecutionResultRenderer.gatedFailure(
                    startedAt,
                    job,
                    runId,
                    gateHandlerClass,
                    gateExecutionResult.message(),
                    firstNonBlank(gateExecutionResult.failureType(), ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED),
                    gateExecutionResult,
                    executionMetadata(job, runId, ScheduledExecutionMode.GATED_AGENT, Map.of("agentSkipped", true))
            );
        }
        ScheduledGateResult gateResult;
        try {
            gateResult = gateResultParser.parse(gateExecutionResult);
        } catch (ScheduledGateResultException ex) {
            return ScheduledAgentRuntimeExecutionResultRenderer.gatedFailure(
                    startedAt,
                    job,
                    runId,
                    gateHandlerClass,
                    ex.getMessage(),
                    ex.failureType(),
                    gateExecutionResult,
                    executionMetadata(job, runId, ScheduledExecutionMode.GATED_AGENT, Map.of("agentSkipped", true))
            );
        }
        if (!gateResult.wakeAgent()) {
            return ScheduledAgentRuntimeExecutionResultRenderer.gatedSkip(
                    startedAt,
                    job,
                    runId,
                    gateHandlerClass,
                    gateResult,
                    gateExecutionResult,
                    executionMetadata(job, runId, ScheduledExecutionMode.GATED_AGENT, gateResult.metadata())
            );
        }
        return executeAgentAfterGate(
                startedAt,
                job,
                runId,
                withGateContext(parameters, gateResult),
                merge(Map.of(
                        "agentSkipped", false,
                        "wakeAgent", true,
                        "gateHandlerClass", gateHandlerClass
                ), gateResult.metadata())
        );
    }

    private JobExecutionResult executeAgentAfterGate(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            Map<String, Object> parameters,
            Map<String, Object> executionDetails
    ) {
        UniversalRequest request = requestFactory.request(job, parameters);
        Map<String, Object> metadata = executionMetadata(job, runId, ScheduledExecutionMode.GATED_AGENT, merge(
                Map.of("agentSkipped", false),
                executionDetails
        ));
        ScheduledAgentSafetyProfile.SafetyDecision safetyDecision = safetyProfile.evaluate(job, parameters, request);
        if (!safetyDecision.allowed()) {
            JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.safetyBlocked(
                    startedAt,
                    job,
                    runId,
                    request,
                    safetyDecision,
                    metadata
            );
            AgentRuntimeResult syntheticResult = AgentRuntimeResult.incompleteAnswer(
                    executionResult.message(),
                    List.of(),
                    ScheduledAgentRuntimeTraceDataReader.traceFromData(executionResult.data())
            );
            trajectoryRecorder.record(job, request, runId, syntheticResult, executionResult);
            return executionResult;
        }
        Map<String, Object> safetyMetadata = merge(safetyProfile.runtimeMetadata(), metadata);
        AgentRuntimeResult result = backgroundTaskSupervisor.await(
                "scheduled-gated-agent-runtime:" + runId,
                contextBuilder.build(request)
                .map(context -> requestFactory.withScheduleMetadata(
                        context,
                        job,
                        runId,
                        parameters,
                        safetyMetadata,
                        leaseRegistry.reliabilityMetadata(job, runId)
                ))
                .flatMap(context -> runtimeService.get().run(request, context, runId)),
                leaseRegistry.timeout(job));
        JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt,
                job,
                runId,
                result,
                metadata
        );
        trajectoryRecorder.record(job, request, runId, result, executionResult);
        return executionResult;
    }

    private Map<String, Object> executionMetadata(
            ScheduledJob job,
            UUID runId,
            ScheduledExecutionMode executionMode,
            Map<String, Object> details
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>(leaseRegistry.reliabilityMetadata(job, runId));
        metadata.put("executionMode", executionMode.name());
        metadata.put("agentSkipped", details.getOrDefault("agentSkipped", false));
        metadata.putAll(details);
        return Map.copyOf(metadata);
    }

    private Map<String, Object> withGateContext(Map<String, Object> parameters, ScheduledGateResult gateResult) {
        Map<String, Object> updated = new LinkedHashMap<>(parameters == null ? Map.of() : parameters);
        String existingContext = stringValue(updated.get("context"));
        String gateContext = gateRuntimeContext(gateResult);
        if (gateContext != null && !gateContext.isBlank()) {
            updated.put("context", firstNonBlank(existingContext, "") + "\n\nScheduled gate context:\n" + gateContext);
        }
        updated.put("scheduleGate", gateResult.metadata());
        return Map.copyOf(updated);
    }

    private String gateRuntimeContext(ScheduledGateResult gateResult) {
        if (gateResult == null) {
            return null;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        if (gateResult.reason() != null && !gateResult.reason().isBlank()) {
            payload.put("reason", gateResult.reason());
        }
        if (!gateResult.context().isEmpty()) {
            payload.put("context", gateResult.context());
        }
        if (payload.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            return payload.toString();
        }
    }

    private Map<String, Object> merge(Map<String, Object> first, Map<String, Object> second) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (first != null) {
            merged.putAll(first);
        }
        if (second != null) {
            merged.putAll(second);
        }
        return Map.copyOf(merged);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text.trim();
        }
        return null;
    }

    @Override
    public String displayName() {
        return "Плановая задача агентского режима";
    }

    @Override
    public String description() {
        return "Запускает изолированный ход агентского режима из параметров расписания.";
    }

    @Override
    public String category() {
        return "agent-runtime";
    }

    @Override
    public ScheduleMappingLevel level() {
        return ScheduleMappingLevel.INFO;
    }

    @Override
    public String owner() {
        return "platform";
    }

    @Override
    public String schemaId() {
        return "scheduled_agent_runtime_v1";
    }

    @Override
    public ScheduleTargetType targetType() {
        return ScheduleTargetType.AGENT;
    }

    @Override
    public List<ParameterSchemaField> parameterSchema() {
        return List.of(
                new ParameterSchemaField("executionMode", "string", false, "Scheduled execution path.", "AGENT", List.of("AGENT", "NO_AGENT", "GATED_AGENT", "agent", "no-agent", "gated-agent", "no_agent", "gated_agent"), null, null),
                new ParameterSchemaField("query", "string", false, "Задача среды выполнения или пользовательский запрос.", null, List.of(), 1L, 4096L),
                new ParameterSchemaField("modelName", "string", false, "Необязательное переопределение модели.", null, List.of(), null, 128L),
                new ParameterSchemaField("sessionId", "string", false, "Необязательный выделенный id сессии среды выполнения.", null, List.of(), null, 36L),
                new ParameterSchemaField("agentMentions", "array", false, "Необязательные явные упоминания пользовательских/системных агентов.", null, List.of(), null, 5L),
                new ParameterSchemaField("deterministicHandlerClass", "string", false, "Registered ResultProducingJobHandler for NO_AGENT.", null, List.of(), null, 256L),
                new ParameterSchemaField("noAgentHandlerClass", "string", false, "Alias for deterministicHandlerClass.", null, List.of(), null, 256L),
                new ParameterSchemaField("gateHandlerClass", "string", false, "Registered ResultProducingJobHandler that returns wakeAgent for GATED_AGENT.", null, List.of(), null, 256L),
                new ParameterSchemaField("noAgentParameters", "object", false, "Parameters passed to the NO_AGENT handler.", null, List.of(), null, null),
                new ParameterSchemaField("gateParameters", "object", false, "Parameters passed to the GATED_AGENT gate handler.", null, List.of(), null, null)
        );
    }

    @Override
    public String samplePayload() {
        return "{\"query\":\"Проанализируй ночные падения регрессионных тестов\",\"modelName\":\"qwen2.5:14b\"}";
    }

}
