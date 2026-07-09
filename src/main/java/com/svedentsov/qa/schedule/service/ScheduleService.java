package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.agent.AgentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.JobStatsResponse;
import com.svedentsov.qa.schedule.dto.RescheduleJobRequest;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleReferenceResolution;
import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.JobExecutionAttempt;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationException;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ScheduleService {

    private static final long MAX_TIMEOUT_MS = 86_400_000L;
    private static final long STACK_TRACE_RESULT_LIMIT = 2_000L;
    private static final ObjectMapper COST_OBJECT_MAPPER = new ObjectMapper();

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobExecutionAttemptRepository attemptRepository;
    private final JobExecutor jobExecutor;
    private final ScheduleValidationService validationService;
    private final ScheduleCalculationService calculationService;
    private final ScheduleReferenceResolver referenceResolver;
    private final ScheduleFailureSignatureService failureSignatureService;
    private final ScheduleRetryPolicyService retryPolicyService;
    private final ScheduleExecutionLogService executionLogService;
    private final ScheduleAuditService auditService;
    private final ScheduleRuntimeMetadataProvider runtimeMetadataProvider;
    private final Clock clock;

    @Autowired
    public ScheduleService(ScheduledJobRepository scheduledJobRepository,
                           JobExecutionRepository jobExecutionRepository,
                           JobExecutionAttemptRepository attemptRepository,
                           JobExecutor jobExecutor,
                           ScheduleValidationService validationService,
                           ScheduleCalculationService calculationService,
                           ScheduleReferenceResolver referenceResolver,
                           ScheduleFailureSignatureService failureSignatureService,
                           ScheduleRetryPolicyService retryPolicyService,
                           ScheduleExecutionLogService executionLogService,
                           ScheduleAuditService auditService,
                           ScheduleRuntimeMetadataProvider runtimeMetadataProvider,
                           Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.attemptRepository = attemptRepository;
        this.jobExecutor = jobExecutor;
        this.validationService = validationService;
        this.calculationService = calculationService;
        this.referenceResolver = referenceResolver;
        this.failureSignatureService = failureSignatureService;
        this.retryPolicyService = retryPolicyService;
        this.executionLogService = executionLogService;
        this.auditService = auditService;
        this.runtimeMetadataProvider = runtimeMetadataProvider;
        this.clock = clock;
    }

    public ScheduleService(ScheduledJobRepository scheduledJobRepository,
                           JobExecutionRepository jobExecutionRepository,
                           JobExecutionAttemptRepository attemptRepository,
                           JobExecutor jobExecutor,
                           ScheduleValidationService validationService,
                           ScheduleCalculationService calculationService,
                           ScheduleReferenceResolver referenceResolver,
                           ScheduleFailureSignatureService failureSignatureService,
                           Clock clock) {
        this(
                scheduledJobRepository,
                jobExecutionRepository,
                attemptRepository,
                jobExecutor,
                validationService,
                calculationService,
                referenceResolver,
                failureSignatureService,
                new ScheduleRetryPolicyService(),
                ScheduleExecutionLogService.noop(),
                ScheduleAuditService.noop(),
                new ScheduleRuntimeMetadataProvider(new StandardEnvironment()),
                clock
        );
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
                    job.setExecutionMode(request.executionMode());
                    job.setDeterministicHandlerClass(trimToNull(request.deterministicHandlerClass()));
                    job.setDeterministicParameters(request.deterministicParameters());
                    job.setGateHandlerClass(trimToNull(request.gateHandlerClass()));
                    job.setGateParameters(request.gateParameters());
                    job.setMaxRetries(request.maxRetries());
                    applyRetryPolicy(job, request);
                    job.setTimeoutMs(request.timeoutMs());
                    job.setEnabled(request.enabled());
                    job.setProjectId(preview.binding() == null ? null : preview.binding().projectId());
                    job.setPipelineName(preview.binding() == null ? null : preview.binding().pipelineName());
                    job.setTargetType(effectiveTargetType(request));
                    job.setTargetName(effectiveTargetName(request, preview));
                    job.setMappingLevel(request.mappingLevel());
                    job.setOwner(trimToNull(request.owner()));
                    job.setParameterSchemaId(trimToNull(request.parameterSchemaId()));
                    job.setStatus(JobStatus.PENDING);
                    job.setCreatedAt(now);
                    job.setUpdatedAt(now);
                    job.setRetryCount(0L);
                    return scheduledJobRepository.save(job)
                            .flatMap(saved -> safeAudit(saved.getId(), null, "create", "API", "Запланированная задача создана", null)
                                    .thenReturn(saved));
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
                .flatMap(scheduledJobRepository::save)
                .flatMap(job -> safeAudit(job.getId(), null, "enable", "API", "Запланированная задача включена", null).thenReturn(job));
    }

    public Mono<ScheduledJob> disableJob(Long id) {
        return scheduledJobRepository.findById(id)
                .doOnNext(job -> job.setEnabled(false))
                .doOnNext(job -> job.setUpdatedAt(clock.instant()))
                .flatMap(scheduledJobRepository::save)
                .flatMap(job -> safeAudit(job.getId(), null, "disable", "API", "Запланированная задача отключена", null).thenReturn(job));
    }

    public Mono<ScheduledJob> updateJob(Long id, UpdateScheduledJobRequest request) {
        return scheduledJobRepository.findById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Запланированная задача не найдена: " + id)))
                .flatMap(existing -> {
                    CreateScheduledJobRequest mergedRequest = mergeRequest(existing, request);
                    return validateJob(mergedRequest, ScheduleDefaults.DEFAULT_PREVIEW_COUNT)
                            .flatMap(preview -> {
                                if (!preview.valid()) {
                                    return Mono.error(new ScheduleValidationException(preview));
                                }
                                applyUpdate(existing, mergedRequest, preview);
                                return scheduledJobRepository.save(existing)
                                        .flatMap(saved -> safeAudit(saved.getId(), null, "update", "API", "Запланированная задача обновлена", null)
                                                .thenReturn(saved));
                            });
                });
    }

    public Mono<ScheduledJob> rescheduleJob(Long id, RescheduleJobRequest request) {
        UpdateScheduledJobRequest update = new UpdateScheduledJobRequest(
                null,
                null,
                request.triggerType(),
                request.cronExpression(),
                request.intervalMs(),
                request.executeAt(),
                request.timeZone(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                request.enabled(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
        return updateJob(id, update)
                .flatMap(job -> safeAudit(job.getId(), null, "reschedule", "API", "Расписание задачи перенесено", null)
                        .thenReturn(job));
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

    public Flux<ScheduledJob> executeDueRetries() {
        return jobExecutionRepository.findAllQueuedRetries()
                .flatMap(execution -> scheduledJobRepository.findById(execution.getScheduledJobId())
                        .flatMap(job -> executeRetry(job, execution, "RETRY_QUEUE"))
                        .flatMap(scheduledJobRepository::save));
    }

    public Mono<JobExecution> retryExecutionNow(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Выполнение не найдено: " + executionId)))
                .flatMap(execution -> scheduledJobRepository.findById(execution.getScheduledJobId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Запланированная задача не найдена: " + execution.getScheduledJobId())))
                        .flatMap(job -> executeRetry(job, execution, "RETRY_NOW")
                                .flatMap(scheduledJobRepository::save)
                                .then(jobExecutionRepository.findById(execution.getId()))));
    }

    public Mono<Void> cancelRunningJob(Long jobId) {
        Instant now = clock.instant();
        boolean cancelledInMemory = jobExecutor.cancelJob(jobId);
        Mono<ScheduledJob> jobUpdate = scheduledJobRepository.findById(jobId)
                .doOnNext(job -> {
                    job.setStatus(JobStatus.CANCELLED);
                    job.setUpdatedAt(now);
                })
                .flatMap(scheduledJobRepository::save);
        Mono<Void> executionUpdate = jobExecutionRepository.findAllByScheduledJobIdAndStatus(jobId, JobStatus.RUNNING)
                .flatMap(execution -> cancelExecutionRecord(execution, now, cancelledInMemory ? "Отменено пользователем" : "Помечено как отмененное пользователем"))
                .then();
        return Mono.when(jobUpdate, executionUpdate).then();
    }

    public Mono<JobExecution> cancelExecution(Long executionId) {
        Instant now = clock.instant();
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Выполнение не найдено: " + executionId)))
                .flatMap(execution -> {
                    if (execution.getScheduledJobId() != null) {
                        jobExecutor.cancelJob(execution.getScheduledJobId());
                    }
                    Mono<ScheduledJob> jobUpdate = execution.getScheduledJobId() == null
                            ? Mono.empty()
                            : scheduledJobRepository.findById(execution.getScheduledJobId())
                            .doOnNext(job -> {
                                job.setStatus(JobStatus.CANCELLED);
                                job.setUpdatedAt(now);
                            })
                            .flatMap(scheduledJobRepository::save);
                    return cancelExecutionRecord(execution, now, "Отменено пользователем")
                            .flatMap(cancelled -> jobUpdate.thenReturn(cancelled));
                });
    }

    public Mono<ScheduledJob> updateTimeout(Long jobId, Long timeoutMs) {
        if (timeoutMs == null || timeoutMs <= 0 || timeoutMs > MAX_TIMEOUT_MS) {
            return Mono.error(new IllegalArgumentException("timeoutMs должен быть от 1 до " + MAX_TIMEOUT_MS));
        }
        return scheduledJobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Запланированная задача не найдена: " + jobId)))
                .doOnNext(job -> {
                    job.setTimeoutMs(timeoutMs);
                    job.setUpdatedAt(clock.instant());
                })
                .flatMap(scheduledJobRepository::save)
                .flatMap(job -> safeAudit(job.getId(), null, "timeout_update", "API", "Таймаут запланированной задачи обновлен", "timeoutMs=" + timeoutMs)
                        .thenReturn(job));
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
        execution.setRetryState(RetryState.NONE);
        execution.setOwnerTeam(failureSignatureService.metadata(job, job.getHandlerClass(), null, null, null, null).ownerTeam());
        ScheduleRuntimeMetadataProvider.RuntimeMetadata runtimeMetadata = runtimeMetadataProvider.current();
        execution.setEnvironment(runtimeMetadata.environment());
        execution.setCodeVersion(runtimeMetadata.codeVersion());
        execution.setGitSha(runtimeMetadata.gitSha());

        job.setStatus(JobStatus.RUNNING);
        job.setUpdatedAt(startedAt);

        return scheduledJobRepository.save(job)
                .then(jobExecutionRepository.save(execution))
                .flatMap(savedExecution -> safeAudit(job.getId(), savedExecution.getId(), "execute", triggerSource, "Запуск запланированной задачи начат", null)
                        .then(safeLog(savedExecution.getId(), "INFO", "планировщик", "Запуск начат", 1L))
                        .then(executeAttempt(job, savedExecution, scheduledRun, scheduledAt, 1L, triggerSource)));
    }

    private Mono<ScheduledJob> executeRetry(ScheduledJob job, JobExecution execution, String triggerSource) {
        if (JobStatus.RUNNING.equals(execution.getStatus()) || RetryState.RUNNING_RETRY.equals(effectiveRetryState(execution))) {
            return Mono.error(new IllegalStateException("Запуск уже выполняется: " + execution.getId()));
        }
        long nextAttempt = attempts(execution) + 1L;
        if (nextAttempt > maxAttempts(job)) {
            Instant now = clock.instant();
            execution.setRetryState(RetryState.EXHAUSTED);
            execution.setRetryExhaustedAt(now);
            execution.setNextRetryAt(null);
            execution.setStatus(JobStatus.FAILED);
            return jobExecutionRepository.save(execution)
                    .flatMap(savedExecution -> safeAudit(job.getId(), savedExecution.getId(), "retry_exhausted", triggerSource, "Лимит повторных попыток исчерпан", null)
                            .thenReturn(job));
        }
        execution.setTriggerSource(triggerSource);
        execution.setNextRetryAt(null);
        execution.setRetryState(RetryState.RUNNING_RETRY);
        execution.setStatus(JobStatus.RUNNING);
        job.setStatus(JobStatus.RUNNING);
        job.setUpdatedAt(clock.instant());
        return scheduledJobRepository.save(job)
                .then(jobExecutionRepository.save(execution))
                .flatMap(savedExecution -> safeAudit(job.getId(), savedExecution.getId(), "retry", triggerSource, "Повторный запуск запланированной задачи начат", "attempt=" + nextAttempt)
                        .then(safeLog(savedExecution.getId(), "INFO", "планировщик", "Попытка повтора " + nextAttempt + " начата", nextAttempt * 10L))
                        .then(executeAttempt(job, savedExecution, false, execution.getScheduledAt(), nextAttempt, triggerSource)));
    }

    private Mono<ScheduledJob> executeAttempt(ScheduledJob job,
                                              JobExecution execution,
                                              boolean scheduledRun,
                                              Instant scheduledAt,
                                              long attemptNumber,
                                              String triggerSource) {
        Instant attemptStartedAt = clock.instant();
        execution.setStatus(JobStatus.RUNNING);
        execution.setRetryAttempts(attemptNumber);
        execution.setRetryState(attemptNumber > 1L ? RetryState.RUNNING_RETRY : RetryState.NONE);
        execution.setTriggerSource(triggerSource);

        return jobExecutionRepository.save(execution)
                .then(jobExecutor.executeJob(job))
                .flatMap(result -> finishAttempt(job, execution, scheduledRun, attemptNumber, attemptStartedAt, result))
                .onErrorResume(error -> finishAttempt(
                        job,
                        execution,
                        scheduledRun,
                        attemptNumber,
                        attemptStartedAt,
                        new JobExecutionResult(false, error.getMessage(), error, Duration.between(attemptStartedAt, clock.instant()).toMillis(),
                                1L, false, "SYSTEM_ERROR")
                ));
    }

    private Mono<ScheduledJob> finishAttempt(ScheduledJob job,
                                             JobExecution execution,
                                             boolean scheduledRun,
                                             long attemptNumber,
                                             Instant attemptStartedAt,
                                             JobExecutionResult result) {
        Instant finishedAt = clock.instant();
        Throwable error = result.data() instanceof Throwable throwable ? throwable : null;
        return recordAttempt(execution, attemptNumber, attemptStartedAt, finishedAt, result, error)
                .then(Mono.defer(() -> {
                    job.setLastExecutionAt(finishedAt);
                    job.setUpdatedAt(finishedAt);
                    execution.setFinishedAt(finishedAt);
                    execution.setDurationMs(result.durationMs());
                    execution.setRetryAttempts(attemptNumber);
                    execution.setTimedOut(result.timedOut());
                    addExecutionCost(execution, result.data());

                    if (result.success()) {
                        boolean warning = !result.warnings().isEmpty();
                        job.setStatus(warning ? JobStatus.WARNING : JobStatus.COMPLETED);
                        execution.setStatus(warning ? JobStatus.WARNING : JobStatus.COMPLETED);
                        execution.setErrorMessage(null);
                        execution.setResultData(result.data() == null ? warningResultData(result) : result.data().toString());
                        execution.setFailureType(null);
                        execution.setRetryState(RetryState.NONE);
                        execution.setNextRetryAt(null);
                        execution.setRetryExhaustedAt(null);
                    } else {
                        applyFailureMetadata(job, execution, result, error);
                        if (attemptNumber < maxAttempts(job)) {
                            job.setStatus(JobStatus.FAILED);
                            execution.setStatus(JobStatus.FAILED);
                            execution.setRetryState(RetryState.QUEUED);
                            execution.setNextRetryAt(retryPolicyService.nextRetryAt(job, finishedAt, attemptNumber));
                            execution.setRetryExhaustedAt(null);
                        } else {
                            job.setStatus(JobStatus.FAILED);
                            execution.setStatus(JobStatus.FAILED);
                            execution.setRetryState(RetryState.EXHAUSTED);
                            execution.setNextRetryAt(null);
                            execution.setRetryExhaustedAt(finishedAt);
                        }
                    }

                    if (scheduledRun) {
                        job.setNextExecutionAt(calculationService.nextExecutionAfter(job, finishedAt));
                    }

                    return jobExecutionRepository.save(execution)
                            .flatMap(savedExecution -> recordCompletionEvent(savedExecution, result, attemptNumber).thenReturn(job));
                }));
    }

    private Mono<JobExecutionAttempt> recordAttempt(JobExecution execution,
                                                    long attemptNumber,
                                                    Instant startedAt,
                                                    Instant finishedAt,
                                                    JobExecutionResult result,
                                                    Throwable error) {
        if (execution.getId() == null) {
            return Mono.empty();
        }
        JobExecutionAttempt attempt = new JobExecutionAttempt();
        attempt.setJobExecutionId(execution.getId());
        attempt.setAttemptNumber(attemptNumber);
        attempt.setStatus(result.success() ? (result.warnings().isEmpty() ? JobStatus.COMPLETED : JobStatus.WARNING) : JobStatus.FAILED);
        attempt.setStartedAt(startedAt);
        attempt.setFinishedAt(finishedAt);
        attempt.setDurationMs(result.durationMs());
        attempt.setErrorMessage(result.success() ? null : result.message());
        attempt.setFailureType(result.success() ? null : result.failureType());
        attempt.setTimedOut(result.timedOut());
        attempt.setStackTrace(failureSignatureService.stackTrace(error));
        return attemptRepository.save(attempt);
    }

    private void applyFailureMetadata(ScheduledJob job,
                                      JobExecution execution,
                                      JobExecutionResult result,
                                      Throwable error) {
        String resultData = result.data() == null ? null : result.data().toString();
        ScheduleFailureSignatureService.FailureMetadata metadata = failureSignatureService.metadata(
                job,
                execution.getHandlerClass(),
                result.failureType(),
                result.message(),
                resultData,
                error
        );
        execution.setErrorMessage(result.message());
        execution.setResultData(limit(resultData, STACK_TRACE_RESULT_LIMIT));
        execution.setFailureType(result.failureType());
        execution.setStackTrace(metadata.stackTrace());
        execution.setFailureSignature(metadata.failureSignature());
        execution.setFailureClusterId(metadata.failureClusterId());
        execution.setOwnerTeam(metadata.ownerTeam());
        execution.setExternalService(metadata.externalService());
        execution.setExternalEndpoint(metadata.externalEndpoint());
    }

    private void addExecutionCost(JobExecution execution, Object resultData) {
        Double cost = extractCost(resultData);
        if (cost == null) {
            return;
        }
        double previousCost = execution.getCost() == null ? 0.0 : execution.getCost();
        execution.setCost(roundCost(previousCost + cost));
    }

    private Double extractCost(Object value) {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        return extractCost(value, seen);
    }

    private Double extractCost(Object value, Set<Object> seen) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String) && !(value instanceof Number) && !seen.add(value)) {
            return null;
        }
        if (value instanceof AgentResult agentResult) {
            return extractCost(agentResult.details(), seen);
        }
        if (value instanceof Map<?, ?> map) {
            Double direct = directCost(map);
            if (direct != null) {
                return direct;
            }
            return sumNestedCosts(map.values(), seen);
        }
        if (value instanceof Iterable<?> iterable) {
            return sumNestedCosts(iterable, seen);
        }
        if (value instanceof String text) {
            return extractCostFromJson(text, seen);
        }
        return null;
    }

    private Double extractCostFromJson(String text, Set<Object> seen) {
        String trimmed = text == null ? "" : text.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return null;
        }
        try {
            Object parsed = COST_OBJECT_MAPPER.readValue(trimmed, Object.class);
            return extractCost(parsed, seen);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Double directCost(Map<?, ?> map) {
        for (String key : List.of(
                "costUsd",
                "cost_usd",
                "totalCostUsd",
                "total_cost_usd",
                "totalCost",
                "total_cost",
                "costPerRunUsd",
                "cost_per_run_usd",
                "cost"
        )) {
            if (map.containsKey(key)) {
                Double cost = parseCost(map.get(key));
                if (cost != null) {
                    return cost;
                }
            }
        }
        return null;
    }

    private Double sumNestedCosts(Iterable<?> values, Set<Object> seen) {
        double total = 0.0;
        boolean found = false;
        for (Object nested : values) {
            Double cost = extractCost(nested, seen);
            if (cost != null) {
                total += cost;
                found = true;
            }
        }
        return found ? total : null;
    }

    private Double parseCost(Object value) {
        if (value instanceof Number number) {
            double parsed = number.doubleValue();
            return Double.isFinite(parsed) && parsed >= 0.0 ? parsed : null;
        }
        if (value instanceof String text) {
            try {
                String normalized = text.trim().replace("$", "").replace(",", ".");
                if (normalized.isBlank()) {
                    return null;
                }
                double parsed = Double.parseDouble(normalized);
                return Double.isFinite(parsed) && parsed >= 0.0 ? parsed : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private double roundCost(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    private Mono<JobExecution> cancelExecutionRecord(JobExecution execution, Instant now, String message) {
        execution.setStatus(JobStatus.CANCELLED);
        execution.setFinishedAt(now);
        execution.setDurationMs(execution.getStartedAt() == null ? null : Duration.between(execution.getStartedAt(), now).toMillis());
        execution.setErrorMessage(message);
        execution.setFailureType("CANCELLED");
        execution.setTimedOut(false);
        execution.setRetryState(RetryState.NONE);
        execution.setNextRetryAt(null);
        execution.setRetryExhaustedAt(null);
        return jobExecutionRepository.save(execution)
                .flatMap(savedExecution -> safeLog(savedExecution.getId(), "WARN", "планировщик", message, 9_999L)
                        .then(safeAudit(savedExecution.getScheduledJobId(), savedExecution.getId(), "cancel", "API", message, null))
                        .thenReturn(savedExecution));
    }

    private Long queueDelayMs(Instant scheduledAt, Instant startedAt) {
        if (scheduledAt == null || startedAt == null) {
            return null;
        }
        return Math.max(0L, Duration.between(scheduledAt, startedAt).toMillis());
    }

    private long attempts(JobExecution execution) {
        return execution.getRetryAttempts() == null ? 1L : Math.max(1L, execution.getRetryAttempts());
    }

    private long maxAttempts(ScheduledJob job) {
        return retryPolicyService.maxAttempts(job);
    }

    private RetryState effectiveRetryState(JobExecution execution) {
        return execution.getRetryState() == null ? RetryState.NONE : execution.getRetryState();
    }

    private String limit(String value, long maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, (int) maxLength) + "...";
    }

    private CreateScheduledJobRequest mergeRequest(ScheduledJob job, UpdateScheduledJobRequest request) {
        JobTriggerType triggerType = request.triggerType() == null ? job.getTriggerType() : request.triggerType();
        boolean enabled = request.enabled() == null ? job.isEnabled() : request.enabled();
        return new CreateScheduledJobRequest(
                firstNonNull(request.name(), job.getName()),
                firstNonNull(request.description(), job.getDescription()),
                triggerType,
                firstNonNull(request.cronExpression(), job.getCronExpression()),
                firstNonNull(request.intervalMs(), job.getIntervalMs()),
                firstNonNull(request.executeAt(), job.getExecuteAt() == null ? null : job.getExecuteAt().toString()),
                firstNonNull(request.timeZone(), job.getTimeZone()),
                firstNonNull(request.handlerClass(), job.getHandlerClass()),
                firstNonNull(request.parameters(), job.getParameters()),
                firstNonNull(request.executionMode(), job.getExecutionMode()),
                firstNonNull(request.deterministicHandlerClass(), job.getDeterministicHandlerClass()),
                firstNonNull(request.deterministicParameters(), job.getDeterministicParameters()),
                firstNonNull(request.gateHandlerClass(), job.getGateHandlerClass()),
                firstNonNull(request.gateParameters(), job.getGateParameters()),
                firstNonNull(request.maxRetries(), job.getMaxRetries()),
                firstNonNull(request.timeoutMs(), job.getTimeoutMs()),
                enabled,
                firstNonNull(request.projectId(), job.getProjectId() == null ? null : job.getProjectId().toString()),
                firstNonNull(request.pipelineName(), job.getPipelineName()),
                firstNonNull(request.targetType(), job.getTargetType()),
                firstNonNull(request.targetName(), job.getTargetName()),
                firstNonNull(request.mappingLevel(), job.getMappingLevel()),
                firstNonNull(request.owner(), job.getOwner()),
                firstNonNull(request.parameterSchemaId(), job.getParameterSchemaId()),
                firstNonNull(request.retryStrategy(), job.getRetryStrategy()),
                firstNonNull(request.retryInitialDelayMs(), job.getRetryInitialDelayMs()),
                firstNonNull(request.retryMultiplier(), job.getRetryMultiplier()),
                firstNonNull(request.retryMaxDelayMs(), job.getRetryMaxDelayMs()),
                firstNonNull(request.retryDelaySequence(), job.getRetryDelaySequence())
        );
    }

    private void applyUpdate(ScheduledJob job,
                             CreateScheduledJobRequest request,
                             SchedulePreviewResponse preview) {
        job.setName(request.name());
        job.setDescription(request.description());
        job.setTriggerType(request.triggerType());
        job.setCronExpression(JobTriggerType.CRON.equals(request.triggerType()) ? request.cronExpression() : null);
        job.setIntervalMs(JobTriggerType.INTERVAL.equals(request.triggerType()) ? request.intervalMs() : null);
        job.setExecuteAt(JobTriggerType.ONE_TIME.equals(request.triggerType()) && request.executeAt() != null
                ? calculationService.parseExecuteAt(request.executeAt(), calculationService.resolveZone(preview.timeZone()))
                : null);
        job.setTimeZone(preview.timeZone());
        job.setNextExecutionAt(preview.nextRuns().isEmpty() ? null : preview.nextRuns().getFirst().scheduledAt());
        job.setHandlerClass(request.handlerClass());
        job.setParameters(request.parameters());
        job.setExecutionMode(request.executionMode());
        job.setDeterministicHandlerClass(trimToNull(request.deterministicHandlerClass()));
        job.setDeterministicParameters(request.deterministicParameters());
        job.setGateHandlerClass(trimToNull(request.gateHandlerClass()));
        job.setGateParameters(request.gateParameters());
        job.setMaxRetries(request.maxRetries());
        applyRetryPolicy(job, request);
        job.setTimeoutMs(request.timeoutMs());
        job.setEnabled(request.enabled());
        job.setProjectId(preview.binding() == null ? null : preview.binding().projectId());
        job.setPipelineName(preview.binding() == null ? null : preview.binding().pipelineName());
        job.setTargetType(effectiveTargetType(request));
        job.setTargetName(effectiveTargetName(request, preview));
        job.setMappingLevel(request.mappingLevel());
        job.setOwner(trimToNull(request.owner()));
        job.setParameterSchemaId(trimToNull(request.parameterSchemaId()));
        job.setUpdatedAt(clock.instant());
    }

    private <T> T firstNonNull(T candidate, T fallback) {
        return candidate == null ? fallback : candidate;
    }

    private void applyRetryPolicy(ScheduledJob job, CreateScheduledJobRequest request) {
        job.setRetryStrategy(request.retryStrategy() == null ? RetryStrategy.EXPONENTIAL : request.retryStrategy());
        job.setRetryInitialDelayMs(request.retryInitialDelayMs() == null
                ? ScheduleDefaults.DEFAULT_RETRY_INITIAL_DELAY_MS
                : request.retryInitialDelayMs());
        job.setRetryMultiplier(request.retryMultiplier() == null
                ? ScheduleDefaults.DEFAULT_RETRY_MULTIPLIER
                : request.retryMultiplier());
        job.setRetryMaxDelayMs(request.retryMaxDelayMs() == null
                ? ScheduleDefaults.DEFAULT_RETRY_MAX_DELAY_MS
                : request.retryMaxDelayMs());
        job.setRetryDelaySequence(request.retryDelaySequence());
    }

    private ScheduleTargetType effectiveTargetType(CreateScheduledJobRequest request) {
        if (request.targetType() != null) {
            return request.targetType();
        }
        if (request.pipelineName() != null && !request.pipelineName().isBlank()) {
            return ScheduleTargetType.PIPELINE;
        }
        return null;
    }

    private String effectiveTargetName(CreateScheduledJobRequest request, SchedulePreviewResponse preview) {
        String targetName = trimToNull(request.targetName());
        if (targetName != null) {
            return targetName;
        }
        if (request.targetType() == ScheduleTargetType.PIPELINE || effectiveTargetType(request) == ScheduleTargetType.PIPELINE) {
            if (preview.binding() != null && preview.binding().pipelineName() != null) {
                return preview.binding().pipelineName();
            }
            return trimToNull(request.pipelineName());
        }
        return null;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private Mono<Void> recordCompletionEvent(JobExecution execution, JobExecutionResult result, long attemptNumber) {
        String level = result.success() ? (result.warnings().isEmpty() ? "INFO" : "WARN") : "ERROR";
        String message = result.success()
                ? (result.warnings().isEmpty() ? "Запуск завершен" : "Запуск завершен с предупреждениями: " + String.join("; ", result.warnings()))
                : "Запуск завершился ошибкой: " + result.message();
        return safeLog(execution.getId(), level, "планировщик", message, attemptNumber * 10L + 1L)
                .then(safeAudit(
                        execution.getScheduledJobId(),
                        execution.getId(),
                        result.success() ? (result.warnings().isEmpty() ? "complete" : "complete_with_warnings") : "fail",
                        execution.getTriggerSource(),
                        message,
                        "attempt=" + attemptNumber
                ));
    }

    private Mono<Void> safeLog(Long executionId, String level, String source, String message, long sequenceNumber) {
        return executionLogService.record(executionId, level, source, message, sequenceNumber)
                .onErrorResume(ignored -> Mono.empty())
                .then();
    }

    private Mono<Void> safeAudit(Long scheduledJobId,
                                 Long executionId,
                                 String action,
                                 String source,
                                 String message,
                                 String metadata) {
        return auditService.record(scheduledJobId, executionId, action, source, message, metadata)
                .onErrorResume(ignored -> Mono.empty())
                .then();
    }

    private String warningResultData(JobExecutionResult result) {
        if (result.warnings().isEmpty()) {
            return null;
        }
        return "предупреждения: " + String.join("; ", result.warnings());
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
