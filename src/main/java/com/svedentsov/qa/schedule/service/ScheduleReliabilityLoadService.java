package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.DashboardKpi;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.DurationTrendPoint;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.HandlerBottleneck;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.LoadForecastPoint;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.OptimizationRecommendation;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.RetryDistributionBucket;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.RunsOverTimePoint;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.ScheduleConflict;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.ScheduleRow;
import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse.UnstableSchedule;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduleResourcePool;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.entity.ScheduledJobResourceRequirement;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ScheduleReliabilityLoadService {

    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 50;
    private static final int MAX_EXPECTED_RUNS_PER_JOB = 1_000;

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final ScheduleCalculationService calculationService;
    private final ScheduleResourceService resourceService;
    private final Clock clock;

    @Autowired
    public ScheduleReliabilityLoadService(ScheduledJobRepository scheduledJobRepository,
                                          JobExecutionRepository jobExecutionRepository,
                                          ScheduleCalculationService calculationService,
                                          ScheduleResourceService resourceService,
                                          Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.calculationService = calculationService;
        this.resourceService = resourceService;
        this.clock = clock;
    }

    ScheduleReliabilityLoadService(ScheduledJobRepository scheduledJobRepository,
                                   JobExecutionRepository jobExecutionRepository,
                                   ScheduleCalculationService calculationService,
                                   Clock clock) {
        this(scheduledJobRepository, jobExecutionRepository, calculationService, null, clock);
    }

    public Mono<ScheduleReliabilityLoadDashboardResponse> getDashboard(String window,
                                                                       Instant from,
                                                                       Instant to,
                                                                       int requestedLimit) {
        return Mono.defer(() -> {
            Window resolvedWindow = resolveWindow(window, from, to);
            Window baselineWindow = new Window(
                    resolvedWindow.start().minus(resolvedWindow.duration()),
                    resolvedWindow.start(),
                    resolvedWindow.duration()
            );
            int limit = normalizeLimit(requestedLimit);

            Mono<List<ScheduledJob>> jobs = scheduledJobRepository.findAll().collectList();
            Mono<List<JobExecution>> currentExecutions = jobExecutionRepository
                    .findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(resolvedWindow.start(), resolvedWindow.end())
                    .collectList();
            Mono<List<JobExecution>> baselineExecutions = jobExecutionRepository
                    .findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(baselineWindow.start(), baselineWindow.end())
                    .collectList();
            Mono<List<JobExecution>> runningExecutions = jobExecutionRepository.findAllByStatus(JobStatus.RUNNING).collectList();
            Mono<ScheduleResourceService.ResourceSnapshot> resourceSnapshot = resourceService == null
                    ? Mono.just(ScheduleResourceService.defaultSnapshot())
                    : resourceService.loadSnapshot().onErrorReturn(ScheduleResourceService.defaultSnapshot());

            return Mono.zip(jobs, currentExecutions, baselineExecutions, runningExecutions, resourceSnapshot)
                    .map(tuple -> buildDashboard(
                            tuple.getT1(),
                            tuple.getT2(),
                            tuple.getT3(),
                            tuple.getT4(),
                            tuple.getT5(),
                            resolvedWindow,
                            baselineWindow,
                            limit
                    ));
        });
    }

    private ScheduleReliabilityLoadDashboardResponse buildDashboard(List<ScheduledJob> jobs,
                                                                    List<JobExecution> currentExecutions,
                                                                    List<JobExecution> baselineExecutions,
                                                                    List<JobExecution> runningExecutions,
                                                                    ScheduleResourceService.ResourceSnapshot resourceSnapshot,
                                                                    Window window,
                                                                    Window baselineWindow,
                                                                    int limit) {
        Instant generatedAt = clock.instant();
        Duration bucketSize = bucketSize(window.duration());
        List<Instant> buckets = buckets(window.start(), window.end(), bucketSize);
        Map<Long, ScheduledJob> jobsById = jobs.stream()
                .filter(job -> job.getId() != null)
                .collect(Collectors.toMap(ScheduledJob::getId, Function.identity(), (left, right) -> left));

        List<ScheduledOccurrence> expectedRuns = expectedRuns(jobs, window.start(), window.end(), MAX_EXPECTED_RUNS_PER_JOB);
        List<ScheduledOccurrence> baselineExpectedRuns = expectedRuns(jobs, baselineWindow.start(), baselineWindow.end(), MAX_EXPECTED_RUNS_PER_JOB);
        Map<Instant, Long> missedByBucket = missedByBucket(expectedRuns, currentExecutions, window.start(), window.end(), bucketSize);
        long missedRuns = missedByBucket.values().stream().mapToLong(Long::longValue).sum();
        long baselineMissedRuns = missedRuns(baselineExpectedRuns, baselineExecutions, baselineWindow, bucketSize);

        Metrics currentMetrics = metrics(currentExecutions, missedRuns);
        Metrics baselineMetrics = metrics(baselineExecutions, baselineMissedRuns);
        Map<Long, Double> p95ByJob = p95ByJob(currentExecutions);

        List<ScheduleConflict> conflicts = scheduleConflicts(jobs, p95ByJob, generatedAt, window.duration(), limit, resourceSnapshot);

        return new ScheduleReliabilityLoadDashboardResponse(
                window.start(),
                window.end(),
                generatedAt,
                kpis(currentMetrics, baselineMetrics),
                runsOverTime(currentExecutions, buckets, missedByBucket, window, bucketSize),
                durationTrend(currentExecutions, buckets, window, bucketSize),
                retryDistribution(currentExecutions),
                loadForecast(jobs, currentExecutions, window, bucketSize),
                unstableSchedules(jobsById, currentExecutions, expectedRuns, p95ByJob, limit),
                handlerBottlenecks(jobsById, currentExecutions, runningExecutions, window, limit),
                conflicts,
                recommendations(jobsById, currentMetrics, currentExecutions, conflicts),
                scheduleRows(jobs, currentExecutions, expectedRuns, buckets, window, bucketSize)
        );
    }

    private List<DashboardKpi> kpis(Metrics current, Metrics baseline) {
        List<DashboardKpi> kpis = new ArrayList<>();
        kpis.add(kpi("successRate", "Успешность", current.successRate(), "%", baseline.successRate(), true,
                severityBelow(current.successRate(), 98.0, 95.0),
                "Доля успешных запусков с учетом пропущенных расписаний", 98.0, 95.0));
        kpis.add(kpi("failedRuns", "Неудачные запуски", (double) current.failedRuns(), "runs",
                (double) baseline.failedRuns(), false, current.failedRuns() == 0 ? "success" : "warning",
                "Фактические сбои и отмененные выполнения", 1.0, 10.0));
        kpis.add(kpi("averageDuration", "Средняя длительность", current.averageDurationMs(), "ms",
                baseline.averageDurationMs(), false, "neutral",
                "Средняя длительность завершенных запусков", null, null));
        kpis.add(kpi("p95Duration", "p95 длительность", current.p95DurationMs(), "ms",
                baseline.p95DurationMs(), false, "neutral",
                "95-й перцентиль длительности запусков", null, null));
        kpis.add(kpi("retryRate", "Доля повторных попыток", current.retryRate(), "%", baseline.retryRate(), false,
                severityAbove(current.retryRate(), 5.0, 15.0),
                "Процент запусков с двумя и более попытками", 5.0, 15.0));
        kpis.add(kpi("timeoutRate", "Таймауты", current.timeoutRate(), "%", baseline.timeoutRate(), false,
                severityAbove(current.timeoutRate(), 1.0, 5.0),
                "Процент запусков, завершившихся таймаутом", 1.0, 5.0));
        kpis.add(kpi("queueDelay", "Задержка в очереди", current.averageQueueDelayMs(), "ms",
                baseline.averageQueueDelayMs(), false, severityAbove(current.averageQueueDelayMs(), 30_000.0, 120_000.0),
                "Среднее время между плановым и фактическим стартом", 30_000.0, 120_000.0));
        kpis.add(kpi("missedRuns", "Пропущенные запуски", (double) current.missedRuns(), "runs",
                (double) baseline.missedRuns(), false, current.missedRuns() == 0 ? "success" : "warning",
                "Ожидаемые запуски, для которых не найдено выполнение", 1.0, 5.0));
        kpis.add(kpi("runCost", "Стоимость запусков", current.cost(), "currency", baseline.cost(), false,
                current.cost() == null ? "neutral" : "success",
                "Суммарная стоимость из телеметрии выполнения обработчиков", null, null));
        return kpis;
    }

    private DashboardKpi kpi(String id,
                             String title,
                             Double value,
                             String unit,
                             Double baseline,
                             boolean goodWhenHigher,
                             String severity,
                             String hint,
                             Double thresholdWarning,
                             Double thresholdCritical) {
        Double delta = value == null || baseline == null ? null : value - baseline;
        return new DashboardKpi(
                id,
                title,
                value,
                unit,
                delta,
                direction(delta, goodWhenHigher),
                severity,
                value == null ? "no_data" : "ok",
                hint,
                thresholdWarning,
                thresholdCritical
        );
    }

    private List<RunsOverTimePoint> runsOverTime(List<JobExecution> executions,
                                                 List<Instant> buckets,
                                                 Map<Instant, Long> missedByBucket,
                                                 Window window,
                                                 Duration bucketSize) {
        Map<Instant, List<JobExecution>> byBucket = executions.stream()
                .collect(Collectors.groupingBy(execution -> bucketOf(executionTime(execution), window.start(), bucketSize)));

        return buckets.stream()
                .map(bucket -> {
                    List<JobExecution> bucketExecutions = byBucket.getOrDefault(bucket, List.of());
                    long successful = bucketExecutions.stream().filter(this::successful).count();
                    long failed = bucketExecutions.stream().filter(this::failed).count();
                    long missed = missedByBucket.getOrDefault(bucket, 0L);
                    return new RunsOverTimePoint(bucket, successful, failed, missed);
                })
                .toList();
    }

    private List<DurationTrendPoint> durationTrend(List<JobExecution> executions,
                                                   List<Instant> buckets,
                                                   Window window,
                                                   Duration bucketSize) {
        Map<Instant, List<Long>> durationsByBucket = executions.stream()
                .filter(execution -> execution.getDurationMs() != null)
                .collect(Collectors.groupingBy(
                        execution -> bucketOf(executionTime(execution), window.start(), bucketSize),
                        Collectors.mapping(JobExecution::getDurationMs, Collectors.toList())
                ));

        return buckets.stream()
                .map(bucket -> {
                    List<Long> durations = durationsByBucket.getOrDefault(bucket, List.of());
                    return new DurationTrendPoint(bucket, average(durations), percentile(durations, 0.95));
                })
                .toList();
    }

    private List<RetryDistributionBucket> retryDistribution(List<JobExecution> executions) {
        long total = executions.size();
        long one = executions.stream().filter(execution -> attempts(execution) == 1).count();
        long two = executions.stream().filter(execution -> attempts(execution) == 2).count();
        long three = executions.stream().filter(execution -> attempts(execution) == 3).count();
        long fourPlus = executions.stream().filter(execution -> attempts(execution) >= 4).count();

        return List.of(
                retryBucket("1 попытка", one, total),
                retryBucket("2 попытки", two, total),
                retryBucket("3 попытки", three, total),
                retryBucket("4+ попытки", fourPlus, total)
        );
    }

    private RetryDistributionBucket retryBucket(String label, long count, long total) {
        return new RetryDistributionBucket(label, count, percent(count, total));
    }

    private List<LoadForecastPoint> loadForecast(List<ScheduledJob> jobs,
                                                 List<JobExecution> executions,
                                                 Window window,
                                                 Duration bucketSize) {
        Map<Instant, Long> actualByBucket = countExecutionsByBucket(executions, window.start(), window.end(), bucketSize);
        Instant forecastStart = window.end();
        Instant forecastEnd = window.end().plus(window.duration());
        List<Instant> pastBuckets = buckets(window.start(), window.end(), bucketSize);
        List<Instant> forecastBuckets = buckets(forecastStart, forecastEnd, bucketSize);
        Map<Instant, Long> forecastByBucket = countOccurrencesByBucket(
                expectedRuns(jobs, forecastStart, forecastEnd, MAX_EXPECTED_RUNS_PER_JOB),
                forecastStart,
                forecastEnd,
                bucketSize
        );

        List<LoadForecastPoint> points = new ArrayList<>();
        pastBuckets.forEach(bucket -> points.add(new LoadForecastPoint(bucket, actualByBucket.getOrDefault(bucket, 0L), null)));
        forecastBuckets.forEach(bucket -> points.add(new LoadForecastPoint(bucket, null, forecastByBucket.getOrDefault(bucket, 0L))));
        return points;
    }

    private List<UnstableSchedule> unstableSchedules(Map<Long, ScheduledJob> jobsById,
                                                     List<JobExecution> executions,
                                                     List<ScheduledOccurrence> expectedRuns,
                                                     Map<Long, Double> p95ByJob,
                                                     int limit) {
        Map<Long, List<JobExecution>> executionsByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .collect(Collectors.groupingBy(JobExecution::getScheduledJobId));
        Map<Long, Long> missedByJob = missedByJob(expectedRuns, executions);

        return jobsById.values().stream()
                .map(job -> {
                    List<JobExecution> jobExecutions = executionsByJob.getOrDefault(job.getId(), List.of());
                    long actual = jobExecutions.size();
                    long missed = missedByJob.getOrDefault(job.getId(), 0L);
                    long failed = jobExecutions.stream().filter(this::failed).count() + missed;
                    long total = actual + missed;
                    long successful = jobExecutions.stream().filter(this::successful).count();
                    return new UnstableSchedule(
                            job.getId(),
                            job.getName(),
                            job.getHandlerClass(),
                            total == 0 ? null : percent(successful, total),
                            failed,
                            total,
                            p95ByJob.get(job.getId())
                    );
                })
                .filter(row -> row.totalRuns() > 0)
                .sorted(Comparator
                        .comparing((UnstableSchedule row) -> Optional.ofNullable(row.reliability()).orElse(101.0))
                        .thenComparing(UnstableSchedule::failedRuns, Comparator.reverseOrder()))
                .limit(limit)
                .toList();
    }

    private List<HandlerBottleneck> handlerBottlenecks(Map<Long, ScheduledJob> jobsById,
                                                       List<JobExecution> executions,
                                                       List<JobExecution> runningExecutions,
                                                       Window window,
                                                       int limit) {
        Map<String, List<JobExecution>> executionsByHandler = executions.stream()
                .collect(Collectors.groupingBy(execution -> handlerClass(execution, jobsById)));
        Map<String, Long> activeByHandler = runningExecutions.stream()
                .collect(Collectors.groupingBy(execution -> handlerClass(execution, jobsById), Collectors.counting()));
        long windowMs = Math.max(1L, window.duration().toMillis());

        return executionsByHandler.entrySet().stream()
                .map(entry -> {
                    List<JobExecution> handlerExecutions = entry.getValue();
                    long totalDuration = handlerExecutions.stream()
                            .map(JobExecution::getDurationMs)
                            .filter(Objects::nonNull)
                            .mapToLong(Long::longValue)
                            .sum();
                    long failed = handlerExecutions.stream().filter(this::failed).count();
                    return new HandlerBottleneck(
                            entry.getKey(),
                            (totalDuration * 100.0) / windowMs,
                            handlerExecutions.size(),
                            failed,
                            percentile(handlerExecutions.stream()
                                    .map(JobExecution::getDurationMs)
                                    .filter(Objects::nonNull)
                                    .toList(), 0.95),
                            activeByHandler.getOrDefault(entry.getKey(), 0L),
                            true
                    );
                })
                .sorted(Comparator
                        .comparing((HandlerBottleneck item) -> Optional.ofNullable(item.utilization()).orElse(0.0))
                        .reversed()
                        .thenComparing(item -> Optional.ofNullable(item.p95DurationMs()).orElse(0.0), Comparator.reverseOrder()))
                .limit(limit)
                .toList();
    }

    private List<ScheduleConflict> scheduleConflicts(List<ScheduledJob> jobs,
                                                     Map<Long, Double> p95ByJob,
                                                     Instant now,
                                                     Duration dashboardWindow,
                                                     int limit,
                                                     ScheduleResourceService.ResourceSnapshot resourceSnapshot) {
        List<ScheduleConflict> conflicts = new ArrayList<>();
        conflicts.addAll(handlerScheduleConflicts(jobs, p95ByJob, now, dashboardWindow, limit));
        conflicts.addAll(resourceScheduleConflicts(jobs, p95ByJob, now, dashboardWindow, resourceSnapshot, limit));

        return conflicts.stream()
                .sorted(Comparator
                        .comparing(ScheduleConflict::conflictAt)
                        .thenComparing(conflict -> Optional.ofNullable(conflict.conflictType()).orElse("")))
                .limit(limit)
                .toList();
    }

    private List<ScheduleConflict> handlerScheduleConflicts(List<ScheduledJob> jobs,
                                                            Map<Long, Double> p95ByJob,
                                                            Instant now,
                                                            Duration dashboardWindow,
                                                            int limit) {
        Duration horizon = dashboardWindow.compareTo(Duration.ofHours(24)) > 0 ? Duration.ofHours(24) : dashboardWindow;
        Instant start = now;
        Instant end = now.plus(horizon);
        Duration conflictBucket = Duration.ofMinutes(5);
        Map<String, List<ScheduledOccurrence>> byHandlerAndBucket = expectedRuns(jobs, start, end, 20).stream()
                .collect(Collectors.groupingBy(run -> run.handlerClass() + "|" + bucketOf(run.scheduledAt(), start, conflictBucket)));

        return byHandlerAndBucket.values().stream()
                .filter(group -> group.size() > 1)
                .map(group -> {
                    ScheduledOccurrence first = group.get(0);
                    List<Long> ids = group.stream().map(ScheduledOccurrence::jobId).filter(Objects::nonNull).distinct().toList();
                    List<String> names = group.stream().map(ScheduledOccurrence::jobName).distinct().toList();
                    double estimatedLoad = group.stream()
                            .map(ScheduledOccurrence::jobId)
                            .map(p95ByJob::get)
                            .filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue)
                            .sum();
                    return new ScheduleConflict(
                            bucketOf(first.scheduledAt(), start, conflictBucket),
                            first.handlerClass(),
                            ids,
                            names,
                            "Несколько включенных расписаний используют один обработчик в пятиминутном окне",
                            estimatedLoad == 0.0 ? null : estimatedLoad,
                            List.of(),
                            "HANDLER_OVERLAP",
                            "Разнесите старты одного обработчика или выделите отдельный обработчик для тяжелого расписания."
                    );
                })
                .sorted(Comparator.comparing(ScheduleConflict::conflictAt))
                .limit(limit)
                .toList();
    }

    private List<ScheduleConflict> resourceScheduleConflicts(List<ScheduledJob> jobs,
                                                             Map<Long, Double> p95ByJob,
                                                             Instant now,
                                                             Duration dashboardWindow,
                                                             ScheduleResourceService.ResourceSnapshot resourceSnapshot,
                                                             int limit) {
        ScheduleResourceService.ResourceSnapshot snapshot = resourceSnapshot == null
                ? ScheduleResourceService.defaultSnapshot()
                : resourceSnapshot;
        Duration horizon = dashboardWindow.compareTo(Duration.ofHours(24)) > 0 ? Duration.ofHours(24) : dashboardWindow;
        Instant start = now;
        Instant end = now.plus(horizon);
        Duration bucketSize = Duration.ofMinutes(15);
        Map<ResourceBucketKey, List<ResourceRun>> byResourceBucket = new LinkedHashMap<>();

        expectedRuns(jobs, start, end, 20).forEach(run -> {
            if (run.jobId() == null || run.scheduledAt() == null) {
                return;
            }
            long estimatedDurationMs = estimatedDurationMs(run.jobId(), p95ByJob);
            Instant runEnd = run.scheduledAt().plusMillis(estimatedDurationMs);
            Instant cursor = bucketOf(run.scheduledAt(), start, bucketSize);
            List<ResourceRequirement> requirements = resourceRequirements(run.jobId(), snapshot);
            while (cursor.isBefore(end) && cursor.isBefore(runEnd)) {
                Instant bucket = cursor;
                requirements.forEach(requirement -> byResourceBucket
                        .computeIfAbsent(new ResourceBucketKey(requirement.resourceCode(), bucket), ignored -> new ArrayList<>())
                        .add(new ResourceRun(run, requirement)));
                cursor = cursor.plus(bucketSize);
            }
        });

        return byResourceBucket.entrySet().stream()
                .map(entry -> resourceConflict(entry.getKey(), entry.getValue(), snapshot))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(ScheduleConflict::conflictAt))
                .limit(limit)
                .toList();
    }

    private ScheduleConflict resourceConflict(ResourceBucketKey key,
                                              List<ResourceRun> runs,
                                              ScheduleResourceService.ResourceSnapshot snapshot) {
        if (runs == null || runs.isEmpty()) {
            return null;
        }
        ScheduleResourcePool pool = snapshot.pool(key.resourceCode());
        int capacity = Math.max(1, pool.getCapacityUnits() == null ? 1 : pool.getCapacityUnits());
        int usedUnits = runs.stream().mapToInt(run -> run.requirement().requiredUnits()).sum();
        long activeSchedules = runs.stream().map(run -> run.occurrence().jobId()).distinct().count();
        boolean exclusiveContention = runs.stream().anyMatch(run -> run.requirement().exclusive()) && activeSchedules > 1;
        double utilization = (usedUnits * 100.0) / capacity;
        double warningThreshold = pool.getWarningThresholdPercent() == null ? 75.0 : pool.getWarningThresholdPercent();
        double criticalThreshold = pool.getCriticalThresholdPercent() == null ? 100.0 : pool.getCriticalThresholdPercent();

        if (!exclusiveContention && utilization < warningThreshold) {
            return null;
        }

        String conflictType = exclusiveContention
                ? "RESOURCE_EXCLUSIVE"
                : utilization >= criticalThreshold ? "RESOURCE_CAPACITY" : "RESOURCE_SATURATION";
        String reason = switch (conflictType) {
            case "RESOURCE_EXCLUSIVE" -> "Эксклюзивный ресурс занят несколькими расписаниями: " + pool.getName();
            case "RESOURCE_CAPACITY" -> "Превышена емкость ресурса: " + pool.getName();
            default -> "Ресурс близок к насыщению: " + pool.getName();
        };
        String recommendation = switch (conflictType) {
            case "RESOURCE_EXCLUSIVE" -> "Разнесите расписания, которым нужен эксклюзивный ресурс.";
            case "RESOURCE_CAPACITY" -> "Разнесите запуски или увеличьте емкость ресурса.";
            default -> "Наблюдайте за ресурсом и сместите старты при росте очереди.";
        };
        List<Long> ids = runs.stream()
                .map(run -> run.occurrence().jobId())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<String> names = runs.stream()
                .map(run -> run.occurrence().jobName())
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        return new ScheduleConflict(
                key.bucketStart(),
                null,
                ids,
                names,
                reason,
                round(utilization),
                List.of(key.resourceCode()),
                conflictType,
                recommendation
        );
    }

    private long estimatedDurationMs(Long jobId, Map<Long, Double> p95ByJob) {
        Double p95 = jobId == null ? null : p95ByJob.get(jobId);
        if (p95 == null || p95 <= 0) {
            return 60_000L;
        }
        return Math.max(60_000L, Math.round(p95));
    }

    private List<ResourceRequirement> resourceRequirements(Long jobId,
                                                           ScheduleResourceService.ResourceSnapshot snapshot) {
        if (jobId == null) {
            return List.of();
        }
        List<ScheduledJobResourceRequirement> requirements = snapshot.requirementsByJobId()
                .getOrDefault(jobId, List.of());
        if (requirements.isEmpty()) {
            return List.of(new ResourceRequirement(ScheduleResourceService.DEFAULT_WORKER_POOL_CODE, 1, false));
        }
        return requirements.stream()
                .map(requirement -> new ResourceRequirement(
                        normalizeResourceCode(requirement.getResourceCode()),
                        Math.max(1, requirement.getRequiredUnits() == null ? 1 : requirement.getRequiredUnits()),
                        "EXCLUSIVE".equalsIgnoreCase(requirement.getUsageMode())
                ))
                .filter(requirement -> requirement.resourceCode() != null)
                .toList();
    }

    private String normalizeResourceCode(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private List<OptimizationRecommendation> recommendations(Map<Long, ScheduledJob> jobsById,
                                                              Metrics metrics,
                                                              List<JobExecution> executions,
                                                              List<ScheduleConflict> conflicts) {
        Map<String, OptimizationRecommendation> recommendations = new LinkedHashMap<>();
        Map<Long, List<JobExecution>> executionsByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .collect(Collectors.groupingBy(JobExecution::getScheduledJobId));

        executionsByJob.forEach((jobId, jobExecutions) -> {
            ScheduledJob job = jobsById.get(jobId);
            if (job == null || jobExecutions.isEmpty()) {
                return;
            }
            long failed = jobExecutions.stream().filter(this::failed).count();
            double reliability = percent(jobExecutions.stream().filter(this::successful).count(), jobExecutions.size());
            if (reliability < 95.0) {
                String severity = reliability < 80.0 ? "critical" : "warning";
                putRecommendation(recommendations, new OptimizationRecommendation(
                        "schedule-reliability-" + jobId,
                        severity,
                        "Повысить надежность расписания",
                        "Расписание " + job.getName() + " имеет надежность ниже целевого порога.",
                        "надежность=" + round(reliability) + "%, сбоев=" + failed,
                        "расписание",
                        String.valueOf(jobId),
                        "Проверьте последние сбои и скорректируйте логику обработчика, политику повторных попыток или интервал расписания.",
                        "Снижение числа инцидентов и ручных перезапусков",
                        "medium",
                        List.of(jobId)
                ));
            }

            Double p95 = percentile(jobExecutions.stream()
                    .map(JobExecution::getDurationMs)
                    .filter(Objects::nonNull)
                    .toList(), 0.95);
            if (p95 != null && job.getTimeoutMs() != null && p95 >= job.getTimeoutMs() * 0.8) {
                putRecommendation(recommendations, new OptimizationRecommendation(
                        "schedule-timeout-margin-" + jobId,
                        "warning",
                        "Увеличить запас таймаута или оптимизировать обработчик",
                        "Расписание " + job.getName() + " имеет p95 длительность близко к таймауту.",
                        "p95=" + round(p95) + " мс, таймаут=" + job.getTimeoutMs() + " мс",
                        "расписание",
                        String.valueOf(jobId),
                        "Снизьте задержку обработчика, увеличьте интервал между запусками или настройте таймаут после проверки идемпотентности.",
                        "Меньше таймаутов и повторов в пиковые окна",
                        "low",
                        List.of(jobId)
                ));
            }
        });

        if (metrics.retryRate() != null && metrics.retryRate() > 5.0) {
            putRecommendation(recommendations, new OptimizationRecommendation(
                    "global-retry-rate",
                    metrics.retryRate() > 15.0 ? "critical" : "warning",
                    "Проверить нагрузку повторных попыток",
                    "Доля повторных попыток повышена по всем выполнениям расписаний.",
                    "доляПовторов=" + round(metrics.retryRate()) + "%",
                    "расписание",
                    "все",
                    "Проверьте внешние зависимости и держите число повторов низким для неидемпотентных обработчиков.",
                    "Снижение повторной нагрузки и стоимости",
                    "medium",
                    List.of()
            ));
        }

        if (metrics.averageQueueDelayMs() != null && metrics.averageQueueDelayMs() > 30_000.0) {
            putRecommendation(recommendations, new OptimizationRecommendation(
                    "global-queue-delay",
                    metrics.averageQueueDelayMs() > 120_000.0 ? "critical" : "warning",
                    "Снизить задержку очереди планировщика",
                    "Средняя задержка в очереди выше операционного порога.",
                    "средняяЗадержкаОчереди=" + round(metrics.averageQueueDelayMs()) + " мс",
                    "планировщик",
                    "глобально",
                    "Разнесите частые расписания по временным слотам или добавьте мощность обработчиков.",
                    "Сокращение задержки старта критичных расписаний",
                    "medium",
                    List.of()
            ));
        }

        if (metrics.cost() != null && metrics.retryRate() != null && metrics.retryRate() > 5.0) {
            putRecommendation(recommendations, new OptimizationRecommendation(
                    "global-cost-retry-waste",
                    metrics.retryRate() > 15.0 ? "critical" : "warning",
                    "Снизить стоимость повторных запусков",
                    "Стоимость запусков уже доступна в телеметрии, а доля повторных попыток повышена.",
                    "стоимость=" + round(metrics.cost()) + ", доляПовторов=" + round(metrics.retryRate()) + "%",
                    "планировщик",
                    "глобально",
                    "Сначала стабилизируйте расписания с высокой стоимостью и частыми повторами.",
                    "Снижение прямых затрат выполнения",
                    "medium",
                    List.of()
            ));
        }

        conflicts.forEach(conflict -> putRecommendation(recommendations, new OptimizationRecommendation(
                "conflict-" + Optional.ofNullable(conflict.conflictType()).orElse("schedule") + "-" + conflict.conflictAt(),
                "RESOURCE_CAPACITY".equals(conflict.conflictType()) || "RESOURCE_EXCLUSIVE".equals(conflict.conflictType())
                        ? "critical" : "warning",
                "Разрешить конфликт расписаний",
                conflict.reason(),
                "тип=" + Optional.ofNullable(conflict.conflictType()).orElse("HANDLER_OVERLAP")
                        + ", расписания=" + conflict.scheduleNames(),
                conflict.resourceCodes().isEmpty() ? "обработчик" : "ресурс",
                conflict.resourceCodes().isEmpty()
                        ? Optional.ofNullable(conflict.handlerClass()).orElse("unknown")
                        : String.join(",", conflict.resourceCodes()),
                conflict.recommendation(),
                "Снижение очередей и конкуренции за обработчики/ресурсы",
                "low",
                conflict.scheduledJobIds()
        )));

        return List.copyOf(recommendations.values());
    }

    private List<ScheduleRow> scheduleRows(List<ScheduledJob> jobs,
                                           List<JobExecution> executions,
                                           List<ScheduledOccurrence> expectedRuns,
                                           List<Instant> buckets,
                                           Window window,
                                           Duration bucketSize) {
        Map<Long, List<JobExecution>> executionsByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .collect(Collectors.groupingBy(JobExecution::getScheduledJobId));
        Map<Long, Long> missedByJob = missedByJob(expectedRuns, executions);

        return jobs.stream()
                .filter(job -> job.getId() != null)
                .map(job -> {
                    List<JobExecution> jobExecutions = executionsByJob.getOrDefault(job.getId(), List.of());
                    long actual = jobExecutions.size();
                    long missed = missedByJob.getOrDefault(job.getId(), 0L);
                    long total = actual + missed;
                    long successful = jobExecutions.stream().filter(this::successful).count();
                    long failed = jobExecutions.stream().filter(this::failed).count() + missed;
                    List<Long> durations = jobExecutions.stream()
                            .map(JobExecution::getDurationMs)
                            .filter(Objects::nonNull)
                            .toList();
                    JobExecution latestFailure = latestFailure(jobExecutions);
                    Double cost = totalCost(jobExecutions);
                    return new ScheduleRow(
                            job.getId(),
                            job.getName(),
                            safeHandlerClass(job.getHandlerClass()),
                            job.getStatus() == null ? null : job.getStatus().name(),
                            job.isEnabled(),
                            total == 0 ? null : percent(successful, total),
                            failed,
                            total,
                            average(durations),
                            percentile(durations, 0.95),
                            job.getNextExecutionAt(),
                            scheduleTrend(jobExecutions, buckets, window, bucketSize),
                            latestFailure == null ? null : latestFailure.getFailureType(),
                            latestFailure == null ? null : latestFailure.getErrorMessage(),
                            ownerTeam(job, jobExecutions),
                            latestRetryState(jobExecutions),
                            job.getTimeoutMs(),
                            cost,
                            cost == null || successful <= 0 ? null : cost / successful
                    );
                })
                .sorted(Comparator
                        .comparing((ScheduleRow row) -> Optional.ofNullable(row.reliability()).orElse(101.0))
                        .thenComparing(ScheduleRow::failedRuns, Comparator.reverseOrder())
                        .thenComparing(ScheduleRow::name, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private JobExecution latestFailure(List<JobExecution> executions) {
        return executions.stream()
                .filter(this::failed)
                .max(Comparator.comparing(this::executionTime, Comparator.nullsLast(Instant::compareTo)))
                .orElse(null);
    }

    private Double totalCost(List<JobExecution> executions) {
        List<Double> costs = executions.stream()
                .map(JobExecution::getCost)
                .filter(Objects::nonNull)
                .toList();
        if (costs.isEmpty()) {
            return null;
        }
        return costs.stream().mapToDouble(Double::doubleValue).sum();
    }

    private String ownerTeam(ScheduledJob job, List<JobExecution> executions) {
        return executions.stream()
                .map(JobExecution::getOwnerTeam)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(job.getOwner());
    }

    private String latestRetryState(List<JobExecution> executions) {
        return executions.stream()
                .max(Comparator.comparing(this::executionTime, Comparator.nullsLast(Instant::compareTo)))
                .map(JobExecution::getRetryState)
                .map(RetryState::name)
                .orElse(null);
    }

    private List<Double> scheduleTrend(List<JobExecution> executions,
                                       List<Instant> buckets,
                                       Window window,
                                       Duration bucketSize) {
        Map<Instant, List<JobExecution>> byBucket = executions.stream()
                .collect(Collectors.groupingBy(execution -> bucketOf(executionTime(execution), window.start(), bucketSize)));
        return buckets.stream()
                .map(bucket -> {
                    List<JobExecution> bucketExecutions = byBucket.getOrDefault(bucket, List.of());
                    if (bucketExecutions.isEmpty()) {
                        return null;
                    }
                    return percent(bucketExecutions.stream().filter(this::successful).count(), bucketExecutions.size());
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private Metrics metrics(List<JobExecution> executions, long missedRuns) {
        long actualRuns = executions.size();
        long successfulRuns = executions.stream().filter(this::successful).count();
        long failedRuns = executions.stream().filter(this::failed).count();
        long totalRuns = actualRuns + missedRuns;
        long timeoutRuns = executions.stream().filter(this::timedOut).count();
        long retryRuns = executions.stream().filter(execution -> attempts(execution) > 1L).count();
        List<Long> durations = executions.stream()
                .map(JobExecution::getDurationMs)
                .filter(Objects::nonNull)
                .toList();
        List<Long> queueDelays = executions.stream()
                .map(JobExecution::getQueueDelayMs)
                .filter(Objects::nonNull)
                .toList();
        List<Double> costs = executions.stream()
                .map(JobExecution::getCost)
                .filter(Objects::nonNull)
                .toList();

        return new Metrics(
                totalRuns,
                successfulRuns,
                failedRuns,
                missedRuns,
                actualRuns == 0 ? null : percent(retryRuns, actualRuns),
                actualRuns == 0 ? null : percent(timeoutRuns, actualRuns),
                totalRuns == 0 ? null : percent(successfulRuns, totalRuns),
                average(durations),
                percentile(durations, 0.95),
                average(queueDelays),
                costs.isEmpty() ? null : costs.stream().mapToDouble(Double::doubleValue).sum()
        );
    }

    private Map<Long, Double> p95ByJob(List<JobExecution> executions) {
        return executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null && execution.getDurationMs() != null)
                .collect(Collectors.groupingBy(
                        JobExecution::getScheduledJobId,
                        Collectors.mapping(JobExecution::getDurationMs, Collectors.toList())
                ))
                .entrySet()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> percentile(entry.getValue(), 0.95)));
    }

    private List<ScheduledOccurrence> expectedRuns(List<ScheduledJob> jobs,
                                                   Instant start,
                                                   Instant end,
                                                   int maxPerJob) {
        return jobs.stream()
                .filter(ScheduledJob::isEnabled)
                .flatMap(job -> expectedRuns(job, start, end, maxPerJob).stream())
                .toList();
    }

    private List<ScheduledOccurrence> expectedRuns(ScheduledJob job,
                                                   Instant start,
                                                   Instant end,
                                                   int maxPerJob) {
        if (job.getTriggerType() == null || !start.isBefore(end)) {
            return List.of();
        }
        try {
            if (JobTriggerType.ONE_TIME.equals(job.getTriggerType())) {
                return oneTimeOccurrence(job, start, end).map(List::of).orElseGet(List::of);
            }
            if (JobTriggerType.INTERVAL.equals(job.getTriggerType())) {
                return intervalOccurrences(job, start, end, maxPerJob);
            }
            if (JobTriggerType.CRON.equals(job.getTriggerType())) {
                return cronOccurrences(job, start, end, maxPerJob);
            }
        } catch (RuntimeException ignored) {
            return List.of();
        }
        return List.of();
    }

    private Optional<ScheduledOccurrence> oneTimeOccurrence(ScheduledJob job, Instant start, Instant end) {
        Instant executeAt = job.getExecuteAt();
        if (executeAt == null || executeAt.isBefore(start) || !executeAt.isBefore(end)) {
            return Optional.empty();
        }
        return Optional.of(occurrence(job, executeAt));
    }

    private List<ScheduledOccurrence> intervalOccurrences(ScheduledJob job,
                                                          Instant start,
                                                          Instant end,
                                                          int maxPerJob) {
        Long intervalMs = job.getIntervalMs();
        if (intervalMs == null || intervalMs <= 0) {
            return List.of();
        }
        Instant cursor = job.getCreatedAt() == null ? start : job.getCreatedAt();
        if (cursor.isBefore(start)) {
            long distance = Duration.between(cursor, start).toMillis();
            long steps = Math.max(0L, distance / intervalMs);
            cursor = cursor.plusMillis(steps * intervalMs);
            while (cursor.isBefore(start)) {
                cursor = cursor.plusMillis(intervalMs);
            }
        }

        List<ScheduledOccurrence> runs = new ArrayList<>();
        while (!cursor.isAfter(end) && cursor.isBefore(end) && runs.size() < maxPerJob) {
            runs.add(occurrence(job, cursor));
            cursor = cursor.plusMillis(intervalMs);
        }
        return runs;
    }

    private List<ScheduledOccurrence> cronOccurrences(ScheduledJob job,
                                                      Instant start,
                                                      Instant end,
                                                      int maxPerJob) {
        Instant cursor = start.minusMillis(1);
        List<ScheduledOccurrence> runs = new ArrayList<>();
        for (int i = 0; i < maxPerJob; i++) {
            Instant next = calculationService.nextExecutionAfter(job, cursor);
            if (next == null || !next.isBefore(end) || !next.isAfter(cursor)) {
                break;
            }
            if (!next.isBefore(start)) {
                runs.add(occurrence(job, next));
            }
            cursor = next;
        }
        return runs;
    }

    private ScheduledOccurrence occurrence(ScheduledJob job, Instant scheduledAt) {
        return new ScheduledOccurrence(job.getId(), job.getName(), safeHandlerClass(job.getHandlerClass()), scheduledAt);
    }

    private Map<Instant, Long> countOccurrencesByBucket(List<ScheduledOccurrence> occurrences,
                                                        Instant start,
                                                        Instant end,
                                                        Duration bucketSize) {
        return occurrences.stream()
                .filter(run -> !run.scheduledAt().isBefore(start) && run.scheduledAt().isBefore(end))
                .collect(Collectors.groupingBy(
                        run -> bucketOf(run.scheduledAt(), start, bucketSize),
                        Collectors.counting()
                ));
    }

    private Map<Instant, Long> countExecutionsByBucket(List<JobExecution> executions,
                                                       Instant start,
                                                       Instant end,
                                                       Duration bucketSize) {
        return executions.stream()
                .filter(execution -> {
                    Instant time = executionTime(execution);
                    return time != null && !time.isBefore(start) && time.isBefore(end);
                })
                .collect(Collectors.groupingBy(
                        execution -> bucketOf(executionTime(execution), start, bucketSize),
                        Collectors.counting()
                ));
    }

    private Map<Instant, Long> missedByBucket(List<ScheduledOccurrence> expectedRuns,
                                              List<JobExecution> executions,
                                              Instant start,
                                              Instant end,
                                              Duration bucketSize) {
        Map<BucketKey, Long> missedByKey = missedByJobAndBucket(expectedRuns, executions, start, end, bucketSize);
        return missedByKey.entrySet().stream()
                .collect(Collectors.groupingBy(
                        entry -> entry.getKey().bucketStart(),
                        Collectors.summingLong(Map.Entry::getValue)
                ));
    }

    private Map<Long, Long> missedByJob(List<ScheduledOccurrence> expectedRuns, List<JobExecution> executions) {
        Map<Long, Long> expectedByJob = expectedRuns.stream()
                .filter(run -> run.jobId() != null)
                .collect(Collectors.groupingBy(ScheduledOccurrence::jobId, Collectors.counting()));
        Map<Long, Long> actualByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .collect(Collectors.groupingBy(JobExecution::getScheduledJobId, Collectors.counting()));

        Map<Long, Long> missedByJob = new HashMap<>();
        expectedByJob.forEach((jobId, expected) -> {
            long actual = actualByJob.getOrDefault(jobId, 0L);
            long missed = Math.max(0L, expected - actual);
            if (missed > 0) {
                missedByJob.put(jobId, missed);
            }
        });
        return missedByJob;
    }

    private Map<BucketKey, Long> missedByJobAndBucket(List<ScheduledOccurrence> expectedRuns,
                                                      List<JobExecution> executions,
                                                      Instant start,
                                                      Instant end,
                                                      Duration bucketSize) {
        Map<BucketKey, Long> expectedByKey = expectedRuns.stream()
                .filter(run -> run.jobId() != null)
                .filter(run -> !run.scheduledAt().isBefore(start) && run.scheduledAt().isBefore(end))
                .collect(Collectors.groupingBy(
                        run -> new BucketKey(run.jobId(), bucketOf(run.scheduledAt(), start, bucketSize)),
                        Collectors.counting()
                ));
        Map<BucketKey, Long> actualByKey = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .filter(execution -> {
                    Instant time = executionTime(execution);
                    return time != null && !time.isBefore(start) && time.isBefore(end);
                })
                .collect(Collectors.groupingBy(
                        execution -> new BucketKey(execution.getScheduledJobId(), bucketOf(executionTime(execution), start, bucketSize)),
                        Collectors.counting()
                ));

        Map<BucketKey, Long> missedByKey = new HashMap<>();
        expectedByKey.forEach((key, expected) -> {
            long actual = actualByKey.getOrDefault(key, 0L);
            long missed = Math.max(0L, expected - actual);
            if (missed > 0) {
                missedByKey.put(key, missed);
            }
        });
        return missedByKey;
    }

    private long missedRuns(List<ScheduledOccurrence> expectedRuns,
                            List<JobExecution> executions,
                            Window window,
                            Duration bucketSize) {
        return missedByBucket(expectedRuns, executions, window.start(), window.end(), bucketSize)
                .values()
                .stream()
                .mapToLong(Long::longValue)
                .sum();
    }

    private Window resolveWindow(String window, Instant from, Instant to) {
        Instant now = clock.instant();
        if ((from == null) != (to == null)) {
            throw new IllegalArgumentException("Для пользовательского периода нужно передать оба параметра: from и to");
        }
        if (from != null && !from.isBefore(to)) {
            throw new IllegalArgumentException("Параметр from должен быть раньше параметра to");
        }
        if (from != null) {
            return new Window(from, to, Duration.between(from, to));
        }
        Duration duration = parseWindow(window);
        Instant end = to == null ? now : to;
        return new Window(end.minus(duration), end, duration);
    }

    private Duration parseWindow(String window) {
        if (window == null || window.isBlank()) {
            return Duration.ofHours(24);
        }
        String normalized = window.trim().toLowerCase(Locale.ROOT);
        try {
            if (normalized.endsWith("h")) {
                long hours = Long.parseLong(normalized.substring(0, normalized.length() - 1));
                if (hours < 1 || hours > 24L * 30L) {
                    throw new IllegalArgumentException("window в часах должен быть от 1 до 720");
                }
                return Duration.ofHours(hours);
            }
            if (normalized.endsWith("d")) {
                long days = Long.parseLong(normalized.substring(0, normalized.length() - 1));
                if (days < 1 || days > 90L) {
                    throw new IllegalArgumentException("window в днях должен быть от 1 до 90");
                }
                return Duration.ofDays(days);
            }
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException("window должен содержать число и суффикс h или d");
        }
        throw new IllegalArgumentException("window должен использовать суффикс h или d, например 24h или 7d");
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private Duration bucketSize(Duration window) {
        if (window.compareTo(Duration.ofHours(6)) <= 0) {
            return Duration.ofMinutes(15);
        }
        if (window.compareTo(Duration.ofHours(24)) <= 0) {
            return Duration.ofHours(1);
        }
        if (window.compareTo(Duration.ofDays(7)) <= 0) {
            return Duration.ofHours(6);
        }
        return Duration.ofDays(1);
    }

    private List<Instant> buckets(Instant start, Instant end, Duration bucketSize) {
        List<Instant> buckets = new ArrayList<>();
        Instant cursor = start;
        while (cursor.isBefore(end)) {
            buckets.add(cursor);
            cursor = cursor.plus(bucketSize);
        }
        return buckets;
    }

    private Instant bucketOf(Instant timestamp, Instant start, Duration bucketSize) {
        if (timestamp == null || timestamp.isBefore(start)) {
            return start;
        }
        long bucketMs = Math.max(1L, bucketSize.toMillis());
        long offset = Duration.between(start, timestamp).toMillis();
        long index = Math.max(0L, offset / bucketMs);
        return start.plusMillis(index * bucketMs);
    }

    private Instant executionTime(JobExecution execution) {
        return execution.getScheduledAt() != null ? execution.getScheduledAt() : execution.getStartedAt();
    }

    private boolean successful(JobExecution execution) {
        return JobStatus.COMPLETED.equals(execution.getStatus()) || JobStatus.WARNING.equals(execution.getStatus());
    }

    private boolean failed(JobExecution execution) {
        return JobStatus.FAILED.equals(execution.getStatus()) || JobStatus.CANCELLED.equals(execution.getStatus());
    }

    private boolean timedOut(JobExecution execution) {
        return Boolean.TRUE.equals(execution.getTimedOut()) || "TIMEOUT".equalsIgnoreCase(execution.getFailureType());
    }

    private long attempts(JobExecution execution) {
        return execution.getRetryAttempts() == null ? 1L : Math.max(1L, execution.getRetryAttempts());
    }

    private String handlerClass(JobExecution execution, Map<Long, ScheduledJob> jobsById) {
        if (execution.getHandlerClass() != null && !execution.getHandlerClass().isBlank()) {
            return safeHandlerClass(execution.getHandlerClass());
        }
        ScheduledJob job = jobsById.get(execution.getScheduledJobId());
        return job == null ? "неизвестно" : safeHandlerClass(job.getHandlerClass());
    }

    private String safeHandlerClass(String handlerClass) {
        return handlerClass == null || handlerClass.isBlank() ? "неизвестно" : handlerClass;
    }

    private Double average(List<? extends Number> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.stream().mapToDouble(Number::doubleValue).average().orElse(0.0);
    }

    private Double percentile(List<Long> values, double percentile) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(percentile * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1))).doubleValue();
    }

    private double percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return (numerator * 100.0) / denominator;
    }

    private String direction(Double delta, boolean goodWhenHigher) {
        if (delta == null || Math.abs(delta) < 0.0001) {
            return "flat";
        }
        boolean improved = goodWhenHigher ? delta > 0 : delta < 0;
        return improved ? "improved" : "degraded";
    }

    private String severityBelow(Double value, double warningThreshold, double criticalThreshold) {
        if (value == null) {
            return "neutral";
        }
        if (value < criticalThreshold) {
            return "critical";
        }
        if (value < warningThreshold) {
            return "warning";
        }
        return "success";
    }

    private String severityAbove(Double value, double warningThreshold, double criticalThreshold) {
        if (value == null) {
            return "neutral";
        }
        if (value > criticalThreshold) {
            return "critical";
        }
        if (value > warningThreshold) {
            return "warning";
        }
        return "success";
    }

    private double round(Double value) {
        if (value == null) {
            return 0.0;
        }
        return Math.round(value * 100.0) / 100.0;
    }

    private void putRecommendation(Map<String, OptimizationRecommendation> recommendations,
                                   OptimizationRecommendation recommendation) {
        recommendations.putIfAbsent(recommendation.id(), recommendation);
    }

    private record Window(Instant start, Instant end, Duration duration) {}

    private record Metrics(
            long totalRuns,
            long successfulRuns,
            long failedRuns,
            long missedRuns,
            Double retryRate,
            Double timeoutRate,
            Double successRate,
            Double averageDurationMs,
            Double p95DurationMs,
            Double averageQueueDelayMs,
            Double cost
    ) {}

    private record ScheduledOccurrence(
            Long jobId,
            String jobName,
            String handlerClass,
            Instant scheduledAt
    ) {}

    private record BucketKey(Long jobId, Instant bucketStart) {}

    private record ResourceBucketKey(String resourceCode, Instant bucketStart) {}

    private record ResourceRequirement(String resourceCode, int requiredUnits, boolean exclusive) {}

    private record ResourceRun(ScheduledOccurrence occurrence, ResourceRequirement requirement) {}
}
