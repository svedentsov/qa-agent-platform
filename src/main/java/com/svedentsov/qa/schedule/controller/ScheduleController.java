package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.JobExecutionResponse;
import com.svedentsov.qa.schedule.dto.JobStatsResponse;
import com.svedentsov.qa.schedule.dto.RescheduleJobRequest;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import com.svedentsov.qa.schedule.dto.ScheduledJobResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobRunResponse;
import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.ScheduleValidationException;
import com.svedentsov.qa.schedule.service.ScheduleService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final JobExecutor jobExecutor;
    private final JobHandlerRegistry jobHandlerRegistry;

    public ScheduleController(ScheduleService scheduleService, JobExecutor jobExecutor, JobHandlerRegistry jobHandlerRegistry) {
        this.scheduleService = scheduleService;
        this.jobExecutor = jobExecutor;
        this.jobHandlerRegistry = jobHandlerRegistry;
    }

    @PostMapping
    public Mono<ScheduledJobResponse> createJob(@Valid @RequestBody CreateScheduledJobRequest request) {
        return scheduleService.createJob(request)
                .map(this::mapToResponse);
    }

    @PostMapping("/create-and-run")
    public Mono<ScheduledJobRunResponse> createAndRunJob(@Valid @RequestBody CreateScheduledJobRequest request) {
        return scheduleService.createAndRunJob(request)
                .map(result -> new ScheduledJobRunResponse(
                        mapToResponse(result.job()),
                        mapToExecutionResponse(result.execution())
                ));
    }

    @GetMapping("/handlers")
    public Flux<ScheduledJobHandlerDescriptor> getHandlers() {
        return Flux.fromIterable(jobHandlerRegistry.getHandlers());
    }

    @PostMapping("/validate")
    public Mono<SchedulePreviewResponse> validateJob(
            @Valid @RequestBody CreateScheduledJobRequest request,
            @RequestParam(defaultValue = "5") int previewCount) {
        return scheduleService.validateJob(request, previewCount);
    }

    @PostMapping("/preview")
    public Mono<SchedulePreviewResponse> previewJob(
            @Valid @RequestBody CreateScheduledJobRequest request,
            @RequestParam(defaultValue = "5") int previewCount) {
        return scheduleService.validateJob(request, previewCount);
    }

    @GetMapping
    public Flux<ScheduledJobResponse> getAllJobs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Pageable pageable = PageRequest.of(page, size);
        return scheduleService.findAllJobs(pageable)
                .map(this::mapToResponse);
    }

    @GetMapping("/{id}")
    public Mono<ScheduledJobResponse> getJobById(@PathVariable Long id) {
        return scheduleService.findJobById(id)
                .map(this::mapToResponse);
    }

    @PatchMapping("/{id}")
    public Mono<ScheduledJobResponse> updateJob(@PathVariable Long id,
                                                @Valid @RequestBody UpdateScheduledJobRequest request) {
        return scheduleService.updateJob(id, request)
                .map(this::mapToResponse);
    }

    @PatchMapping("/{id}/reschedule")
    public Mono<ScheduledJobResponse> rescheduleJob(@PathVariable Long id,
                                                    @Valid @RequestBody RescheduleJobRequest request) {
        return scheduleService.rescheduleJob(id, request)
                .map(this::mapToResponse);
    }

    @DeleteMapping("/{id}")
    public Mono<Void> deleteJob(@PathVariable Long id) {
        return scheduleService.deleteJob(id);
    }

    @PatchMapping("/{id}/enable")
    public Mono<ScheduledJobResponse> enableJob(@PathVariable Long id) {
        return scheduleService.enableJob(id)
                .map(this::mapToResponse);
    }

    @PatchMapping("/{id}/disable")
    public Mono<ScheduledJobResponse> disableJob(@PathVariable Long id) {
        return scheduleService.disableJob(id)
                .map(this::mapToResponse);
    }

    @PostMapping("/{id}/execute")
    public Mono<JobExecutionResponse> executeJob(@PathVariable Long id) {
        return scheduleService.triggerJob(id)
                .map(this::mapToExecutionResponse);
    }

    @PostMapping("/{id}/cancel")
    public Mono<Void> cancelJob(@PathVariable Long id) {
        return scheduleService.cancelRunningJob(id);
    }

    @GetMapping("/{id}/executions")
    public Flux<JobExecutionResponse> getJobExecutions(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size);
        return scheduleService.findJobExecutions(id, pageable)
                .map(this::mapToExecutionResponse);
    }

    @GetMapping("/stats")
    public Mono<JobStatsResponse> getStats() {
        return scheduleService.getStats();
    }

    private ScheduledJobResponse mapToResponse(ScheduledJob job) {
        return new ScheduledJobResponse(
                job.getId(),
                job.getName(),
                job.getDescription(),
                job.getTriggerType(),
                job.getCronExpression(),
                job.getIntervalMs(),
                job.getExecuteAt(),
                job.getTimeZone(),
                job.getNextExecutionAt(),
                job.getHandlerClass(),
                job.getParameters(),
                job.getExecutionMode(),
                job.getDeterministicHandlerClass(),
                job.getDeterministicParameters(),
                job.getGateHandlerClass(),
                job.getGateParameters(),
                job.getStatus(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getLastExecutionAt(),
                job.getRetryCount(),
                job.getMaxRetries(),
                job.getTimeoutMs(),
                job.isEnabled(),
                job.getProjectId(),
                job.getPipelineName(),
                job.getTargetType(),
                job.getTargetName(),
                job.getMappingLevel(),
                job.getOwner(),
                job.getParameterSchemaId(),
                job.getLastValidationAt(),
                job.getLastValidationStatus(),
                job.getLastValidationMessage(),
                job.getRetryStrategy(),
                job.getRetryInitialDelayMs(),
                job.getRetryMultiplier(),
                job.getRetryMaxDelayMs(),
                job.getRetryDelaySequence()
        );
    }

    private JobExecutionResponse mapToExecutionResponse(JobExecution execution) {
        return new JobExecutionResponse(
                execution.getId(),
                execution.getScheduledJobId(),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getErrorMessage(),
                execution.getResultData(),
                execution.getScheduledAt(),
                execution.getQueueDelayMs(),
                execution.getRetryAttempts(),
                execution.getTimedOut(),
                execution.getFailureType(),
                execution.getHandlerClass(),
                execution.getTriggerSource(),
                execution.getCost(),
                execution.getStackTrace(),
                execution.getFailureSignature(),
                execution.getFailureClusterId(),
                execution.getOwnerTeam(),
                execution.getExternalService(),
                execution.getExternalEndpoint(),
                execution.getNextRetryAt(),
                execution.getRetryState(),
                execution.getRetryExhaustedAt(),
                execution.getEnvironment(),
                execution.getCodeVersion(),
                execution.getGitSha()
        );
    }

    @ExceptionHandler(ScheduleValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public SchedulePreviewResponse handleScheduleValidationException(ScheduleValidationException exception) {
        return exception.getResponse();
    }
}
