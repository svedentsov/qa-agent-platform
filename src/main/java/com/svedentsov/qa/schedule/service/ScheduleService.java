package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.JobStatsResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobHandlerValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ValidationResult;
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
    private final CronExpressionValidator cronValidator;
    private final JobHandlerValidator handlerValidator;

    public ScheduleService(ScheduledJobRepository scheduledJobRepository,
                           JobExecutionRepository jobExecutionRepository,
                           JobExecutor jobExecutor,
                           CronExpressionValidator cronValidator,
                           JobHandlerValidator handlerValidator) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobExecutor = jobExecutor;
        this.cronValidator = cronValidator;
        this.handlerValidator = handlerValidator;
    }

    public Mono<ScheduledJob> createJob(CreateScheduledJobRequest request) {
        return validateCreateRequest(request)
                .then(Mono.fromCallable(() -> {
                    ScheduledJob job = new ScheduledJob();
                    job.setName(request.name());
                    job.setDescription(request.description());
                    job.setTriggerType(request.triggerType());
                    job.setCronExpression(request.cronExpression());
                    job.setIntervalMs(request.intervalMs());
                    job.setExecuteAt(request.executeAt() != null ? Instant.parse(request.executeAt()) : null);
                    job.setHandlerClass(request.handlerClass());
                    job.setParameters(request.parameters());
                    job.setMaxRetries(request.maxRetries());
                    job.setTimeoutMs(request.timeoutMs());
                    job.setEnabled(request.enabled());
                    job.setStatus(JobStatus.PENDING);
                    job.setCreatedAt(Instant.now());
                    job.setUpdatedAt(Instant.now());
                    job.setRetryCount(0L);
                    return job;
                }))
                .flatMap(scheduledJobRepository::save);
    }

    private Mono<Void> validateCreateRequest(CreateScheduledJobRequest request) {
        ValidationResult handlerValidation = handlerValidator.validate(request.handlerClass());
        if (!handlerValidation.isValid()) {
            return Mono.error(new IllegalArgumentException(handlerValidation.getErrorMessage()));
        }

        if (JobTriggerType.CRON.equals(request.triggerType())) {
            ValidationResult cronValidation = cronValidator.validate(request.cronExpression());
            if (!cronValidation.isValid()) {
                return Mono.error(new IllegalArgumentException(cronValidation.getErrorMessage()));
            }
        }

        if (JobTriggerType.INTERVAL.equals(request.triggerType()) && (request.intervalMs() == null || request.intervalMs() <= 0)) {
            return Mono.error(new IllegalArgumentException("Interval must be > 0 milliseconds"));
        }

        if (JobTriggerType.ONE_TIME.equals(request.triggerType()) && request.executeAt() == null) {
            return Mono.error(new IllegalArgumentException("ExecuteAt timestamp required for one-time job"));
        }

        return Mono.empty();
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
                .flatMap(this::executeJob)
                .flatMap(scheduledJobRepository::save)
                .thenMany(jobExecutionRepository.findAllByScheduledJobId(id))
                .takeLast(1)
                .singleOrEmpty();
    }

    public Flux<ScheduledJob> executeDueJobs() {
        return scheduledJobRepository.findAllDueJobs()
                .flatMap(this::executeJob)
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

    private Mono<ScheduledJob> executeJob(ScheduledJob job) {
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
                    job.setLastExecutionAt(Instant.now());
                    job.setStatus(result.success() ? JobStatus.COMPLETED : JobStatus.FAILED);
                    job.setUpdatedAt(Instant.now());

                    execution.setFinishedAt(Instant.now());
                    execution.setStatus(result.success() ? JobStatus.COMPLETED : JobStatus.FAILED);
                    execution.setDurationMs(result.durationMs());
                    execution.setErrorMessage(result.success() ? null : result.message());

                    return jobExecutionRepository.save(execution).thenReturn(job);
                })
                .onErrorResume(error -> {
                    job.setStatus(JobStatus.FAILED);
                    job.setUpdatedAt(Instant.now());
                    execution.setFinishedAt(Instant.now());
                    execution.setStatus(JobStatus.FAILED);
                    execution.setErrorMessage(error.getMessage());

                    return jobExecutionRepository.save(execution).thenReturn(job);
                });
    }
}
