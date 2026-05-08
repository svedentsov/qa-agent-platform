package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleFailureActionResponse;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.FailedScheduledJobRow;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.FailureAction;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.FailureKpi;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.PageMeta;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.RelatedExecution;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.RetryHistoryItem;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse.ScheduledJobFailureDetail;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.JobExecutionAttempt;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ScheduleFailureDashboardService {

    private static final Logger log = LoggerFactory.getLogger(ScheduleFailureDashboardService.class);
    private static final int DEFAULT_LIMIT = 25;
    private static final int MAX_LIMIT = 100;

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobExecutionAttemptRepository attemptRepository;
    private final ScheduleFailureSignatureService signatureService;
    private final ScheduleService scheduleService;
    private final Clock clock;

    public ScheduleFailureDashboardService(ScheduledJobRepository scheduledJobRepository,
                                           JobExecutionRepository jobExecutionRepository,
                                           JobExecutionAttemptRepository attemptRepository,
                                           ScheduleFailureSignatureService signatureService,
                                           ScheduleService scheduleService,
                                           Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.attemptRepository = attemptRepository;
        this.signatureService = signatureService;
        this.scheduleService = scheduleService;
        this.clock = clock;
    }

    public Mono<ScheduleFailureDashboardResponse> getDashboard(String window,
                                                               Instant from,
                                                               Instant to,
                                                               String status,
                                                               String handler,
                                                               String owner,
                                                               String failureType,
                                                               String query,
                                                               int requestedLimit,
                                                               int requestedOffset) {
        return Mono.defer(() -> {
            Window resolvedWindow = resolveWindow(window, from, to);
            Window baselineWindow = new Window(
                    resolvedWindow.start().minus(resolvedWindow.duration()),
                    resolvedWindow.start(),
                    resolvedWindow.duration()
            );
            int limit = normalizeLimit(requestedLimit);
            int offset = Math.max(0, requestedOffset);

            Mono<List<ScheduledJob>> jobs = scheduledJobRepository.findAll().collectList();
            Mono<List<JobExecution>> currentExecutions = jobExecutionRepository
                    .findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(resolvedWindow.start(), resolvedWindow.end())
                    .collectList();
            Mono<List<JobExecution>> baselineExecutions = jobExecutionRepository
                    .findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(baselineWindow.start(), baselineWindow.end())
                    .collectList();
            Mono<List<JobExecution>> runningExecutions = jobExecutionRepository.findAllByStatus(JobStatus.RUNNING).collectList();
            Mono<List<JobExecution>> retryQueue = jobExecutionRepository.findAllByRetryState(RetryState.QUEUED).collectList();

            return Mono.zip(jobs, currentExecutions, baselineExecutions, runningExecutions, retryQueue)
                    .flatMap(tuple -> buildDashboard(
                            tuple.getT1(),
                            tuple.getT2(),
                            tuple.getT3(),
                            tuple.getT4(),
                            tuple.getT5(),
                            resolvedWindow,
                            status,
                            handler,
                            owner,
                            failureType,
                            query,
                            limit,
                            offset
                    ));
        });
    }

    public Mono<ScheduledJobFailureDetail> getFailureDetail(Long executionId, String window, Instant from, Instant to) {
        return Mono.defer(() -> {
            Window resolvedWindow = resolveWindow(window, from, to);
            Mono<List<ScheduledJob>> jobs = scheduledJobRepository.findAll().collectList();
            Mono<List<JobExecution>> executions = jobExecutionRepository
                    .findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(resolvedWindow.start(), resolvedWindow.end())
                    .collectList();
            return jobExecutionRepository.findById(executionId)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Выполнение не найдено: " + executionId)))
                    .flatMap(selected -> Mono.zip(jobs, executions)
                            .flatMap(tuple -> buildDetail(selected, tuple.getT1(), ensureIncluded(tuple.getT2(), selected), resolvedWindow)));
        });
    }

    public Mono<ScheduleFailureActionResponse> retryNow(Long executionId) {
        return scheduleService.retryExecutionNow(executionId)
                .map(execution -> actionResponse("retry_now", "accepted", "Повтор запущен", execution));
    }

    public Mono<ScheduleFailureActionResponse> cancel(Long executionId) {
        return scheduleService.cancelExecution(executionId)
                .map(execution -> actionResponse("cancel", "completed", "Выполнение отменено", execution));
    }

    public Mono<ScheduleFailureActionResponse> updateTimeout(Long jobId, Long timeoutMs) {
        return scheduleService.updateTimeout(jobId, timeoutMs)
                .map(job -> {
                    log.info("Действие по сбою расписания выполнено: action=increase_timeout, jobId={}, timeoutMs={}",
                            job.getId(), job.getTimeoutMs());
                    return new ScheduleFailureActionResponse(
                            "increase_timeout",
                            "completed",
                            "Таймаут обновлен",
                            null,
                            job.getId(),
                            clock.instant()
                    );
                });
    }

    public Mono<ScheduleFailureActionResponse> escalate(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Выполнение не найдено: " + executionId)))
                .map(execution -> {
                    log.warn("Сбой запланированной задачи эскалирован: executionId={}, jobId={}, failureType={}",
                            execution.getId(), execution.getScheduledJobId(), execution.getFailureType());
                    return actionResponse("escalate", "accepted", "Сбой эскалирован", execution);
                });
    }

    public Mono<ScheduleFailureActionResponse> createIssue(Long executionId) {
        return jobExecutionRepository.findById(executionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Выполнение не найдено: " + executionId)))
                .map(execution -> {
                    log.info("Запрошено создание задачи по сбою расписания: executionId={}, jobId={}",
                            execution.getId(), execution.getScheduledJobId());
                    return actionResponse("create_issue", "accepted", "Черновик задачи зарегистрирован", execution);
                });
    }

    private Mono<ScheduleFailureDashboardResponse> buildDashboard(List<ScheduledJob> jobs,
                                                                  List<JobExecution> currentExecutions,
                                                                  List<JobExecution> baselineExecutions,
                                                                  List<JobExecution> runningExecutions,
                                                                  List<JobExecution> retryQueue,
                                                                  Window window,
                                                                  String status,
                                                                  String handler,
                                                                  String owner,
                                                                  String failureType,
                                                                  String query,
                                                                  int limit,
                                                                  int offset) {
        Map<Long, ScheduledJob> jobsById = jobsById(jobs);
        List<JobExecution> problemExecutions = problemExecutions(currentExecutions, runningExecutions, jobsById);
        List<FailedScheduledJobRow> allRows = problemRows(problemExecutions, jobsById, status, handler, owner, failureType, query);
        List<FailedScheduledJobRow> pageRows = allRows.stream().skip(offset).limit(limit).toList();
        JobExecution selectedExecution = pageRows.isEmpty()
                ? null
                : problemExecutions.stream()
                .filter(execution -> Objects.equals(execution.getId(), pageRows.get(0).executionId()))
                .findFirst()
                .orElse(null);

        if (selectedExecution == null) {
            return Mono.just(new ScheduleFailureDashboardResponse(
                    window.start(),
                    window.end(),
                    clock.instant(),
                    kpis(currentExecutions, baselineExecutions, runningExecutions, retryQueue, jobsById),
                    pageRows,
                    null,
                    new PageMeta(allRows.size(), limit, offset)
            ));
        }

        return buildDetail(selectedExecution, jobs, problemExecutions, window)
                .map(detail -> new ScheduleFailureDashboardResponse(
                        window.start(),
                        window.end(),
                        clock.instant(),
                        kpis(currentExecutions, baselineExecutions, runningExecutions, retryQueue, jobsById),
                        pageRows,
                        detail,
                        new PageMeta(allRows.size(), limit, offset)
                ));
    }

    private Mono<ScheduledJobFailureDetail> buildDetail(JobExecution selected,
                                                        List<ScheduledJob> jobs,
                                                        List<JobExecution> executions,
                                                        Window window) {
        Map<Long, ScheduledJob> jobsById = jobsById(jobs);
        ScheduledJob job = jobsById.get(selected.getScheduledJobId());
        String clusterId = clusterId(selected, job);
        List<JobExecution> related = executions.stream()
                .filter(execution -> Objects.equals(clusterId(execution, jobsById.get(execution.getScheduledJobId())), clusterId))
                .sorted(Comparator.comparing(this::executionTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        Instant firstSeen = related.stream().map(this::executionTime).filter(Objects::nonNull).min(Instant::compareTo).orElse(executionTime(selected));
        Instant lastSeen = related.stream().map(this::executionTime).filter(Objects::nonNull).max(Instant::compareTo).orElse(executionTime(selected));

        return attemptRepository.findAllByJobExecutionIdOrderByAttemptNumberAsc(selected.getId())
                .collectList()
                .map(attempts -> {
                    List<RetryHistoryItem> history = attempts.isEmpty()
                            ? List.of(fallbackHistory(selected))
                            : attempts.stream().map(this::retryHistoryItem).toList();
                    ScheduleFailureSignatureService.FailureMetadata metadata = metadata(selected, job);
                    return new ScheduledJobFailureDetail(
                            selected.getId(),
                            selected.getScheduledJobId(),
                            jobName(job, selected),
                            handlerClass(job, selected),
                            selected.getStatus(),
                            selected.getFailureType(),
                            lastError(selected),
                            selected.getErrorMessage(),
                            selected.getStackTrace(),
                            selected.getResultData(),
                            firstNonBlank(selected.getFailureClusterId(), metadata.failureClusterId()),
                            firstNonBlank(selected.getFailureSignature(), metadata.failureSignature()),
                            firstNonBlank(selected.getExternalService(), metadata.externalService()),
                            firstNonBlank(selected.getExternalEndpoint(), metadata.externalEndpoint()),
                            firstNonBlank(selected.getOwnerTeam(), metadata.ownerTeam()),
                            firstSeen,
                            lastSeen,
                            related.size(),
                            Math.max(0L, related.size() - 1L),
                            attempts(selected),
                            maxRetries(job),
                            retryExhausted(selected, job),
                            effectiveRetryState(selected),
                            job == null ? null : job.getTimeoutMs(),
                            selected.getNextRetryAt(),
                            selected.getRetryExhaustedAt(),
                            history,
                            related.stream().limit(10).map(execution -> relatedExecution(execution, jobsById.get(execution.getScheduledJobId()))).toList(),
                            availableActions(selected, job)
                    );
                });
    }

    private List<FailureKpi> kpis(List<JobExecution> currentExecutions,
                                  List<JobExecution> baselineExecutions,
                                  List<JobExecution> runningExecutions,
                                  List<JobExecution> retryQueue,
                                  Map<Long, ScheduledJob> jobsById) {
        List<FailureKpi> kpis = new ArrayList<>();
        kpis.add(kpi("failuresToday", "Сбои", countFailures(currentExecutions), countFailures(baselineExecutions), false,
                countFailures(currentExecutions) == 0 ? "success" : "critical", "Сбойные выполнения за выбранное окно"));
        kpis.add(kpi("retryQueueSize", "Очередь повторов", retryQueue.size(), 0, false,
                retryQueue.isEmpty() ? "success" : "warning", "Выполнения, ожидающие сохраненного повтора"));
        kpis.add(kpi("timeouts", "Таймауты", countTimeouts(currentExecutions), countTimeouts(baselineExecutions), false,
                countTimeouts(currentExecutions) == 0 ? "success" : "critical", "Выполнения, завершившиеся по таймауту"));
        kpis.add(kpi("cancelledJobs", "Отменено", countCancelled(currentExecutions), countCancelled(baselineExecutions), false,
                countCancelled(currentExecutions) == 0 ? "success" : "warning", "Отмененные выполнения"));
        long stuck = runningExecutions.stream().filter(execution -> stuck(execution, jobsById.get(execution.getScheduledJobId()))).count();
        kpis.add(kpi("stuckRunning", "Зависшие выполнения", stuck, 0, false,
                stuck == 0 ? "success" : "critical", "RUNNING-выполнения старше операционного порога"));
        long criticalHandlers = criticalHandlers(currentExecutions, runningExecutions, jobsById);
        kpis.add(kpi("criticalHandlers", "Критичные обработчики", criticalHandlers, 0, false,
                criticalHandlers == 0 ? "success" : "critical", "Обработчики с повторяющимися сбоями или зависшими запусками"));
        return kpis;
    }

    private FailureKpi kpi(String id,
                           String title,
                           double value,
                           double baseline,
                           boolean goodWhenHigher,
                           String severity,
                           String hint) {
        double delta = value - baseline;
        return new FailureKpi(
                id,
                title,
                value,
                "шт.",
                delta,
                direction(delta, goodWhenHigher),
                severity,
                value == 0.0 && baseline == 0.0 ? "no_data" : "ok",
                hint
        );
    }

    private List<JobExecution> problemExecutions(List<JobExecution> currentExecutions,
                                                 List<JobExecution> runningExecutions,
                                                 Map<Long, ScheduledJob> jobsById) {
        Map<Long, JobExecution> byId = new LinkedHashMap<>();
        currentExecutions.stream()
                .filter(execution -> problem(execution, jobsById.get(execution.getScheduledJobId())))
                .forEach(execution -> byId.put(execution.getId(), execution));
        runningExecutions.stream()
                .filter(execution -> stuck(execution, jobsById.get(execution.getScheduledJobId())))
                .forEach(execution -> byId.put(execution.getId(), execution));

        Map<Long, JobExecution> latestByJob = new HashMap<>();
        byId.values().forEach(execution -> {
            Long key = execution.getScheduledJobId() == null ? execution.getId() : execution.getScheduledJobId();
            JobExecution current = latestByJob.get(key);
            if (current == null || compareExecutionTime(execution, current) > 0) {
                latestByJob.put(key, execution);
            }
        });
        return latestByJob.values().stream()
                .sorted(Comparator
                        .comparing((JobExecution execution) -> severityRank(execution, jobsById.get(execution.getScheduledJobId())))
                        .thenComparing(this::executionTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private List<FailedScheduledJobRow> problemRows(List<JobExecution> executions,
                                                    Map<Long, ScheduledJob> jobsById,
                                                    String status,
                                                    String handler,
                                                    String owner,
                                                    String failureType,
                                                    String query) {
        return executions.stream()
                .map(execution -> row(execution, jobsById.get(execution.getScheduledJobId())))
                .filter(row -> matches(row, status, handler, owner, failureType, query))
                .toList();
    }

    private FailedScheduledJobRow row(JobExecution execution, ScheduledJob job) {
        return new FailedScheduledJobRow(
                execution.getId(),
                execution.getScheduledJobId(),
                jobName(job, execution),
                handlerClass(job, execution),
                execution.getStatus(),
                execution.getFailureType(),
                lastError(execution),
                attempts(execution),
                maxRetries(job),
                retryExhausted(execution, job),
                effectiveRetryState(execution),
                job == null ? null : job.getTimeoutMs(),
                execution.getNextRetryAt(),
                job == null ? null : job.getNextExecutionAt(),
                ownerTeam(execution, job),
                clusterId(execution, job),
                severity(execution, job),
                availableActions(execution, job)
        );
    }

    private List<FailureAction> availableActions(JobExecution execution, ScheduledJob job) {
        boolean running = JobStatus.RUNNING.equals(execution.getStatus());
        boolean queued = RetryState.QUEUED.equals(effectiveRetryState(execution));
        boolean canRetry = job != null && !running && !RetryState.RUNNING_RETRY.equals(effectiveRetryState(execution));
        boolean canCancel = running || queued;
        boolean timeout = timedOut(execution);
        return List.of(
                new FailureAction("retry_now", "Повторить сейчас", canRetry, canRetry ? null : "Выполнение уже запущено или задача не найдена"),
                new FailureAction("cancel", "Отменить", canCancel, canCancel ? null : "Выполнение не запущено и не ожидает повтора"),
                new FailureAction("increase_timeout", "Увеличить таймаут", job != null && timeout, timeout ? null : "Выполнение завершилось не таймаутом"),
                new FailureAction("escalate", "Эскалировать", true, null),
                new FailureAction("create_issue", "Создать задачу", true, null)
        );
    }

    private boolean matches(FailedScheduledJobRow row,
                            String status,
                            String handler,
                            String owner,
                            String failureType,
                            String query) {
        if (hasText(status) && (row.status() == null || !row.status().name().equalsIgnoreCase(status))) {
            return false;
        }
        if (hasText(handler) && !contains(row.handlerClass(), handler)) {
            return false;
        }
        if (hasText(owner) && !contains(row.ownerTeam(), owner)) {
            return false;
        }
        if (hasText(failureType) && !contains(row.failureType(), failureType)) {
            return false;
        }
        if (hasText(query)) {
            return contains(row.jobName(), query)
                    || contains(row.handlerClass(), query)
                    || contains(row.lastError(), query)
                    || contains(row.ownerTeam(), query);
        }
        return true;
    }

    private long criticalHandlers(List<JobExecution> currentExecutions,
                                  List<JobExecution> runningExecutions,
                                  Map<Long, ScheduledJob> jobsById) {
        Map<String, Long> scoreByHandler = new HashMap<>();
        currentExecutions.stream()
                .filter(execution -> failed(execution) || timedOut(execution) || RetryState.EXHAUSTED.equals(effectiveRetryState(execution)))
                .forEach(execution -> scoreByHandler.merge(handlerClass(jobsById.get(execution.getScheduledJobId()), execution), 1L, Long::sum));
        runningExecutions.stream()
                .filter(execution -> stuck(execution, jobsById.get(execution.getScheduledJobId())))
                .forEach(execution -> scoreByHandler.merge(handlerClass(jobsById.get(execution.getScheduledJobId()), execution), 3L, Long::sum));
        return scoreByHandler.values().stream().filter(score -> score >= 3L).count();
    }

    private long countFailures(List<JobExecution> executions) {
        return executions.stream().filter(this::failed).count();
    }

    private long countTimeouts(List<JobExecution> executions) {
        return executions.stream().filter(this::timedOut).count();
    }

    private long countCancelled(List<JobExecution> executions) {
        return executions.stream().filter(execution -> JobStatus.CANCELLED.equals(execution.getStatus())).count();
    }

    private boolean problem(JobExecution execution, ScheduledJob job) {
        return failed(execution)
                || timedOut(execution)
                || JobStatus.CANCELLED.equals(execution.getStatus())
                || RetryState.QUEUED.equals(effectiveRetryState(execution))
                || RetryState.EXHAUSTED.equals(effectiveRetryState(execution))
                || stuck(execution, job);
    }

    private boolean failed(JobExecution execution) {
        return JobStatus.FAILED.equals(execution.getStatus());
    }

    private boolean timedOut(JobExecution execution) {
        return Boolean.TRUE.equals(execution.getTimedOut())
                || "TIMEOUT".equalsIgnoreCase(execution.getFailureType())
                || "TimeoutError".equalsIgnoreCase(execution.getFailureType());
    }

    private boolean stuck(JobExecution execution, ScheduledJob job) {
        if (!JobStatus.RUNNING.equals(execution.getStatus()) || execution.getStartedAt() == null) {
            return false;
        }
        long thresholdMs = job != null && job.getTimeoutMs() != null
                ? Math.max(60_000L, Math.round(job.getTimeoutMs() * 1.5))
                : Math.max(60_000L, ScheduleDefaults.DEFAULT_TIMEOUT_MS * 2L);
        return execution.getStartedAt().plusMillis(thresholdMs).isBefore(clock.instant());
    }

    private String severity(JobExecution execution, ScheduledJob job) {
        if (stuck(execution, job) || retryExhausted(execution, job)) {
            return "critical";
        }
        if (timedOut(execution) || RetryState.QUEUED.equals(effectiveRetryState(execution))) {
            return "warning";
        }
        if (JobStatus.CANCELLED.equals(execution.getStatus())) {
            return "neutral";
        }
        return failed(execution) ? "warning" : "neutral";
    }

    private int severityRank(JobExecution execution, ScheduledJob job) {
        return switch (severity(execution, job)) {
            case "critical" -> 0;
            case "warning" -> 1;
            default -> 2;
        };
    }

    private RetryHistoryItem retryHistoryItem(JobExecutionAttempt attempt) {
        return new RetryHistoryItem(
                attempt.getAttemptNumber(),
                attempt.getStatus(),
                attempt.getStartedAt(),
                attempt.getFinishedAt(),
                attempt.getDurationMs(),
                attempt.getErrorMessage(),
                attempt.getFailureType(),
                attempt.getTimedOut()
        );
    }

    private RetryHistoryItem fallbackHistory(JobExecution execution) {
        return new RetryHistoryItem(
                attempts(execution),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getDurationMs(),
                execution.getErrorMessage(),
                execution.getFailureType(),
                execution.getTimedOut()
        );
    }

    private RelatedExecution relatedExecution(JobExecution execution, ScheduledJob job) {
        return new RelatedExecution(
                execution.getId(),
                execution.getScheduledJobId(),
                jobName(job, execution),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFailureType(),
                execution.getErrorMessage()
        );
    }

    private ScheduleFailureActionResponse actionResponse(String action, String status, String message, JobExecution execution) {
        log.info("Действие по сбою расписания выполнено: action={}, status={}, executionId={}, jobId={}",
                action, status, execution.getId(), execution.getScheduledJobId());
        return new ScheduleFailureActionResponse(
                action,
                status,
                message,
                execution.getId(),
                execution.getScheduledJobId(),
                clock.instant()
        );
    }

    private ScheduleFailureSignatureService.FailureMetadata metadata(JobExecution execution, ScheduledJob job) {
        return signatureService.metadata(
                job,
                handlerClass(job, execution),
                execution.getFailureType(),
                execution.getErrorMessage(),
                execution.getResultData(),
                null
        );
    }

    private String clusterId(JobExecution execution, ScheduledJob job) {
        return firstNonBlank(execution.getFailureClusterId(), metadata(execution, job).failureClusterId());
    }

    private boolean retryExhausted(JobExecution execution, ScheduledJob job) {
        return RetryState.EXHAUSTED.equals(effectiveRetryState(execution))
                || (failed(execution) && attempts(execution) >= maxAttempts(job));
    }

    private long attempts(JobExecution execution) {
        return execution.getRetryAttempts() == null ? 1L : Math.max(1L, execution.getRetryAttempts());
    }

    private Long maxRetries(ScheduledJob job) {
        return job == null ? null : (job.getMaxRetries() == null ? ScheduleDefaults.DEFAULT_MAX_RETRIES : Math.max(0L, job.getMaxRetries()));
    }

    private long maxAttempts(ScheduledJob job) {
        Long retries = maxRetries(job);
        return retries == null ? ScheduleDefaults.DEFAULT_MAX_RETRIES + 1L : retries + 1L;
    }

    private RetryState effectiveRetryState(JobExecution execution) {
        return execution.getRetryState() == null ? RetryState.NONE : execution.getRetryState();
    }

    private String jobName(ScheduledJob job, JobExecution execution) {
        if (job != null && job.getName() != null && !job.getName().isBlank()) {
            return job.getName();
        }
        return "задача-" + execution.getScheduledJobId();
    }

    private String handlerClass(ScheduledJob job, JobExecution execution) {
        return firstNonBlank(execution.getHandlerClass(), job == null ? null : job.getHandlerClass(), "неизвестно");
    }

    private String ownerTeam(JobExecution execution, ScheduledJob job) {
        return firstNonBlank(execution.getOwnerTeam(), metadata(execution, job).ownerTeam(), "команда платформы");
    }

    private String lastError(JobExecution execution) {
        return firstNonBlank(execution.getErrorMessage(), execution.getFailureType(), "Описание ошибки отсутствует");
    }

    private Instant executionTime(JobExecution execution) {
        return execution.getStartedAt() != null ? execution.getStartedAt() : execution.getScheduledAt();
    }

    private int compareExecutionTime(JobExecution left, JobExecution right) {
        Instant leftTime = executionTime(left);
        Instant rightTime = executionTime(right);
        if (leftTime == null && rightTime == null) {
            return 0;
        }
        if (leftTime == null) {
            return -1;
        }
        if (rightTime == null) {
            return 1;
        }
        return leftTime.compareTo(rightTime);
    }

    private Map<Long, ScheduledJob> jobsById(List<ScheduledJob> jobs) {
        return jobs.stream()
                .filter(job -> job.getId() != null)
                .collect(Collectors.toMap(ScheduledJob::getId, Function.identity(), (left, right) -> left));
    }

    private List<JobExecution> ensureIncluded(List<JobExecution> executions, JobExecution selected) {
        if (executions.stream().anyMatch(execution -> Objects.equals(execution.getId(), selected.getId()))) {
            return executions;
        }
        List<JobExecution> merged = new ArrayList<>(executions);
        merged.add(selected);
        return merged;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean contains(String value, String query) {
        return value != null && query != null
                && value.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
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

    private String direction(double delta, boolean goodWhenHigher) {
        if (Math.abs(delta) < 0.0001) {
            return "flat";
        }
        boolean improved = goodWhenHigher ? delta > 0 : delta < 0;
        return improved ? "improved" : "degraded";
    }

    private Window resolveWindow(String window, Instant from, Instant to) {
        Instant now = clock.instant();
        if ((from == null) != (to == null)) {
            throw new IllegalArgumentException("Для пользовательского периода нужны оба параметра: from и to");
        }
        if (from != null && !from.isBefore(to)) {
            throw new IllegalArgumentException("Параметр from должен быть раньше to");
        }
        if (from != null) {
            return new Window(from, to, Duration.between(from, to));
        }
        Duration duration = parseWindow(window);
        return new Window(now.minus(duration), now, duration);
    }

    private Duration parseWindow(String window) {
        if (window == null || window.isBlank()) {
            return Duration.ofHours(24);
        }
        String normalized = window.trim().toLowerCase(Locale.ROOT);
        try {
            if (normalized.endsWith("h")) {
                long hours = Long.parseLong(normalized.substring(0, normalized.length() - 1));
                if (hours < 1 || hours > 720L) {
                    throw new IllegalArgumentException("window hours must be between 1 and 720");
                }
                return Duration.ofHours(hours);
            }
            if (normalized.endsWith("d")) {
                long days = Long.parseLong(normalized.substring(0, normalized.length() - 1));
                if (days < 1 || days > 90L) {
                    throw new IllegalArgumentException("window days must be between 1 and 90");
                }
                return Duration.ofDays(days);
            }
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException("window must contain a number and suffix h or d");
        }
        throw new IllegalArgumentException("window must use suffix h or d, for example 24h or 7d");
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private record Window(Instant start, Instant end, Duration duration) {}
}
