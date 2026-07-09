package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleTimelineConflict;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineFilterOptions;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineGroup;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineInterval;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineItem;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineItemAction;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineResourceUtilization;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementResponse;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineResponse;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineSummary;
import com.svedentsov.qa.schedule.dto.ScheduleWarning;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import com.svedentsov.qa.schedule.service.ScheduleOccurrenceService.ScheduleOccurrence;
import com.svedentsov.qa.schedule.service.ScheduleResourceService.ResourceAnalysis;
import com.svedentsov.qa.schedule.service.ScheduleResourceService.ResourceSnapshot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ScheduleTimelineService {

    private static final Duration MAX_WINDOW = Duration.ofDays(31);
    private static final Duration HISTORY_LOOKBACK = Duration.ofDays(30);
    private static final Duration EXECUTION_MATCH_TOLERANCE = Duration.ofMinutes(5);
    private static final long DEFAULT_DURATION_MS = Duration.ofMinutes(30).toMillis();
    private static final long MAX_TIMEOUT_AS_DURATION_MS = Duration.ofHours(6).toMillis();
    private static final int MAX_OCCURRENCES_PER_JOB = 1_000;
    private static final int MAX_CONFLICTS = 300;
    private static final int DEFAULT_WORKER_CAPACITY = 4;
    private static final DateTimeFormatter LOCAL_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final ScheduleCalculationService calculationService;
    private final ScheduleOccurrenceService occurrenceService;
    private final ScheduleTimelineConflictDetector conflictDetector;
    private final ScheduleResourceService resourceService;
    private final Clock clock;

    @Autowired
    public ScheduleTimelineService(ScheduledJobRepository scheduledJobRepository,
                                   JobExecutionRepository jobExecutionRepository,
                                   ScheduleCalculationService calculationService,
                                   ScheduleOccurrenceService occurrenceService,
                                   ScheduleTimelineConflictDetector conflictDetector,
                                   ScheduleResourceService resourceService,
                                   Clock clock) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.calculationService = calculationService;
        this.occurrenceService = occurrenceService;
        this.conflictDetector = conflictDetector;
        this.resourceService = resourceService;
        this.clock = clock;
    }

    public ScheduleTimelineService(ScheduledJobRepository scheduledJobRepository,
                                   JobExecutionRepository jobExecutionRepository,
                                   ScheduleCalculationService calculationService,
                                   ScheduleOccurrenceService occurrenceService,
                                   ScheduleTimelineConflictDetector conflictDetector,
                                   Clock clock) {
        this(scheduledJobRepository,
                jobExecutionRepository,
                calculationService,
                occurrenceService,
                conflictDetector,
                null,
                clock);
    }

    public Mono<ScheduleTimelineResponse> getTimeline(Instant from,
                                                      Instant to,
                                                      String timeZone,
                                                      Integer bucketMinutes,
                                                      List<JobStatus> statuses,
                                                      String handler,
                                                      List<JobTriggerType> triggerTypes,
                                                      Boolean enabled,
                                                      UUID projectId,
                                                      List<ScheduleTargetType> targetTypes,
                                                      String query) {
        return Mono.defer(() -> {
            TimelineQuery timelineQuery = resolveQuery(from, to, timeZone, bucketMinutes, statuses, handler,
                    triggerTypes, enabled, projectId, targetTypes, query);
            Instant historyStart = timelineQuery.from().minus(HISTORY_LOOKBACK);
            Mono<List<ScheduledJob>> jobs = scheduledJobRepository.findAll().collectList();
            Mono<List<JobExecution>> executions = jobExecutionRepository
                    .findTimelineExecutions(historyStart, timelineQuery.to())
                    .collectList();
            Mono<ResourceSnapshot> resourceSnapshot = resourceService == null
                    ? Mono.just(ScheduleResourceService.defaultSnapshot())
                    : resourceService.loadSnapshot()
                    .onErrorReturn(ScheduleResourceService.defaultSnapshot());

            return Mono.zip(jobs, executions, resourceSnapshot)
                    .map(tuple -> buildTimeline(tuple.getT1(), tuple.getT2(), tuple.getT3(), timelineQuery));
        });
    }

    private ScheduleTimelineResponse buildTimeline(List<ScheduledJob> allJobs,
                                                   List<JobExecution> executions,
                                                   ResourceSnapshot resourceSnapshot,
                                                   TimelineQuery query) {
        Instant generatedAt = clock.instant();
        List<ScheduledJob> filteredJobs = allJobs.stream()
                .filter(job -> matchesJob(job, query))
                .toList();
        Map<Long, ScheduledJob> jobsById = allJobs.stream()
                .filter(job -> job.getId() != null)
                .collect(Collectors.toMap(ScheduledJob::getId, Function.identity(), (left, right) -> left));
        Map<Long, List<JobExecution>> executionsByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null)
                .collect(Collectors.groupingBy(JobExecution::getScheduledJobId));
        Map<Long, List<Long>> durationsByJob = executions.stream()
                .filter(execution -> execution.getScheduledJobId() != null && execution.getDurationMs() != null)
                .collect(Collectors.groupingBy(
                        JobExecution::getScheduledJobId,
                        Collectors.mapping(JobExecution::getDurationMs, Collectors.toList())
                ));

        Set<Long> usedExecutionIds = new HashSet<>();
        List<ScheduleTimelineItem> items = new ArrayList<>();
        for (ScheduleOccurrence occurrence : occurrenceService.expectedRuns(filteredJobs, query.from(), query.to(), MAX_OCCURRENCES_PER_JOB)) {
            ScheduledJob job = occurrence.job();
            JobExecution matchedExecution = matchExecution(job.getId(), occurrence.scheduledAt(), executionsByJob, usedExecutionIds).orElse(null);
            items.add(plannedItem(job, occurrence.scheduledAt(), matchedExecution, durationsByJob, query));
        }

        List<JobExecution> windowExecutions = executions.stream()
                .filter(execution -> withinWindow(executionTime(execution), query.from(), query.to()))
                .filter(execution -> execution.getId() == null || !usedExecutionIds.contains(execution.getId()))
                .toList();
        for (JobExecution execution : windowExecutions) {
            ScheduledJob job = jobsById.get(execution.getScheduledJobId());
            if (job == null || !matchesJob(job, query)) {
                continue;
            }
            items.add(executionItem(job, execution, durationsByJob, query));
        }

        List<ScheduleTimelineItem> statusFilteredItems = items.stream()
                .filter(item -> matchesStatus(item, query.statuses()))
                .sorted(Comparator.comparing(ScheduleTimelineItem::scheduledAt)
                        .thenComparing(ScheduleTimelineItem::name, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
        List<ScheduleTimelineItem> resourceAwareItems = attachResourceRequirements(statusFilteredItems, resourceSnapshot);
        List<ScheduleTimelineConflict> scheduleConflicts = conflictDetector.detect(resourceAwareItems, MAX_CONFLICTS);
        ResourceAnalysis resourceAnalysis = analyzeResources(resourceAwareItems, resourceSnapshot, query);
        List<ScheduleTimelineConflict> conflicts = Stream.concat(scheduleConflicts.stream(), resourceAnalysis.conflicts().stream())
                .limit(MAX_CONFLICTS)
                .toList();
        List<ScheduleTimelineItem> finalItems = applyLaneLayout(applyConflictWarnings(resourceAwareItems, conflicts), conflicts);
        List<ScheduleTimelineInterval> intervals = intervals(finalItems, conflicts, query);

        return new ScheduleTimelineResponse(
                query.from(),
                query.to(),
                generatedAt,
                generatedAt,
                query.zone().getId(),
                query.bucketMinutes(),
                groups(finalItems),
                intervals,
                conflicts,
                resourceAnalysis.utilization(),
                filterOptions(allJobs),
                summary(filteredJobs, finalItems, conflicts)
        );
    }

    private ScheduleTimelineItem plannedItem(ScheduledJob job,
                                             Instant scheduledAt,
                                             JobExecution execution,
                                             Map<Long, List<Long>> durationsByJob,
                                             TimelineQuery query) {
        DurationEstimate estimate = estimateDuration(job, durationsByJob);
        Instant endAt = endAt(scheduledAt, execution, estimate.durationMs());
        List<ScheduleWarning> warnings = new ArrayList<>();
        if (estimate.estimated()) {
            warnings.add(new ScheduleWarning("ESTIMATED_DURATION", "info", "Длительность оценена по доступным данным"));
        }
        if (execution == null && endAt.isBefore(query.now())) {
            warnings.add(new ScheduleWarning("NO_EXECUTION", "warning", "Для запланированного запуска не найдено выполнение"));
        }
        if (!job.isEnabled()) {
            warnings.add(new ScheduleWarning("DISABLED", "warning", "Расписание выключено"));
        }
        JobStatus status = itemStatus(job, execution, scheduledAt, endAt, query.now());
        String severity = severity(status, warnings);
        return item(job, execution, "planned-" + job.getId() + "-" + scheduledAt.toEpochMilli(),
                scheduledAt, endAt, estimate, status, severity, warnings, query.zone());
    }

    private ScheduleTimelineItem executionItem(ScheduledJob job,
                                               JobExecution execution,
                                               Map<Long, List<Long>> durationsByJob,
                                               TimelineQuery query) {
        Instant scheduledAt = executionTime(execution);
        DurationEstimate estimate = execution.getDurationMs() == null
                ? estimateDuration(job, durationsByJob)
                : new DurationEstimate(Math.max(1L, execution.getDurationMs()), false);
        Instant endAt = endAt(scheduledAt, execution, estimate.durationMs());
        List<ScheduleWarning> warnings = new ArrayList<>();
        if (execution.getErrorMessage() != null && !execution.getErrorMessage().isBlank()) {
            warnings.add(new ScheduleWarning("EXECUTION_ERROR", "critical", execution.getErrorMessage()));
        }
        if (Boolean.TRUE.equals(execution.getTimedOut())) {
            warnings.add(new ScheduleWarning("TIMEOUT", "critical", "Выполнение завершилось по таймауту"));
        }
        JobStatus status = execution.getStatus() == null ? JobStatus.PENDING : execution.getStatus();
        return item(job, execution, "execution-" + execution.getId(), scheduledAt, endAt, estimate,
                status, severity(status, warnings), warnings, query.zone());
    }

    private ScheduleTimelineItem item(ScheduledJob job,
                                      JobExecution execution,
                                      String itemId,
                                      Instant scheduledAt,
                                      Instant endAt,
                                      DurationEstimate estimate,
                                      JobStatus status,
                                      String severity,
                                      List<ScheduleWarning> warnings,
                                      ZoneId zone) {
        return new ScheduleTimelineItem(
                itemId,
                job.getId(),
                execution == null ? null : execution.getId(),
                job.getName(),
                job.getDescription(),
                groupId(job),
                job.getTargetType(),
                effectiveTargetName(job),
                handlerClass(job, execution),
                job.getExecutionMode(),
                job.getTriggerType(),
                triggerLabel(job),
                scheduledAt,
                endAt,
                formatLocal(scheduledAt, zone),
                formatLocal(endAt, zone),
                estimate.durationMs(),
                estimate.estimated(),
                status,
                job.isEnabled(),
                severity,
                warnings,
                actions(status, job.isEnabled())
        );
    }

    private Optional<JobExecution> matchExecution(Long jobId,
                                                  Instant scheduledAt,
                                                  Map<Long, List<JobExecution>> executionsByJob,
                                                  Set<Long> usedExecutionIds) {
        if (jobId == null || scheduledAt == null) {
            return Optional.empty();
        }
        return executionsByJob.getOrDefault(jobId, List.of()).stream()
                .filter(execution -> execution.getId() == null || !usedExecutionIds.contains(execution.getId()))
                .filter(execution -> {
                    Instant time = executionTime(execution);
                    if (time == null) {
                        return false;
                    }
                    return Math.abs(Duration.between(scheduledAt, time).toMillis()) <= EXECUTION_MATCH_TOLERANCE.toMillis();
                })
                .min(Comparator.comparingLong(execution -> Math.abs(Duration.between(scheduledAt, executionTime(execution)).toMillis())))
                .map(execution -> {
                    if (execution.getId() != null) {
                        usedExecutionIds.add(execution.getId());
                    }
                    return execution;
                });
    }

    private DurationEstimate estimateDuration(ScheduledJob job, Map<Long, List<Long>> durationsByJob) {
        List<Long> durations = durationsByJob.getOrDefault(job.getId(), List.of()).stream()
                .filter(value -> value != null && value > 0)
                .toList();
        if (!durations.isEmpty()) {
            return new DurationEstimate(percentile(durations, 0.95), false);
        }
        Long timeoutMs = job.getTimeoutMs();
        if (timeoutMs != null && timeoutMs > 0 && timeoutMs <= MAX_TIMEOUT_AS_DURATION_MS) {
            return new DurationEstimate(timeoutMs, true);
        }
        return new DurationEstimate(DEFAULT_DURATION_MS, true);
    }

    private Instant endAt(Instant scheduledAt, JobExecution execution, long estimatedDurationMs) {
        if (execution != null && execution.getFinishedAt() != null) {
            return execution.getFinishedAt();
        }
        if (execution != null && JobStatus.RUNNING.equals(execution.getStatus())) {
            return scheduledAt.plusMillis(Math.max(estimatedDurationMs, DEFAULT_DURATION_MS));
        }
        return scheduledAt.plusMillis(Math.max(1L, estimatedDurationMs));
    }

    private JobStatus itemStatus(ScheduledJob job,
                                 JobExecution execution,
                                 Instant scheduledAt,
                                 Instant endAt,
                                 Instant now) {
        if (execution != null && execution.getStatus() != null) {
            return execution.getStatus();
        }
        if (endAt.isBefore(now) && job.isEnabled()) {
            return JobStatus.WARNING;
        }
        if (!scheduledAt.isAfter(now) && endAt.isAfter(now)) {
            return JobStatus.PENDING;
        }
        return job.getStatus() == null ? JobStatus.PENDING : job.getStatus();
    }

    private List<ScheduleTimelineItem> applyConflictWarnings(List<ScheduleTimelineItem> items,
                                                             List<ScheduleTimelineConflict> conflicts) {
        Map<Long, List<ScheduleTimelineConflict>> conflictsByJob = conflicts.stream()
                .flatMap(conflict -> conflict.scheduledJobIds().stream().map(jobId -> Map.entry(jobId, conflict)))
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return items.stream()
                .map(item -> {
                    List<ScheduleTimelineConflict> itemConflicts = conflictsByJob.getOrDefault(item.scheduledJobId(), List.of());
                    if (itemConflicts.isEmpty()) {
                        return item;
                    }
                    List<ScheduleWarning> warnings = new ArrayList<>(item.warnings());
                    warnings.add(new ScheduleWarning("SCHEDULE_CONFLICT", "warning",
                            "Найдено конфликтов для запуска: " + itemConflicts.size()));
                    String severity = "critical".equals(item.severity()) ? "critical" : "warning";
                    return copyItem(item,
                            warnings,
                            severity,
                            item.resourceRequirements(),
                            item.laneIndex(),
                            item.laneCount(),
                            itemConflicts.size(),
                            item.actionAvailabilityReason());
                })
                .toList();
    }

    private List<ScheduleTimelineItem> attachResourceRequirements(List<ScheduleTimelineItem> items,
                                                                  ResourceSnapshot snapshot) {
        ResourceSnapshot effectiveSnapshot = snapshot == null ? ScheduleResourceService.defaultSnapshot() : snapshot;
        return items.stream()
                .map(item -> copyItem(item,
                        item.warnings(),
                        item.severity(),
                        resourceService == null
                                ? fallbackRequirements(item, effectiveSnapshot)
                                : resourceService.requirementsForItem(item, effectiveSnapshot),
                        item.laneIndex(),
                        item.laneCount(),
                        item.blockingConflictCount(),
                        item.actionAvailabilityReason()))
                .toList();
    }

    private ResourceAnalysis analyzeResources(List<ScheduleTimelineItem> items,
                                              ResourceSnapshot snapshot,
                                              TimelineQuery query) {
        if (resourceService == null) {
            return new ResourceAnalysis(resourceUtilization(items, query), List.of());
        }
        return resourceService.analyze(items, query.from(), query.to(), query.bucketMinutes(), snapshot);
    }

    private List<ScheduleResourceRequirementResponse> fallbackRequirements(ScheduleTimelineItem item,
                                                                           ResourceSnapshot snapshot) {
        ResourceSnapshot effectiveSnapshot = snapshot == null ? ScheduleResourceService.defaultSnapshot() : snapshot;
        return List.of(new ScheduleResourceRequirementResponse(
                null,
                item.scheduledJobId(),
                ScheduleResourceService.DEFAULT_WORKER_POOL_CODE,
                effectiveSnapshot.pool(ScheduleResourceService.DEFAULT_WORKER_POOL_CODE).getName(),
                effectiveSnapshot.pool(ScheduleResourceService.DEFAULT_WORKER_POOL_CODE).getType(),
                1,
                "SHARED",
                "default"
        ));
    }

    private List<ScheduleTimelineItem> applyLaneLayout(List<ScheduleTimelineItem> items,
                                                       List<ScheduleTimelineConflict> conflicts) {
        if (items.isEmpty()) {
            return items;
        }
        Map<Long, Integer> conflictsByJob = conflicts.stream()
                .flatMap(conflict -> conflict.scheduledJobIds().stream())
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(Function.identity(), ignored -> 1, Integer::sum));
        Map<String, List<ScheduleTimelineItem>> byGroup = items.stream()
                .collect(Collectors.groupingBy(ScheduleTimelineItem::groupId, LinkedHashMap::new, Collectors.toList()));
        Map<String, Integer> laneByItem = new HashMap<>();
        Map<String, Integer> laneCountByGroup = new HashMap<>();

        for (Map.Entry<String, List<ScheduleTimelineItem>> entry : byGroup.entrySet()) {
            List<Instant> laneEnds = new ArrayList<>();
            List<ScheduleTimelineItem> sorted = entry.getValue().stream()
                    .sorted(Comparator.comparing(ScheduleTimelineItem::scheduledAt)
                            .thenComparing(ScheduleTimelineItem::estimatedEndAt))
                    .toList();
            for (ScheduleTimelineItem item : sorted) {
                int laneIndex = firstFreeLane(laneEnds, item.scheduledAt());
                if (laneIndex == laneEnds.size()) {
                    laneEnds.add(item.estimatedEndAt());
                } else {
                    laneEnds.set(laneIndex, item.estimatedEndAt());
                }
                laneByItem.put(item.itemId(), laneIndex);
            }
            laneCountByGroup.put(entry.getKey(), Math.max(1, laneEnds.size()));
        }

        return items.stream()
                .map(item -> {
                    int conflictCount = conflictsByJob.getOrDefault(item.scheduledJobId(), item.blockingConflictCount());
                    return copyItem(item,
                            item.warnings(),
                            item.severity(),
                            item.resourceRequirements(),
                            laneByItem.getOrDefault(item.itemId(), 0),
                            laneCountByGroup.getOrDefault(item.groupId(), 1),
                            conflictCount,
                            conflictCount > 0 ? "Есть конфликт расписания или ресурсов" : item.actionAvailabilityReason());
                })
                .toList();
    }

    private int firstFreeLane(List<Instant> laneEnds, Instant scheduledAt) {
        for (int index = 0; index < laneEnds.size(); index++) {
            Instant endAt = laneEnds.get(index);
            if (endAt == null || !endAt.isAfter(scheduledAt)) {
                return index;
            }
        }
        return laneEnds.size();
    }

    private ScheduleTimelineItem copyItem(ScheduleTimelineItem item,
                                          List<ScheduleWarning> warnings,
                                          String severity,
                                          List<ScheduleResourceRequirementResponse> resourceRequirements,
                                          int laneIndex,
                                          int laneCount,
                                          int blockingConflictCount,
                                          String actionAvailabilityReason) {
        return new ScheduleTimelineItem(
                item.itemId(),
                item.scheduledJobId(),
                item.executionId(),
                item.name(),
                item.description(),
                item.groupId(),
                item.targetType(),
                item.targetName(),
                item.handlerClass(),
                item.executionMode(),
                item.triggerType(),
                item.triggerLabel(),
                item.scheduledAt(),
                item.estimatedEndAt(),
                item.localStart(),
                item.localEnd(),
                item.estimatedDurationMs(),
                item.durationEstimated(),
                item.status(),
                item.enabled(),
                severity,
                warnings,
                item.actions(),
                resourceRequirements,
                laneIndex,
                laneCount,
                blockingConflictCount,
                actionAvailabilityReason
        );
    }

    private List<ScheduleTimelineGroup> groups(List<ScheduleTimelineItem> items) {
        Map<String, List<ScheduleTimelineItem>> byGroup = items.stream()
                .collect(Collectors.groupingBy(ScheduleTimelineItem::groupId, LinkedHashMap::new, Collectors.toList()));
        return byGroup.entrySet().stream()
                .map(entry -> new ScheduleTimelineGroup(
                        entry.getKey(),
                        groupLabel(entry.getKey()),
                        entry.getValue().stream()
                                .map(item -> item.targetType() == null ? null : item.targetType().name())
                                .filter(Objects::nonNull)
                                .findFirst()
                                .orElse("OTHER"),
                        (int) entry.getValue().stream().map(ScheduleTimelineItem::scheduledJobId).distinct().count(),
                        entry.getValue().size(),
                        entry.getValue()
                ))
                .sorted(Comparator.comparingInt(group -> groupOrder(group.id())))
                .toList();
    }

    private List<ScheduleTimelineInterval> intervals(List<ScheduleTimelineItem> items,
                                                     List<ScheduleTimelineConflict> conflicts,
                                                     TimelineQuery query) {
        List<ScheduleTimelineInterval> intervals = new ArrayList<>();
        Duration bucket = Duration.ofMinutes(query.bucketMinutes());
        Instant cursor = query.from();
        while (cursor.isBefore(query.to())) {
            Instant bucketEnd = cursor.plus(bucket).isAfter(query.to()) ? query.to() : cursor.plus(bucket);
            Instant bucketStart = cursor;
            List<ScheduleTimelineItem> bucketItems = items.stream()
                    .filter(item -> withinWindow(item.scheduledAt(), bucketStart, bucketEnd))
                    .toList();
            List<ScheduleTimelineConflict> bucketConflicts = conflicts.stream()
                    .filter(conflict -> withinWindow(conflict.conflictAt(), bucketStart, bucketEnd))
                    .toList();
            intervals.add(new ScheduleTimelineInterval(
                    bucketStart,
                    bucketEnd,
                    formatLocal(bucketStart, query.zone()),
                    formatLocal(bucketEnd, query.zone()),
                    bucketItems.size(),
                    bucketConflicts.size(),
                    intervalSeverity(bucketItems, bucketConflicts),
                    bucketItems.stream().map(ScheduleTimelineItem::itemId).toList()
            ));
            cursor = bucketEnd;
        }
        return intervals;
    }

    private List<ScheduleTimelineResourceUtilization> resourceUtilization(List<ScheduleTimelineItem> items,
                                                                          TimelineQuery query) {
        List<ScheduleTimelineResourceUtilization> utilization = new ArrayList<>();
        Duration bucket = Duration.ofMinutes(query.bucketMinutes());
        Instant cursor = query.from();
        while (cursor.isBefore(query.to())) {
            Instant bucketEnd = cursor.plus(bucket).isAfter(query.to()) ? query.to() : cursor.plus(bucket);
            Instant bucketStart = cursor;
            int active = (int) items.stream()
                    .filter(item -> item.scheduledAt().isBefore(bucketEnd) && item.estimatedEndAt().isAfter(bucketStart))
                    .count();
            double percent = (active * 100.0) / DEFAULT_WORKER_CAPACITY;
            utilization.add(new ScheduleTimelineResourceUtilization(
                    "worker-pool-" + bucketStart.toEpochMilli(),
                    "Пул обработчиков",
                    "WORKER",
                    bucketStart,
                    bucketEnd,
                    round(percent),
                    active,
                    DEFAULT_WORKER_CAPACITY,
                    true,
                    utilizationSeverity(percent)
            ));
            cursor = bucketEnd;
        }
        return utilization;
    }

    private ScheduleTimelineFilterOptions filterOptions(List<ScheduledJob> jobs) {
        return new ScheduleTimelineFilterOptions(
                Stream.of(JobStatus.values()).map(Enum::name).toList(),
                jobs.stream().map(ScheduledJob::getHandlerClass).filter(this::hasText).distinct().sorted().toList(),
                Stream.of(JobTriggerType.values()).map(Enum::name).toList(),
                Stream.of(ScheduleTargetType.values()).map(Enum::name).toList(),
                jobs.stream().map(ScheduledJob::getProjectId).filter(Objects::nonNull).map(UUID::toString).distinct().sorted().toList()
        );
    }

    private ScheduleTimelineSummary summary(List<ScheduledJob> filteredJobs,
                                            List<ScheduleTimelineItem> items,
                                            List<ScheduleTimelineConflict> conflicts) {
        int warningCount = (int) items.stream().filter(item -> "warning".equals(item.severity())).count();
        int criticalCount = (int) items.stream().filter(item -> "critical".equals(item.severity())).count();
        return new ScheduleTimelineSummary(
                filteredJobs.size(),
                (int) filteredJobs.stream().filter(ScheduledJob::isEnabled).count(),
                items.size(),
                conflicts.size(),
                warningCount,
                criticalCount
        );
    }

    private TimelineQuery resolveQuery(Instant from,
                                       Instant to,
                                       String timeZone,
                                       Integer bucketMinutes,
                                       List<JobStatus> statuses,
                                       String handler,
                                       List<JobTriggerType> triggerTypes,
                                       Boolean enabled,
                                       UUID projectId,
                                       List<ScheduleTargetType> targetTypes,
                                       String query) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Параметры from и to обязательны");
        }
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("Параметр from должен быть раньше to");
        }
        Duration duration = Duration.between(from, to);
        if (duration.compareTo(MAX_WINDOW) > 0) {
            throw new IllegalArgumentException("Окно ленты расписания не должно превышать 31 день");
        }
        ZoneId zone = calculationService.resolveZone(timeZone);
        int normalizedBucket = normalizeBucket(bucketMinutes, duration);
        return new TimelineQuery(
                from,
                to,
                zone,
                normalizedBucket,
                statuses == null ? List.of() : List.copyOf(statuses),
                normalize(handler),
                triggerTypes == null ? List.of() : List.copyOf(triggerTypes),
                enabled,
                projectId,
                targetTypes == null ? List.of() : List.copyOf(targetTypes),
                normalize(query),
                clock.instant()
        );
    }

    private boolean matchesJob(ScheduledJob job, TimelineQuery query) {
        if (query.enabled() != null && job.isEnabled() != query.enabled()) {
            return false;
        }
        if (query.projectId() != null && !query.projectId().equals(job.getProjectId())) {
            return false;
        }
        if (!query.triggerTypes().isEmpty() && !query.triggerTypes().contains(job.getTriggerType())) {
            return false;
        }
        if (!query.targetTypes().isEmpty() && !query.targetTypes().contains(job.getTargetType())) {
            return false;
        }
        if (hasText(query.handler()) && (job.getHandlerClass() == null
                || !job.getHandlerClass().toLowerCase(Locale.ROOT).contains(query.handler()))) {
            return false;
        }
        return !hasText(query.query()) || matchesQuery(job, query.query());
    }

    private boolean matchesStatus(ScheduleTimelineItem item, List<JobStatus> statuses) {
        return statuses == null || statuses.isEmpty() || statuses.contains(item.status());
    }

    private boolean matchesQuery(ScheduledJob job, String query) {
        return Stream.of(job.getName(), job.getDescription(), job.getHandlerClass(), job.getTargetName(), job.getPipelineName(), job.getOwner())
                .filter(Objects::nonNull)
                .map(value -> value.toLowerCase(Locale.ROOT))
                .anyMatch(value -> value.contains(query));
    }

    private int normalizeBucket(Integer bucketMinutes, Duration duration) {
        int value;
        if (bucketMinutes == null || bucketMinutes <= 0) {
            if (duration.compareTo(Duration.ofHours(6)) <= 0) {
                value = 15;
            } else if (duration.compareTo(Duration.ofDays(2)) <= 0) {
                value = 60;
            } else if (duration.compareTo(Duration.ofDays(7)) <= 0) {
                value = 360;
            } else {
                value = 1_440;
            }
        } else {
            value = bucketMinutes;
        }
        return Math.max(15, Math.min(1_440, value));
    }

    private String groupId(ScheduledJob job) {
        if (job.getTargetType() != null) {
            return job.getTargetType().name();
        }
        if (hasText(job.getPipelineName())) {
            return "PIPELINE";
        }
        return "OTHER";
    }

    private String groupLabel(String groupId) {
        return switch (groupId) {
            case "AGENT" -> "Агенты";
            case "PIPELINE" -> "Пайплайны";
            case "TMS" -> "TMS";
            case "KNOWLEDGE" -> "База знаний";
            case "MAINTENANCE" -> "Обслуживание";
            case "INTEGRATION" -> "Интеграции";
            default -> "Другие";
        };
    }

    private int groupOrder(String groupId) {
        return switch (groupId) {
            case "AGENT" -> 0;
            case "PIPELINE" -> 1;
            case "TMS" -> 2;
            case "KNOWLEDGE" -> 3;
            case "MAINTENANCE" -> 4;
            case "INTEGRATION" -> 5;
            default -> 6;
        };
    }

    private String effectiveTargetName(ScheduledJob job) {
        if (hasText(job.getTargetName())) {
            return job.getTargetName();
        }
        if (hasText(job.getPipelineName())) {
            return job.getPipelineName();
        }
        return null;
    }

    private String handlerClass(ScheduledJob job, JobExecution execution) {
        if (execution != null && hasText(execution.getHandlerClass())) {
            return execution.getHandlerClass();
        }
        return job.getHandlerClass();
    }

    private String triggerLabel(ScheduledJob job) {
        if (JobTriggerType.CRON.equals(job.getTriggerType())) {
            return "Расписание " + Optional.ofNullable(job.getCronExpression()).orElse("");
        }
        if (JobTriggerType.INTERVAL.equals(job.getTriggerType())) {
            return "Интервал каждые " + humanDuration(job.getIntervalMs());
        }
        if (JobTriggerType.ONE_TIME.equals(job.getTriggerType())) {
            return "Однократно";
        }
        if (JobTriggerType.EVENT.equals(job.getTriggerType())) {
            return "По событию";
        }
        return "Неизвестный триггер";
    }

    private List<ScheduleTimelineItemAction> actions(JobStatus status, boolean enabled) {
        return List.of(
                new ScheduleTimelineItemAction("run_now", "Запустить", enabled && !JobStatus.RUNNING.equals(status), enabled ? null : "Расписание выключено"),
                new ScheduleTimelineItemAction("cancel", "Отменить", JobStatus.RUNNING.equals(status), JobStatus.RUNNING.equals(status) ? null : "Можно отменить только выполняющееся задание"),
                new ScheduleTimelineItemAction("toggle", enabled ? "Выключить" : "Включить", true, null),
                new ScheduleTimelineItemAction("details", "Детали", true, null)
        );
    }

    private String severity(JobStatus status, List<ScheduleWarning> warnings) {
        if (JobStatus.FAILED.equals(status) || JobStatus.CANCELLED.equals(status)
                || warnings.stream().anyMatch(warning -> "critical".equals(warning.severity()))) {
            return "critical";
        }
        if (JobStatus.WARNING.equals(status) || warnings.stream().anyMatch(warning -> "warning".equals(warning.severity()))) {
            return "warning";
        }
        if (JobStatus.COMPLETED.equals(status)) {
            return "success";
        }
        return "info";
    }

    private String intervalSeverity(List<ScheduleTimelineItem> items, List<ScheduleTimelineConflict> conflicts) {
        if (items.stream().anyMatch(item -> "critical".equals(item.severity()))
                || conflicts.stream().anyMatch(conflict -> "critical".equals(conflict.severity()))) {
            return "critical";
        }
        if (!conflicts.isEmpty() || items.stream().anyMatch(item -> "warning".equals(item.severity()))) {
            return "warning";
        }
        if (!items.isEmpty()) {
            return "info";
        }
        return "neutral";
    }

    private String utilizationSeverity(double percent) {
        if (percent >= 100.0) {
            return "critical";
        }
        if (percent >= 75.0) {
            return "warning";
        }
        return "success";
    }

    private Instant executionTime(JobExecution execution) {
        if (execution == null) {
            return null;
        }
        return execution.getScheduledAt() != null ? execution.getScheduledAt() : execution.getStartedAt();
    }

    private boolean withinWindow(Instant timestamp, Instant start, Instant end) {
        return timestamp != null && !timestamp.isBefore(start) && timestamp.isBefore(end);
    }

    private String formatLocal(Instant instant, ZoneId zone) {
        return LOCAL_FORMAT.format(ZonedDateTime.ofInstant(instant, zone));
    }

    private long percentile(List<Long> values, double percentile) {
        List<Long> sorted = values.stream().filter(Objects::nonNull).sorted().toList();
        if (sorted.isEmpty()) {
            return DEFAULT_DURATION_MS;
        }
        int index = (int) Math.ceil(percentile * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    private String humanDuration(Long millis) {
        if (millis == null || millis <= 0) {
            return "неизвестно";
        }
        if (millis < 60_000) {
            return millis / 1_000 + " сек";
        }
        if (millis < 3_600_000) {
            return millis / 60_000 + " мин";
        }
        return millis / 3_600_000 + " ч";
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record DurationEstimate(long durationMs, boolean estimated) {
    }

    private record TimelineQuery(
            Instant from,
            Instant to,
            ZoneId zone,
            int bucketMinutes,
            List<JobStatus> statuses,
            String handler,
            List<JobTriggerType> triggerTypes,
            Boolean enabled,
            UUID projectId,
            List<ScheduleTargetType> targetTypes,
            String query,
            Instant now
    ) {
    }
}
