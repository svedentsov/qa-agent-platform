package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.JobStatsResponse;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleValidationException;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

@Service
public class ScheduleService {

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobExecutor jobExecutor;
    private final ScheduleValidationService validationService;
    private final ScheduleCalculationService calculationService;

    public ScheduleService(ScheduledJobRepository scheduledJobRepository,
                           JobExecutionRepository jobExecutionRepository,
                           JobExecutor jobExecutor,
                           ScheduleValidationService validationService,
                           ScheduleCalculationService calculationService) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobExecutor = jobExecutor;
        this.validationService = validationService;
        this.calculationService = calculationService;
    }

    public Mono<ScheduledJob> createJob(CreateScheduledJobRequest request) {
        return Mono.fromCallable(() -> validationService.validateAndPreview(request, 5))
                .flatMap(preview -> {
                    if (!preview.valid()) {
                        return Mono.error(new ScheduleValidationException(preview));
                    }
                    Instant now = Instant.now();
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
                    job.setStatus(JobStatus.PENDING);
                    job.setCreatedAt(now);
                    job.setUpdatedAt(now);
                    job.setRetryCount(0L);
                    return scheduledJobRepository.save(job);
                });
    }

    public Mono<SchedulePreviewResponse> validateJob(CreateScheduledJobRequest request, int previewCount) {
        return Mono.fromCallable(() -> validationService.validateAndPreview(request, previewCount));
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
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, Instant.now()));
                    }
                })
                .doOnNext(job -> job.setUpdatedAt(Instant.now()))
                .flatMap(scheduledJobRepository::save);
    }

    public Mono<ScheduledJob> disableJob(Long id) {
        return scheduledJobRepository.findById(id)
                .doOnNext(job -> job.setEnabled(false))
                .doOnNext(job -> job.setUpdatedAt(Instant.now()))
                .flatMap(scheduledJobRepository::save);
    }

    public Mono<JobExecution> triggerJob(Long id) {
        return scheduledJobRepository.findById(id)
                .flatMap(job -> executeJob(job, false))
                .flatMap(scheduledJobRepository::save)
                .thenMany(jobExecutionRepository.findAllByScheduledJobId(id))
                .takeLast(1)
                .singleOrEmpty();
    }

    public Flux<ScheduledJob> executeDueJobs() {
        return scheduledJobRepository.findAllDueJobs()
                .flatMap(job -> executeJob(job, true))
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

    private Mono<ScheduledJob> executeJob(ScheduledJob job, boolean scheduledRun) {
        if (JobStatus.RUNNING.equals(job.getStatus())) {
            return Mono.just(job);
        }

        JobExecution execution = new JobExecution();
        execution.setScheduledJobId(job.getId());
        execution.setStatus(JobStatus.RUNNING);
        execution.setStartedAt(Instant.now());

        return jobExecutionRepository.save(execution)
                .then(jobExecutor.executeJob(job))
                .flatMap(result -> {
                    Instant finishedAt = Instant.now();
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

                    return jobExecutionRepository.save(execution).thenReturn(job);
                })
                .onErrorResume(error -> {
                    Instant finishedAt = Instant.now();
                    job.setStatus(JobStatus.FAILED);
                    job.setUpdatedAt(finishedAt);
                    if (scheduledRun) {
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, finishedAt));
                    }
                    execution.setFinishedAt(finishedAt);
                    execution.setStatus(JobStatus.FAILED);
                    execution.setErrorMessage(error.getMessage());

                    return jobExecutionRepository.save(execution).thenReturn(job);
                });
    }
}
