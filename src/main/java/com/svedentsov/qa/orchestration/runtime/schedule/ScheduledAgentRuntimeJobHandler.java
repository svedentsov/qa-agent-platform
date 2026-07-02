package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import com.svedentsov.qa.schedule.model.ResultProducingJobHandler;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Адаптер между общим движком расписаний и агентской средой.
 *
 * <p>Обработчик валидирует профиль безопасности плановой задачи, удерживает блокировку повторного запуска,
 * запускает агентскую среду с параметрами расписания и сохраняет результат как трассу и траекторию без
 * участия чатового интерфейса.</p>
 */
@Component
public class ScheduledAgentRuntimeJobHandler implements ResultProducingJobHandler, JobHandlerMetadata {

    private final AgentRuntimeService runtimeService;
    private final AgentTurnContextBuilder contextBuilder;
    private final ScheduledAgentRuntimeRequestFactory requestFactory;
    private final ScheduledAgentSafetyProfile safetyProfile;
    private final ScheduledAgentRuntimeLeaseRegistry leaseRegistry = new ScheduledAgentRuntimeLeaseRegistry();
    private final ScheduledAgentRuntimeTrajectoryRecorder trajectoryRecorder;

    @Autowired
    public ScheduledAgentRuntimeJobHandler(
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            ObjectMapper objectMapper,
            ScheduledAgentSafetyProfile safetyProfile,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this.runtimeService = runtimeService;
        this.contextBuilder = contextBuilder;
        this.requestFactory = new ScheduledAgentRuntimeRequestFactory(objectMapper);
        this.safetyProfile = safetyProfile;
        this.trajectoryRecorder = new ScheduledAgentRuntimeTrajectoryRecorder(trajectoryService, leaseRegistry);
    }

    public ScheduledAgentRuntimeJobHandler(
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this(runtimeService, contextBuilder, objectMapper, new ScheduledAgentSafetyProfile(), trajectoryService);
    }

    @Override
    public JobExecutionResult executeWithResult(ScheduledJob job) throws Exception {
        Instant startedAt = Instant.now();
        UUID runId = UUID.randomUUID();
        Long jobId = job == null ? null : job.getId();
        if (!leaseRegistry.claim(jobId, runId, startedAt, leaseRegistry.claimTtl(job))) {
            return ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt,
                    "Плановая задача агентского режима уже выполняется.",
                    "DUPLICATE_RUN_LOCK"
            );
        }
        try {
            Map<String, Object> parameters = requestFactory.parameters(job);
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
                AgentRuntimeResult syntheticResult = new AgentRuntimeResult(
                        executionResult.message(),
                        true,
                        List.of(),
                        ScheduledAgentRuntimeTraceDataReader.traceFromData(executionResult.data())
                );
                trajectoryRecorder.record(job, request, runId, syntheticResult, executionResult);
                return executionResult;
            }
            AgentRuntimeResult result = contextBuilder.build(request)
                    .map(context -> requestFactory.withScheduleMetadata(
                            context,
                            job,
                            runId,
                            parameters,
                            safetyProfile.runtimeMetadata(),
                            leaseRegistry.reliabilityMetadata(job, runId)
                    ))
                    .flatMap(context -> runtimeService.run(request, context, runId))
                    .block(leaseRegistry.timeout(job));
            JobExecutionResult executionResult = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                    startedAt,
                    job,
                    runId,
                    result,
                    leaseRegistry.reliabilityMetadata(job, runId)
            );
            trajectoryRecorder.record(job, request, runId, result, executionResult);
            return executionResult;
        } catch (JsonProcessingException ex) {
            return ScheduledAgentRuntimeExecutionResultRenderer.failure(
                    startedAt,
                    "Параметры планового запуска агента некорректны: JSON должен быть объектом с поддерживаемыми полями.",
                    ScheduledAgentRuntimeRequestValidationException.FAILURE_TYPE
            );
        } catch (ScheduledAgentRuntimeRequestValidationException ex) {
            return ScheduledAgentRuntimeExecutionResultRenderer.failure(startedAt, ex.getMessage(), ex.failureType());
        } finally {
            leaseRegistry.release(jobId, runId);
        }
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
                new ParameterSchemaField("query", "string", true, "Задача среды выполнения или пользовательский запрос.", null, List.of(), 1L, 4096L),
                new ParameterSchemaField("modelName", "string", false, "Необязательное переопределение модели.", null, List.of(), null, 128L),
                new ParameterSchemaField("sessionId", "string", false, "Необязательный выделенный id сессии среды выполнения.", null, List.of(), null, 36L),
                new ParameterSchemaField("agentMentions", "array", false, "Необязательные явные упоминания пользовательских/системных агентов.", null, List.of(), null, 5L)
        );
    }

    @Override
    public String samplePayload() {
        return "{\"query\":\"Проанализируй ночные падения регрессионных тестов\",\"modelName\":\"qwen2.5:14b\"}";
    }

}
