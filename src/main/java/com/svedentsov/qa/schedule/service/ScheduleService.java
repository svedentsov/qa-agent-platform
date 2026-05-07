package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.JobStatsResponse;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleReferenceResolution;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import com.svedentsov.qa.schedule.model.ScheduleValidationException;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class ScheduleService {

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobExecutor jobExecutor;
    private final ScheduleValidationService validationService;
    private final ScheduleCalculationService calculationService;
    private final ScheduleReferenceResolver referenceResolver;
    private final Clock clock;

    public ScheduleService(ScheduledJobRepository scheduledJobRepository,
                           JobExecutionRepository jobExecutionRepository,
                           JobExecutor jobExecutor,
                           ScheduleValidationService validationService,
                           ScheduleCalculationService calculationService,
                           ScheduleReferenceResolver referenceResolver,
                           Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobExecutor = jobExecutor;
        this.validationService = validationService;
        this.calculationService = calculationService;
        this.referenceResolver = referenceResolver;
        this.clock = clock;
    }

    public Mono<ScheduledJob> createJob(CreateScheduledJobRequest request) {
        return validateJob(request, ScheduleDefaults.DEFAULT_PREVIEW_COUNT)
                .flatMap(preview -> {
                    if (!preview.valid()) {
                        return Mono.error(new ScheduleValidationException(preview));
                    }
                    Instant now = clock.instant();
                    ScheduledJob job = new ScheduledJob();
                    job.setName(request.name());
                    job.setDescription(request.description());
                    job.setTriggerType(request.triggerType());
                    job.setCronExpression(request.cronExpression());
                    job.setIntervalMs(request.intervalMs());
                    job.setExecuteAt(request.executeAt() != null
                            ? calculationService.parseExecuteAt(request.executeAt(), calculationService.resolveZone(preview.timeZone()))
                            : null);
                    job.setTimeZone(preview.timeZone());
                    job.setNextExecutionAt(preview.nextRuns().isEmpty() ? null : preview.nextRuns().getFirst().scheduledAt());
                    job.setHandlerClass(request.handlerClass());
                    job.setParameters(request.parameters());
                    job.setMaxRetries(request.maxRetries());
                    job.setTimeoutMs(request.timeoutMs());
                    job.setEnabled(request.enabled());
                    job.setProjectId(preview.binding() == null ? null : preview.binding().projectId());
                    job.setPipelineName(preview.binding() == null ? null : preview.binding().pipelineName());
                    job.setStatus(JobStatus.PENDING);
                    job.setCreatedAt(now);
                    job.setUpdatedAt(now);
                    job.setRetryCount(0L);
                    return scheduledJobRepository.save(job);
                });
    }

    public Mono<SchedulePreviewResponse> validateJob(CreateScheduledJobRequest request, int previewCount) {
        return Mono.fromCallable(() -> validationService.validateAndPreview(request, previewCount))
                .flatMap(preview -> referenceResolver.resolve(request)
                        .map(referenceResolution -> mergeReferenceResolution(preview, referenceResolution)));
    }

    public Flux<ScheduledJob> findAllJobs(Pageable pageable) {
        return scheduledJobRepository.findAllBy(pageable);
    }

    public Flux<JobExecution> findJobExecutions(Long jobId, Pageable pageable) {
        return jobExecutionRepository.findAllByScheduledJobId(jobId, pageable);
    }

    public Mono<ScheduledJob> findJobById(Long id) {
        return scheduledJobRepository.findById(id);
    }

    public Mono<Void> deleteJob(Long id) {
        return scheduledJobRepository.deleteById(id);
    }

    public Mono<ScheduledJob> enableJob(Long id) {
        return scheduledJobRepository.findById(id)
                .doOnNext(job -> job.setEnabled(true))
                .doOnNext(job -> {
                    if (job.getNextExecutionAt() == null) {
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, clock.instant()));
                    }
                })
                .doOnNext(job -> job.setUpdatedAt(clock.instant()))
                .flatMap(scheduledJobRepository::save);
    }

    public Mono<ScheduledJob> disableJob(Long id) {
        return scheduledJobRepository.findById(id)
                .doOnNext(job -> job.setEnabled(false))
                .doOnNext(job -> job.setUpdatedAt(clock.instant()))
                .flatMap(scheduledJobRepository::save);
    }

    public Mono<JobExecution> triggerJob(Long id) {
        return scheduledJobRepository.findById(id)
                .flatMap(job -> executeJob(job, false, null, "MANUAL"))
                .flatMap(scheduledJobRepository::save)
                .thenMany(jobExecutionRepository.findAllByScheduledJobId(id))
                .takeLast(1)
                .singleOrEmpty();
    }

    public Mono<ScheduledJobRunResult> createAndRunJob(CreateScheduledJobRequest request) {
        return createJob(request)
                .flatMap(job -> executeJob(job, false, null, "CREATE_AND_RUN")
                        .flatMap(scheduledJobRepository::save)
                        .flatMap(savedJob -> jobExecutionRepository.findAllByScheduledJobId(savedJob.getId())
                                .takeLast(1)
                                .singleOrEmpty()
                                .map(execution -> new ScheduledJobRunResult(savedJob, execution))));
    }

    public Flux<ScheduledJob> executeDueJobs() {
        return scheduledJobRepository.findAllDueJobs()
                .flatMap(job -> executeJob(job, true, job.getNextExecutionAt(), "SCHEDULED"))
                .flatMap(scheduledJobRepository::save);
    }

    public Mono<JobStatsResponse> getStats() {
        return scheduledJobRepository.findAll()
                .collectList()
                .map(jobs -> {
                    long totalJobs = jobs.size();
                    long enabledJobs = jobs.stream().filter(ScheduledJob::isEnabled).count();
                    long runningJobs = jobs.stream().filter(job -> JobStatus.RUNNING.equals(job.getStatus())).count();
                    return new JobStatsResponse(totalJobs, enabledJobs, runningJobs, 0, 0);
                });
    }

    private Mono<ScheduledJob> executeJob(ScheduledJob job,
                                          boolean scheduledRun,
                                          Instant scheduledAt,
                                          String triggerSource) {
        if (JobStatus.RUNNING.equals(job.getStatus())) {
            return Mono.just(job);
        }

        Instant startedAt = clock.instant();
        JobExecution execution = new JobExecution();
        execution.setScheduledJobId(job.getId());
        execution.setStatus(JobStatus.RUNNING);
        execution.setStartedAt(startedAt);
        execution.setScheduledAt(scheduledAt);
        execution.setQueueDelayMs(queueDelayMs(scheduledAt, startedAt));
        execution.setHandlerClass(job.getHandlerClass());
        execution.setTriggerSource(triggerSource);
        execution.setRetryAttempts(1L);
        execution.setTimedOut(false);

        return jobExecutionRepository.save(execution)
                .then(jobExecutor.executeJob(job))
                .flatMap(result -> {
                    Instant finishedAt = clock.instant();
                    job.setLastExecutionAt(finishedAt);
                    job.setStatus(result.success() ? JobStatus.COMPLETED : JobStatus.FAILED);
                    job.setUpdatedAt(finishedAt);
                    if (scheduledRun) {
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, finishedAt));
                    }

                    execution.setFinishedAt(finishedAt);
                    execution.setStatus(result.success() ? JobStatus.COMPLETED : JobStatus.FAILED);
                    execution.setDurationMs(result.durationMs());
                    execution.setErrorMessage(result.success() ? null : result.message());
                    execution.setResultData(result.data() == null ? null : result.data().toString());
                    execution.setRetryAttempts(Math.max(1L, result.attempts()));
                    execution.setTimedOut(result.timedOut());
                    execution.setFailureType(result.success() ? null : result.failureType());

                    return jobExecutionRepository.save(execution).thenReturn(job);
                })
                .onErrorResume(error -> {
                    Instant finishedAt = clock.instant();
                    job.setStatus(JobStatus.FAILED);
                    job.setUpdatedAt(finishedAt);
                    if (scheduledRun) {
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, finishedAt));
                    }
                    execution.setFinishedAt(finishedAt);
                    execution.setStatus(JobStatus.FAILED);
                    execution.setErrorMessage(error.getMessage());
                    execution.setRetryAttempts(1L);
                    execution.setTimedOut(false);
                    execution.setFailureType("SYSTEM_ERROR");

                    return jobExecutionRepository.save(execution).thenReturn(job);
                });
    }

    private Long queueDelayMs(Instant scheduledAt, Instant startedAt) {
        if (scheduledAt == null || startedAt == null) {
            return null;
        }
        return Math.max(0L, Duration.between(scheduledAt, startedAt).toMillis());
    }

    private SchedulePreviewResponse mergeReferenceResolution(SchedulePreviewResponse preview,
                                                             ScheduleReferenceResolution referenceResolution) {
        List<FieldValidationError> errors = new ArrayList<>(preview.errors());
        errors.addAll(referenceResolution.errors());
        ScheduleBindingPreview binding = referenceResolution.binding() == null
                ? ScheduleBindingPreview.empty()
                : referenceResolution.binding();

        return new SchedulePreviewResponse(
                preview.valid() && referenceResolution.errors().isEmpty(),
                preview.timeZone(),
                List.copyOf(errors),
                preview.warnings(),
                preview.nextRuns(),
                preview.executionEstimate(),
                preview.reliability(),
                preview.cron(),
                binding
        );
    }

    public record ScheduledJobRunResult(ScheduledJob job, JobExecution execution) {}
}
