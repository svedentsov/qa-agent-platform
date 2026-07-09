package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ExecutionAttemptTimelineItem;
import com.svedentsov.qa.schedule.dto.JobActionAvailability;
import com.svedentsov.qa.schedule.dto.JobExecutionArtifactResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionDetailResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionHistoryResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionHistoryRow;
import com.svedentsov.qa.schedule.dto.JobExecutionLogEntryResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionLogResponse;
import com.svedentsov.qa.schedule.dto.JobScheduleOverview;
import com.svedentsov.qa.schedule.dto.LastExecutionView;
import com.svedentsov.qa.schedule.dto.NextExecutionView;
import com.svedentsov.qa.schedule.dto.PageMeta;
import com.svedentsov.qa.schedule.dto.RetryPolicyView;
import com.svedentsov.qa.schedule.dto.ScheduleAuditEventResponse;
import com.svedentsov.qa.schedule.dto.ScheduleAuditResponse;
import com.svedentsov.qa.schedule.dto.ScheduleParameterCopyResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobSummaryResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.JobExecutionArtifact;
import com.svedentsov.qa.schedule.entity.JobExecutionAttempt;
import com.svedentsov.qa.schedule.entity.JobExecutionLogEntry;
import com.svedentsov.qa.schedule.entity.ScheduleAuditEvent;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.repository.JobExecutionArtifactRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class ScheduleSummaryService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobExecutionAttemptRepository attemptRepository;
    private final JobExecutionArtifactRepository artifactRepository;
    private final ScheduleExecutionLogService logService;
    private final ScheduleAuditService auditService;
    private final ScheduleRetryPolicyService retryPolicyService;
    private final CronExpressionValidator cronExpressionValidator;
    private final Clock clock;

    public ScheduleSummaryService(ScheduledJobRepository scheduledJobRepository,
                                  JobExecutionRepository jobExecutionRepository,
                                  JobExecutionAttemptRepository attemptRepository,
                                  JobExecutionArtifactRepository artifactRepository,
                                  ScheduleExecutionLogService logService,
                                  ScheduleAuditService auditService,
                                  ScheduleRetryPolicyService retryPolicyService,
                                  CronExpressionValidator cronExpressionValidator,
                                  Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.attemptRepository = attemptRepository;
        this.artifactRepository = artifactRepository;
        this.logService = logService;
        this.auditService = auditService;
        this.retryPolicyService = retryPolicyService;
        this.cronExpressionValidator = cronExpressionValidator;
        this.clock = clock;
    }

    public Mono<ScheduledJobSummaryResponse> getSummary(Long jobId) {
        return scheduledJobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(notFound("Запланированная задача не найдена: " + jobId)))
                .flatMap(job -> jobExecutionRepository.findLatestByScheduledJobId(job.getId())
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .flatMap(optionalExecution -> {
                            Mono<Long> artifactCount = optionalExecution
                                    .map(execution -> artifactRepository.countByJobExecutionId(execution.getId()))
                                    .orElseGet(() -> Mono.just(0L));
                            return artifactCount.map(count -> summary(job, optionalExecution.orElse(null), count));
                        }));
    }

    public Mono<JobExecutionHistoryResponse> getHistory(Long jobId,
                                                        Instant from,
                                                        Instant to,
                                                        String status,
                                                        int page,
                                                        int size,
                                                        String sort) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) normalizedPage * normalizedSize;
        String normalizedStatus = normalizeStatus(status);
        boolean asc = sort != null && sort.toLowerCase(Locale.ROOT).contains("asc");
        Flux<JobExecution> rows = asc
                ? jobExecutionRepository.findHistoryAsc(jobId, from, to, normalizedStatus, normalizedSize, offset)
                : jobExecutionRepository.findHistory(jobId, from, to, normalizedStatus, normalizedSize, offset);

        return scheduledJobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(notFound("Запланированная задача не найдена: " + jobId)))
                .then(Mono.zip(
                        rows.collectList().flatMap(this::historyRows),
                        jobExecutionRepository.countHistory(jobId, from, to, normalizedStatus)
                ))
                .map(tuple -> new JobExecutionHistoryResponse(
                        jobId,
                        from,
                        to,
                        normalizedStatus,
                        tuple.getT1(),
                        new PageMeta(tuple.getT2(), normalizedPage, normalizedSize, offset)
                ));
    }

    public Mono<JobExecutionDetailResponse> getExecutionDetail(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(notFound("Запуск не найден: " + executionId)))
                .flatMap(execution -> Mono.zip(
                                scheduledJobRepository.findById(execution.getScheduledJobId()).map(Optional::of).defaultIfEmpty(Optional.empty()),
                                attempts(execution),
                                artifactResponses(execution.getId()).collectList()
                        )
                        .map(tuple -> executionDetail(execution, tuple.getT1().orElse(null), tuple.getT2(), tuple.getT3())));
    }

    public Flux<ExecutionAttemptTimelineItem> getAttempts(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(notFound("Запуск не найден: " + executionId)))
                .flatMapMany(execution -> attempts(execution).flatMapMany(Flux::fromIterable));
    }

    public Flux<JobExecutionArtifactResponse> getArtifacts(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(notFound("Запуск не найден: " + executionId)))
                .flatMapMany(execution -> artifactResponses(execution.getId()));
    }

    public Mono<JobExecutionLogResponse> getLogs(Long executionId, int page, int size) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = normalizeLogSize(size);
        long offset = (long) normalizedPage * normalizedSize;
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(notFound("Запуск не найден: " + executionId)))
                .then(Mono.zip(
                        logService.findLogs(executionId, normalizedPage, normalizedSize).map(this::logResponse).collectList(),
                        logService.countLogs(executionId)
                ))
                .map(tuple -> new JobExecutionLogResponse(
                        executionId,
                        tuple.getT1(),
                        new PageMeta(tuple.getT2(), normalizedPage, normalizedSize, offset)
                ));
    }

    public Mono<ScheduleAuditResponse> getAudit(Long scheduledJobId, int page, int size) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) normalizedPage * normalizedSize;
        return scheduledJobRepository.findById(scheduledJobId)
                .switchIfEmpty(Mono.error(notFound("Запланированная задача не найдена: " + scheduledJobId)))
                .then(Mono.zip(
                        auditService.findEvents(scheduledJobId, normalizedPage, normalizedSize).map(this::auditResponse).collectList(),
                        auditService.countEvents(scheduledJobId)
                ))
                .map(tuple -> new ScheduleAuditResponse(
                        scheduledJobId,
                        tuple.getT1(),
                        new PageMeta(tuple.getT2(), normalizedPage, normalizedSize, offset)
                ));
    }

    public Mono<ScheduleParameterCopyResponse> copyParameters(Long scheduledJobId) {
        return scheduledJobRepository.findById(scheduledJobId)
                .switchIfEmpty(Mono.error(notFound("Запланированная задача не найдена: " + scheduledJobId)))
                .flatMap(job -> auditService.record(job.getId(), null, "copy_parameters", "API", "Параметры запланированной задачи скопированы", null)
                        .thenReturn(new ScheduleParameterCopyResponse(job.getId(), job.getParameters(), clock.instant())));
    }

    private ScheduledJobSummaryResponse summary(ScheduledJob job, JobExecution latest, long artifactCount) {
        return new ScheduledJobSummaryResponse(
                overview(job),
                retryPolicyService.view(job),
                latest == null ? null : lastExecution(latest, artifactCount),
                nextExecution(job),
                actions(job),
                clock.instant()
        );
    }

    private JobScheduleOverview overview(ScheduledJob job) {
        return new JobScheduleOverview(
                job.getId(),
                job.getName(),
                job.getDescription(),
                job.getTriggerType(),
                job.getCronExpression(),
                cronDescription(job),
                job.getIntervalMs(),
                job.getExecuteAt(),
                job.getTimeZone(),
                job.getHandlerClass(),
                job.getParameters(),
                job.getExecutionMode(),
                job.getDeterministicHandlerClass(),
                job.getDeterministicParameters(),
                job.getGateHandlerClass(),
                job.getGateParameters(),
                job.getStatus(),
                job.isEnabled(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getLastExecutionAt(),
                job.getNextExecutionAt(),
                job.getTimeoutMs(),
                job.getProjectId(),
                job.getPipelineName()
        );
    }

    private LastExecutionView lastExecution(JobExecution execution, long artifactCount) {
        return new LastExecutionView(
                execution.getId(),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getRetryAttempts(),
                execution.getRetryState(),
                execution.getTriggerSource(),
                execution.getFailureType(),
                execution.getErrorMessage(),
                execution.getResultData(),
                execution.getEnvironment(),
                execution.getCodeVersion(),
                execution.getGitSha(),
                artifactCount
        );
    }

    private NextExecutionView nextExecution(ScheduledJob job) {
        Instant next = job.getNextExecutionAt();
        if (next == null) {
            return null;
        }
        ZoneId zone = resolveZone(job.getTimeZone());
        return new NextExecutionView(
                next,
                ZonedDateTime.ofInstant(next, zone).toLocalDateTime().toString(),
                zone.getId(),
                Math.max(0L, Duration.between(clock.instant(), next).toMillis())
        );
    }

    private JobActionAvailability actions(ScheduledJob job) {
        boolean running = JobStatus.RUNNING.equals(job.getStatus());
        return new JobActionAvailability(!running, running, true, job.getParameters() != null);
    }

    private Mono<List<JobExecutionHistoryRow>> historyRows(List<JobExecution> executions) {
        return Flux.fromIterable(executions)
                .flatMap(execution -> artifactRepository.countByJobExecutionId(execution.getId())
                        .defaultIfEmpty(0L)
                        .map(count -> historyRow(execution, count)))
                .collectList();
    }

    private JobExecutionHistoryRow historyRow(JobExecution execution, long artifactCount) {
        return new JobExecutionHistoryRow(
                execution.getId(),
                execution.getScheduledJobId(),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getRetryAttempts(),
                execution.getRetryState(),
                execution.getTriggerSource(),
                execution.getResultData(),
                execution.getErrorMessage(),
                execution.getFailureType(),
                execution.getTimedOut(),
                artifactCount
        );
    }

    private Mono<List<ExecutionAttemptTimelineItem>> attempts(JobExecution execution) {
        return attemptRepository.findAllByJobExecutionIdOrderByAttemptNumberAsc(execution.getId())
                .map(this::attemptItem)
                .collectList()
                .map(items -> items.isEmpty() ? List.of(fallbackAttempt(execution)) : items);
    }

    private ExecutionAttemptTimelineItem attemptItem(JobExecutionAttempt attempt) {
        Long attemptNumber = attempt.getAttemptNumber();
        return new ExecutionAttemptTimelineItem(
                attemptNumber,
                attemptNumber == null || attemptNumber <= 1L,
                attempt.getStatus(),
                attempt.getStartedAt(),
                attempt.getFinishedAt(),
                attempt.getDurationMs(),
                attempt.getErrorMessage(),
                attempt.getFailureType(),
                attempt.getTimedOut()
        );
    }

    private ExecutionAttemptTimelineItem fallbackAttempt(JobExecution execution) {
        Long attemptNumber = execution.getRetryAttempts() == null ? 1L : execution.getRetryAttempts();
        return new ExecutionAttemptTimelineItem(
                attemptNumber,
                attemptNumber <= 1L,
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getErrorMessage(),
                execution.getFailureType(),
                execution.getTimedOut()
        );
    }

    private JobExecutionDetailResponse executionDetail(JobExecution execution,
                                                       ScheduledJob job,
                                                       List<ExecutionAttemptTimelineItem> attempts,
                                                       List<JobExecutionArtifactResponse> artifacts) {
        return new JobExecutionDetailResponse(
                execution.getId(),
                execution.getScheduledJobId(),
                job == null ? null : job.getName(),
                firstNonBlank(execution.getHandlerClass(), job == null ? null : job.getHandlerClass()),
                execution.getStatus(),
                execution.getScheduledAt(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getQueueDelayMs(),
                execution.getRetryAttempts(),
                execution.getRetryState(),
                execution.getTimedOut(),
                execution.getTriggerSource(),
                execution.getFailureType(),
                execution.getErrorMessage(),
                execution.getResultData(),
                execution.getStackTrace(),
                execution.getFailureSignature(),
                execution.getFailureClusterId(),
                execution.getOwnerTeam(),
                execution.getExternalService(),
                execution.getExternalEndpoint(),
                execution.getNextRetryAt(),
                execution.getRetryExhaustedAt(),
                execution.getEnvironment(),
                execution.getCodeVersion(),
                execution.getGitSha(),
                attempts,
                artifacts
        );
    }

    private Flux<JobExecutionArtifactResponse> artifactResponses(Long executionId) {
        return artifactRepository.findAllByJobExecutionIdOrderByCreatedAtAsc(executionId)
                .map(this::artifactResponse);
    }

    private JobExecutionArtifactResponse artifactResponse(JobExecutionArtifact artifact) {
        return new JobExecutionArtifactResponse(
                artifact.getId(),
                artifact.getJobExecutionId(),
                artifact.getFileName(),
                artifact.getContentType(),
                artifact.getSizeBytes(),
                artifact.getStorageUri(),
                artifact.getChecksum(),
                artifact.getCreatedAt()
        );
    }

    private JobExecutionLogEntryResponse logResponse(JobExecutionLogEntry entry) {
        return new JobExecutionLogEntryResponse(
                entry.getId(),
                entry.getJobExecutionId(),
                entry.getTimestamp(),
                entry.getLevel(),
                entry.getMessage(),
                entry.getSource(),
                entry.getSequenceNumber()
        );
    }

    private ScheduleAuditEventResponse auditResponse(ScheduleAuditEvent event) {
        return new ScheduleAuditEventResponse(
                event.getId(),
                event.getScheduledJobId(),
                event.getJobExecutionId(),
                event.getAction(),
                event.getActor(),
                event.getSource(),
                event.getMessage(),
                event.getMetadata(),
                event.getCreatedAt()
        );
    }

    private String cronDescription(ScheduledJob job) {
        if (!JobTriggerType.CRON.equals(job.getTriggerType()) || job.getCronExpression() == null) {
            return null;
        }
        try {
            String normalized = cronExpressionValidator.normalize(job.getCronExpression());
            String[] parts = normalized.split(" ");
            if ("0".equals(parts[0]) && "*".equals(parts[3]) && "*".equals(parts[4]) && "*".equals(parts[5])) {
                return "Каждый день в " + twoDigits(parts[2]) + ":" + twoDigits(parts[1]) + " " + resolveZone(job.getTimeZone()).getId();
            }
        } catch (RuntimeException ignored) {
            return "Cron-выражение " + job.getCronExpression();
        }
        return "Cron-выражение " + job.getCronExpression() + " " + resolveZone(job.getTimeZone()).getId();
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return JobStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException exception) {
            throw new SummaryRequestException("Неподдерживаемый статус запуска: " + status);
        }
    }

    private int normalizeSize(int size) {
        if (size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    private int normalizeLogSize(int size) {
        if (size <= 0) {
            return 100;
        }
        return Math.min(size, 500);
    }

    private ZoneId resolveZone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.of(ScheduleCalculationService.DEFAULT_TIME_ZONE);
        }
        return ZoneId.of(timeZone.trim());
    }

    private String twoDigits(String value) {
        return value.length() == 1 ? "0" + value : value;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private SummaryNotFoundException notFound(String message) {
        return new SummaryNotFoundException(message);
    }

    public static class SummaryNotFoundException extends RuntimeException {
        public SummaryNotFoundException(String message) {
            super(message);
        }
    }

    public static class SummaryRequestException extends IllegalArgumentException {
        public SummaryRequestException(String message) {
            super(message);
        }
    }
}
