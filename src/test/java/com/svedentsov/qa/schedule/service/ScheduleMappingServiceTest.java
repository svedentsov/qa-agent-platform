package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.ScheduleMappingFilter;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobHandler;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleMappingServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private PipelineRegistryService pipelineRegistryService;

    @Mock
    private ScheduleService scheduleService;

    private ScheduleMappingService service;

    @BeforeEach
    void setUp() {
        JobHandlerRegistry handlerRegistry = new JobHandlerRegistry(List.of(new TestMappingHandler()));
        service = new ScheduleMappingService(
                scheduledJobRepository,
                jobExecutionRepository,
                handlerRegistry,
                agentRegistryService,
                pipelineRegistryService,
                scheduleService,
                new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-05-08T10:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void shouldListMappingRowsWithContractMetadata() {
        ScheduledJob job = job();
        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(job));
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agentDefinition()));

        StepVerifier.create(service.listMappings(new ScheduleMappingFilter(null, null, null, null, null, null, null, 0, 50, "jobName,asc")))
                .assertNext(row -> {
                    org.junit.jupiter.api.Assertions.assertEquals(job.getId(), row.jobId());
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleTargetType.AGENT, row.targetType());
                    org.junit.jupiter.api.Assertions.assertEquals("Описание агента", row.targetDisplayName());
                    org.junit.jupiter.api.Assertions.assertEquals(2, row.requiredInputsCount());
                    org.junit.jupiter.api.Assertions.assertEquals("platform", row.owner());
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterMappingRows() {
        ScheduledJob metricsJob = job();
        ScheduledJob traceJob = job();
        traceJob.setId(11L);
        traceJob.setName("trace");
        traceJob.setDescription("Сбор трассировок");
        traceJob.setTargetName("trace-agent");
        traceJob.setStatus(JobStatus.FAILED);
        traceJob.setLastValidationStatus(ScheduleValidationStatus.ERROR);
        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(metricsJob, traceJob));
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agentDefinition()));

        StepVerifier.create(service.listMappings(new ScheduleMappingFilter(
                        "metrics",
                        ScheduleTargetType.AGENT,
                        ScheduleMappingLevel.INFO,
                        true,
                        JobStatus.PENDING,
                        null,
                        "platform",
                        0,
                        50,
                        "jobName,asc"
                )))
                .assertNext(row -> org.junit.jupiter.api.Assertions.assertEquals(metricsJob.getId(), row.jobId()))
                .verifyComplete();
    }

    @Test
    void shouldPersistSuccessfulValidation() {
        ScheduledJob job = job();
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(agentRegistryService.getAgent("test-agent")).thenReturn(Optional.of(mock(QaAgent.class)));

        StepVerifier.create(service.validateMapping(10L))
                .assertNext(response -> {
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleValidationStatus.SUCCESS, response.status());
                    org.junit.jupiter.api.Assertions.assertEquals(Instant.parse("2026-05-08T10:00:00Z"), response.validatedAt());
                    org.junit.jupiter.api.Assertions.assertTrue(response.missingInputs().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldReportMissingRequiredInputs() {
        ScheduledJob job = job();
        job.setParameters("{\"projectId\":\"prj\"}");
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(agentRegistryService.getAgent("test-agent")).thenReturn(Optional.of(mock(QaAgent.class)));

        StepVerifier.create(service.validateMapping(10L))
                .assertNext(response -> {
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleValidationStatus.ERROR, response.status());
                    org.junit.jupiter.api.Assertions.assertEquals(List.of("metricsSource"), response.missingInputs());
                })
                .verifyComplete();
    }

    @Test
    void shouldReportMissingHandler() {
        ScheduledJob job = job();
        job.setHandlerClass("example.MissingHandler");
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.validateMapping(10L))
                .assertNext(response -> {
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleValidationStatus.ERROR, response.status());
                    org.junit.jupiter.api.Assertions.assertTrue(response.message().contains("Обработчик не зарегистрирован"));
                })
                .verifyComplete();
    }

    @Test
    void shouldReportMissingTarget() {
        ScheduledJob job = job();
        job.setTargetName("missing-agent");
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(agentRegistryService.getAgent("missing-agent")).thenReturn(Optional.empty());

        StepVerifier.create(service.validateMapping(10L))
                .assertNext(response -> {
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleValidationStatus.ERROR, response.status());
                    org.junit.jupiter.api.Assertions.assertEquals("Агент не найден: missing-agent", response.message());
                })
                .verifyComplete();
    }

    @Test
    void shouldReportInvalidPayloadType() {
        ScheduledJob job = job();
        job.setParameters("{\"projectId\":42,\"metricsSource\":\"executor\"}");
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(agentRegistryService.getAgent("test-agent")).thenReturn(Optional.of(mock(QaAgent.class)));

        StepVerifier.create(service.validateMapping(10L))
                .assertNext(response -> {
                    org.junit.jupiter.api.Assertions.assertEquals(ScheduleValidationStatus.ERROR, response.status());
                    org.junit.jupiter.api.Assertions.assertEquals("Параметр projectId должен иметь тип строка", response.message());
                })
                .verifyComplete();
    }

    private ScheduledJob job() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("metrics");
        job.setDescription("Сбор метрик");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 0 * * * *");
        job.setHandlerClass(TestMappingHandler.class.getName());
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("test-agent");
        job.setMappingLevel(ScheduleMappingLevel.INFO);
        job.setParameters("{\"projectId\":\"prj\",\"metricsSource\":\"executor\"}");
        job.setEnabled(true);
        job.setStatus(JobStatus.PENDING);
        return job;
    }

    private AgentDefinition agentDefinition() {
        return new AgentDefinition(
                "test-agent",
                "Описание агента",
                "example.Agent",
                AgentLevel.L2,
                AgentCategory.TESTING,
                List.of(),
                null,
                null,
                null,
                null
        );
    }

    private static class TestMappingHandler implements JobHandler, JobHandlerMetadata {
        @Override
        public void execute(ScheduledJob job) {
        }

        @Override
        public String owner() {
            return "platform";
        }

        @Override
        public String schemaId() {
            return "metrics_v1";
        }

        @Override
        public List<ParameterSchemaField> parameterSchema() {
            return List.of(
                    new ParameterSchemaField("projectId", "string", true, "ID проекта", null, List.of(), null, null),
                    new ParameterSchemaField("metricsSource", "string", true, "Источник", null, List.of(), null, null)
            );
        }
    }
}
