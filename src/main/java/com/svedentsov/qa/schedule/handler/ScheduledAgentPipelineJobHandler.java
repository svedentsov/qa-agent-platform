package com.svedentsov.qa.schedule.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import com.svedentsov.qa.schedule.model.ResultProducingJobHandler;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ScheduledAgentPipelineJobHandler implements ResultProducingJobHandler, JobHandlerMetadata {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AgentPipelineExecutionService orchestratorService;
    private final ObjectMapper objectMapper;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;

    public ScheduledAgentPipelineJobHandler(
            AgentPipelineExecutionService orchestratorService,
            ObjectMapper objectMapper,
            BackgroundTaskSupervisor backgroundTaskSupervisor
    ) {
        this.orchestratorService = orchestratorService;
        this.objectMapper = objectMapper;
        this.backgroundTaskSupervisor = backgroundTaskSupervisor;
    }

    @Override
    public JobExecutionResult executeWithResult(ScheduledJob job) throws Exception {
        Instant startedAt = Instant.now();
        ScheduleTargetType targetType = effectiveTargetType(job);
        String targetName = effectiveTargetName(job);
        if (targetType == null || targetName == null || targetName.isBlank()) {
            return failure(startedAt, "Цель сопоставления расписания не настроена", "TARGET_NOT_CONFIGURED");
        }

        AgentContext context = new AgentContext(payload(job));
        if (targetType == ScheduleTargetType.AGENT) {
            AgentResult result = backgroundTaskSupervisor.await(
                    "scheduled-agent:" + targetName,
                    orchestratorService.runSingleAgent(targetName, context),
                    executionTimeout(job));
            return fromAgentResult(startedAt, result);
        }

        List<AgentResult> results = backgroundTaskSupervisor.await(
                "scheduled-pipeline:" + targetName,
                orchestratorService.runPipeline(targetName, context),
                executionTimeout(job));
        return fromPipelineResults(startedAt, targetName, results == null ? List.of() : results);
    }

    @Override
    public String displayName() {
        return "Обработчик агентов и пайплайнов по расписанию";
    }

    @Override
    public String description() {
        return "Запускает агента или пайплайн, настроенный в сопоставлении расписания.";
    }

    @Override
    public String category() {
        return "schedule-mapping";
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
        return "scheduled_agent_pipeline_v1";
    }

    @Override
    public String samplePayload() {
        return "{\"projectId\":\"00000000-0000-0000-0000-000000000000\",\"timeWindow\":{\"from\":\"2026-05-08T00:00:00Z\",\"to\":\"2026-05-08T01:00:00Z\"}}";
    }

    private JobExecutionResult fromAgentResult(Instant startedAt, AgentResult result) {
        if (result == null) {
            return failure(startedAt, "Агент не вернул результат", "EMPTY_AGENT_RESULT");
        }
        boolean success = result.status() != AgentResult.Status.FAILURE;
        return new JobExecutionResult(
                success,
                result.summary(),
                result.details(),
                durationMs(startedAt),
                1L,
                false,
                success ? null : "AGENT_FAILURE",
                result.status() == AgentResult.Status.PENDING ? List.of("Агент вернул статус ожидания") : List.of()
        );
    }

    private JobExecutionResult fromPipelineResults(Instant startedAt, String pipelineName, List<AgentResult> results) {
        if (results.isEmpty()) {
            return failure(startedAt, "Пайплайн не вернул результатов: " + pipelineName, "EMPTY_PIPELINE_RESULT");
        }
        AgentResult failed = results.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .findFirst()
                .orElse(null);
        boolean success = failed == null;
        return new JobExecutionResult(
                success,
                success ? "Пайплайн завершён: " + pipelineName : failed.summary(),
                Map.of("pipelineName", pipelineName, "results", results),
                durationMs(startedAt),
                1L,
                false,
                success ? null : "PIPELINE_FAILURE",
                results.stream().anyMatch(result -> result.status() == AgentResult.Status.PENDING)
                        ? List.of("Пайплайн содержит ожидающий результат агента")
                        : List.of()
        );
    }

    private JobExecutionResult failure(Instant startedAt, String message, String failureType) {
        return new JobExecutionResult(false, message, Map.of("error", message), durationMs(startedAt), 1L, false, failureType);
    }

    private Map<String, Object> payload(ScheduledJob job) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (job.getParameters() != null && !job.getParameters().isBlank()) {
            payload.putAll(objectMapper.readValue(job.getParameters(), MAP_TYPE));
        }
        payload.put("scheduledJobId", job.getId());
        payload.put("scheduleName", job.getName());
        payload.put("handlerClass", job.getHandlerClass());
        if (job.getProjectId() != null) {
            payload.put("projectId", job.getProjectId().toString());
        }
        if (job.getTargetType() != null) {
            payload.put("targetType", job.getTargetType().name());
        }
        if (effectiveTargetName(job) != null) {
            payload.put("targetName", effectiveTargetName(job));
        }
        return payload;
    }

    private ScheduleTargetType effectiveTargetType(ScheduledJob job) {
        if (job.getTargetType() != null) {
            return job.getTargetType();
        }
        if (job.getPipelineName() != null && !job.getPipelineName().isBlank()) {
            return ScheduleTargetType.PIPELINE;
        }
        return null;
    }

    private String effectiveTargetName(ScheduledJob job) {
        if (job.getTargetName() != null && !job.getTargetName().isBlank()) {
            return job.getTargetName().trim();
        }
        if (job.getPipelineName() != null && !job.getPipelineName().isBlank()) {
            return job.getPipelineName().trim();
        }
        return null;
    }

    private long durationMs(Instant startedAt) {
        return Duration.between(startedAt, Instant.now()).toMillis();
    }

    private Duration executionTimeout(ScheduledJob job) {
        long timeoutMs = job != null && job.getTimeoutMs() != null
                ? job.getTimeoutMs()
                : ScheduleDefaults.DEFAULT_TIMEOUT_MS;
        return Duration.ofMillis(timeoutMs);
    }
}
