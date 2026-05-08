package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleReferenceResolverTest {

    @Mock
    private TestCaseProjectRepository projectRepository;

    @Mock
    private PipelineRegistryService pipelineRegistryService;

    private ScheduleReferenceResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ScheduleReferenceResolver(projectRepository, pipelineRegistryService);
    }

    @Test
    void shouldResolveProjectAndPipeline() {
        UUID projectId = UUID.randomUUID();
        TestCaseProject project = new TestCaseProject();
        project.setId(projectId);
        project.setName("Проект по умолчанию");
        when(projectRepository.findById(projectId)).thenReturn(Mono.just(project));
        when(pipelineRegistryService.getPipelineDefinitions()).thenReturn(Map.of(
                "sync-pipeline",
                new PipelineRegistryService.PipelineDefinition("sync-pipeline", "Пайплайн синхронизации", List.of())
        ));

        StepVerifier.create(resolver.resolve(request(projectId.toString(), "sync-pipeline")))
                .assertNext(resolution -> {
                    assertTrue(resolution.errors().isEmpty());
                    assertEquals(projectId, resolution.binding().projectId());
                    assertEquals("Проект по умолчанию", resolution.binding().projectName());
                    assertEquals("sync-pipeline", resolution.binding().pipelineName());
                    assertEquals("Пайплайн синхронизации", resolution.binding().pipelineDescription());
                })
                .verifyComplete();
    }

    @Test
    void shouldReportMissingProject() {
        UUID projectId = UUID.randomUUID();
        when(projectRepository.findById(projectId)).thenReturn(Mono.empty());

        StepVerifier.create(resolver.resolve(request(projectId.toString(), null)))
                .assertNext(resolution -> {
                    assertEquals(projectId, resolution.binding().projectId());
                    assertTrue(resolution.errors().stream().anyMatch(error -> "project_not_found".equals(error.code())));
                })
                .verifyComplete();
    }

    @Test
    void shouldReportInvalidProjectIdAndMissingPipeline() {
        when(pipelineRegistryService.getPipelineDefinitions()).thenReturn(Map.of());

        StepVerifier.create(resolver.resolve(request("not-a-uuid", "missing-pipeline")))
                .assertNext(resolution -> {
                    assertTrue(resolution.errors().stream().anyMatch(error -> "invalid_uuid".equals(error.code())));
                    assertTrue(resolution.errors().stream().anyMatch(error -> "pipeline_not_found".equals(error.code())));
                })
                .verifyComplete();
    }

    private CreateScheduledJobRequest request(String projectId, String pipelineName) {
        return new CreateScheduledJobRequest(
                "Синхронизация",
                "Описание",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                ScheduleValidationServiceTest.TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true,
                projectId,
                pipelineName
        );
    }
}
