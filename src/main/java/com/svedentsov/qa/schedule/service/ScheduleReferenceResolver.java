package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.ScheduleReferenceResolution;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ScheduleReferenceResolver {

    private final TestCaseProjectRepository projectRepository;
    private final PipelineRegistryService pipelineRegistryService;

    public ScheduleReferenceResolver(TestCaseProjectRepository projectRepository,
                                     PipelineRegistryService pipelineRegistryService) {
        this.projectRepository = projectRepository;
        this.pipelineRegistryService = pipelineRegistryService;
    }

    public Mono<ScheduleReferenceResolution> resolve(CreateScheduledJobRequest request) {
        List<FieldValidationError> errors = new ArrayList<>();
        UUID projectId = parseProjectId(request.projectId(), errors);
        Mono<ProjectReference> projectReference = resolveProject(projectId, errors);

        PipelineReference pipelineReference = resolvePipeline(request.pipelineName(), errors);

        return projectReference.map(project -> new ScheduleReferenceResolution(
                new ScheduleBindingPreview(
                        project.projectId(),
                        project.projectName(),
                        pipelineReference.pipelineName(),
                        pipelineReference.pipelineDescription()
                ),
                List.copyOf(errors)
        ));
    }

    private UUID parseProjectId(String projectId, List<FieldValidationError> errors) {
        if (projectId == null || projectId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(projectId.trim());
        } catch (IllegalArgumentException e) {
            errors.add(new FieldValidationError("projectId", "invalid_uuid", "Project id must be a valid UUID"));
            return null;
        }
    }

    private Mono<ProjectReference> resolveProject(UUID projectId, List<FieldValidationError> errors) {
        if (projectId == null) {
            return Mono.just(new ProjectReference(null, null));
        }

        return projectRepository.findById(projectId)
                .map(project -> new ProjectReference(project.getId(), project.getName()))
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    errors.add(new FieldValidationError("projectId", "project_not_found", "Project was not found"));
                    return new ProjectReference(projectId, null);
                }));
    }

    private PipelineReference resolvePipeline(String pipelineName, List<FieldValidationError> errors) {
        if (pipelineName == null || pipelineName.isBlank()) {
            return new PipelineReference(null, null);
        }

        String normalized = pipelineName.trim();
        PipelineRegistryService.PipelineDefinition definition = pipelineRegistryService.getPipelineDefinitions().get(normalized);
        return definition == null
                ? pipelineNotFound(normalized, errors)
                : new PipelineReference(normalized, definition.description());
    }

    private PipelineReference pipelineNotFound(String pipelineName, List<FieldValidationError> errors) {
        errors.add(new FieldValidationError("pipelineName", "pipeline_not_found", "Pipeline was not found"));
        return new PipelineReference(pipelineName, null);
    }

    private record ProjectReference(UUID projectId, String projectName) {}

    private record PipelineReference(String pipelineName, String pipelineDescription) {}
}
