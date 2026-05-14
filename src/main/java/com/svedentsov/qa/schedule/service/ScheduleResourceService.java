package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleResourcePoolResponse;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementRequest;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementResponse;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineConflict;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineItem;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineResourceUtilization;
import com.svedentsov.qa.schedule.entity.ScheduleResourcePool;
import com.svedentsov.qa.schedule.entity.ScheduledJobResourceRequirement;
import com.svedentsov.qa.schedule.repository.ScheduleResourcePoolRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobResourceRequirementRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ScheduleResourceService {

    public static final String DEFAULT_WORKER_POOL_CODE = "WORKER_POOL";
    private static final int DEFAULT_WORKER_CAPACITY = 4;
    private static final double DEFAULT_WARNING_THRESHOLD = 75.0;
    private static final double DEFAULT_CRITICAL_THRESHOLD = 100.0;
    private static final int DEFAULT_CONFLICT_LIMIT = 300;

    private final ScheduleResourcePoolRepository poolRepository;
    private final ScheduledJobResourceRequirementRepository requirementRepository;

    public ScheduleResourceService(ScheduleResourcePoolRepository poolRepository,
                                   ScheduledJobResourceRequirementRepository requirementRepository) {
        this.poolRepository = poolRepository;
        this.requirementRepository = requirementRepository;
    }

    public Mono<ResourceSnapshot> loadSnapshot() {
        Mono<List<ScheduleResourcePool>> pools = poolRepository.findAllByEnabledTrue()
                .collectList()
                .map(values -> values.isEmpty() ? defaultPools() : values);
        Mono<List<ScheduledJobResourceRequirement>> requirements = requirementRepository.findAll()
                .collectList();
        return Mono.zip(pools, requirements)
                .map(tuple -> snapshot(tuple.getT1(), tuple.getT2()));
    }

    public Mono<List<ScheduleResourcePoolResponse>> listPools() {
        return poolRepository.findAllByEnabledTrue()
                .collectList()
                .map(values -> values.isEmpty() ? defaultPools() : values)
                .map(values -> values.stream()
                        .sorted(Comparator.comparing(ScheduleResourcePool::getCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                        .map(this::toPoolResponse)
                        .toList());
    }

    public Mono<List<ScheduleResourceRequirementResponse>> requirementsForJob(Long scheduledJobId) {
        if (scheduledJobId == null) {
            return Mono.error(new IllegalArgumentException("scheduledJobId is required"));
        }
        return loadSnapshot()
                .map(snapshot -> requirementsForJob(scheduledJobId, snapshot));
    }

    public Mono<List<ScheduleResourceRequirementResponse>> replaceRequirements(Long scheduledJobId,
                                                                               List<ScheduleResourceRequirementRequest> requests) {
        if (scheduledJobId == null) {
            return Mono.error(new IllegalArgumentException("scheduledJobId is required"));
        }
        List<ScheduleResourceRequirementRequest> safeRequests = requests == null ? List.of() : requests;
        return loadSnapshot()
                .flatMap(snapshot -> {
                    List<ScheduledJobResourceRequirement> entities = toEntities(scheduledJobId, safeRequests, snapshot);
                    return requirementRepository.deleteAllByScheduledJobId(scheduledJobId)
                            .thenMany(Flux.fromIterable(entities))
                            .flatMap(requirementRepository::save)
                            .collectList()
                            .map(saved -> saved.stream()
                                    .map(requirement -> toRequirementResponse(requirement, snapshot.pool(requirement.getResourceCode())))
                                    .toList());
                });
    }

    public List<ScheduleResourceRequirementResponse> requirementsForItem(ScheduleTimelineItem item,
                                                                         ResourceSnapshot snapshot) {
        if (item == null) {
            return List.of();
        }
        return requirementsForJob(item.scheduledJobId(), snapshot);
    }

    public ResourceAnalysis analyze(List<ScheduleTimelineItem> items,
                                    Instant from,
                                    Instant to,
                                    int bucketMinutes,
                                    ResourceSnapshot snapshot) {
        if (items == null || items.isEmpty() || from == null || to == null || !from.isBefore(to)) {
            return new ResourceAnalysis(List.of(), List.of());
        }
        ResourceSnapshot effectiveSnapshot = snapshot == null ? defaultSnapshot() : snapshot;
        Duration bucket = Duration.ofMinutes(Math.max(15, bucketMinutes));
        List<ScheduleTimelineResourceUtilization> utilization = new ArrayList<>();
        List<ScheduleTimelineConflict> conflicts = new ArrayList<>();
        Instant cursor = from;

        while (cursor.isBefore(to)) {
            Instant bucketStart = cursor;
            Instant bucketEnd = cursor.plus(bucket).isAfter(to) ? to : cursor.plus(bucket);
            for (ScheduleResourcePool pool : effectiveSnapshot.pools()) {
                List<ItemResourceUsage> activeUsages = activeUsages(items, pool.getCode(), bucketStart, bucketEnd);
                if (activeUsages.isEmpty()) {
                    continue;
                }
                int activeItems = (int) activeUsages.stream()
                        .map(usage -> usage.item().itemId())
                        .distinct()
                        .count();
                int capacity = capacity(pool);
                int usedUnits = activeUsages.stream()
                        .mapToInt(usage -> Math.max(1, usage.requirement().requiredUnits()))
                        .sum();
                double percent = (usedUnits * 100.0) / capacity;
                boolean exclusiveContention = activeUsages.stream()
                        .anyMatch(usage -> "EXCLUSIVE".equalsIgnoreCase(usage.requirement().usageMode()))
                        && activeItems > 1;
                String severity = utilizationSeverity(percent, pool, exclusiveContention);
                List<String> itemIds = activeUsages.stream()
                        .map(usage -> usage.item().itemId())
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();

                utilization.add(new ScheduleTimelineResourceUtilization(
                        "resource-" + pool.getCode() + "-" + bucketStart.toEpochMilli(),
                        pool.getCode(),
                        pool.getName(),
                        pool.getType(),
                        bucketStart,
                        bucketEnd,
                        round(percent),
                        usedUnits,
                        Math.max(0, capacity - usedUnits),
                        activeItems,
                        capacity,
                        warningThreshold(pool),
                        true,
                        severity,
                        itemIds
                ));

                if (("warning".equals(severity) || "critical".equals(severity))
                        && conflicts.size() < DEFAULT_CONFLICT_LIMIT) {
                    conflicts.add(resourceConflict(pool, activeUsages, bucketStart, bucketEnd, percent, severity,
                            exclusiveContention));
                }
            }
            cursor = bucketEnd;
        }

        return new ResourceAnalysis(utilization, conflicts);
    }

    public List<ScheduleResourceRequirementResponse> requirementsForJob(Long scheduledJobId,
                                                                        ResourceSnapshot snapshot) {
        ResourceSnapshot effectiveSnapshot = snapshot == null ? defaultSnapshot() : snapshot;
        List<ScheduledJobResourceRequirement> requirements = effectiveSnapshot.requirementsByJobId()
                .getOrDefault(scheduledJobId, List.of());
        if (requirements.isEmpty()) {
            ScheduleResourcePool defaultPool = effectiveSnapshot.pool(DEFAULT_WORKER_POOL_CODE);
            return List.of(new ScheduleResourceRequirementResponse(
                    null,
                    scheduledJobId,
                    DEFAULT_WORKER_POOL_CODE,
                    defaultPool.getName(),
                    defaultPool.getType(),
                    1,
                    "SHARED",
                    "default"
            ));
        }
        return requirements.stream()
                .map(requirement -> toRequirementResponse(requirement, effectiveSnapshot.pool(requirement.getResourceCode())))
                .toList();
    }

    public static ResourceSnapshot defaultSnapshot() {
        return snapshot(defaultPools(), List.of());
    }

    private List<ItemResourceUsage> activeUsages(List<ScheduleTimelineItem> items,
                                                 String resourceCode,
                                                 Instant bucketStart,
                                                 Instant bucketEnd) {
        return items.stream()
                .filter(item -> item.scheduledAt() != null && item.estimatedEndAt() != null)
                .filter(item -> item.scheduledAt().isBefore(bucketEnd) && item.estimatedEndAt().isAfter(bucketStart))
                .flatMap(item -> item.resourceRequirements().stream()
                        .filter(requirement -> sameCode(resourceCode, requirement.resourceCode()))
                        .map(requirement -> new ItemResourceUsage(item, requirement)))
                .toList();
    }

    private ScheduleTimelineConflict resourceConflict(ScheduleResourcePool pool,
                                                      List<ItemResourceUsage> usages,
                                                      Instant start,
                                                      Instant end,
                                                      double percent,
                                                      String severity,
                                                      boolean exclusiveContention) {
        List<ScheduleTimelineItem> activeItems = usages.stream()
                .map(ItemResourceUsage::item)
                .distinct()
                .toList();
        List<Long> jobIds = activeItems.stream()
                .map(ScheduleTimelineItem::scheduledJobId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<String> names = activeItems.stream()
                .map(ScheduleTimelineItem::name)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        String conflictType = resourceConflictType(pool, percent, exclusiveContention);
        String recommendation = switch (conflictType) {
            case "RESOURCE_EXCLUSIVE" -> "move_exclusive_resource_runs";
            case "RESOURCE_CAPACITY" -> "increase_capacity_or_stagger";
            default -> "watch_or_stagger_start_time";
        };
        String reason = switch (conflictType) {
            case "RESOURCE_EXCLUSIVE" -> "Эксклюзивный ресурс занят несколькими заданиями: " + pool.getName();
            case "RESOURCE_CAPACITY" -> "Превышена емкость ресурса: " + pool.getName();
            default -> "Ресурс близок к насыщению: " + pool.getName();
        };
        return new ScheduleTimelineConflict(
                conflictType + "-" + pool.getCode() + "-" + start.toEpochMilli(),
                start,
                start,
                end,
                reason,
                severity,
                null,
                pool.getCode(),
                jobIds,
                names,
                round(percent),
                recommendation,
                conflictType,
                List.of(pool.getCode()),
                activeItems.size(),
                Duration.between(start, end).toMillis(),
                recommendation,
                humanResourceRecommendation(conflictType, pool.getName())
        );
    }

    private String resourceConflictType(ScheduleResourcePool pool, double percent, boolean exclusiveContention) {
        if (exclusiveContention) {
            return "RESOURCE_EXCLUSIVE";
        }
        if (percent >= criticalThreshold(pool)) {
            return "RESOURCE_CAPACITY";
        }
        return "RESOURCE_SATURATION";
    }

    private String humanResourceRecommendation(String conflictType, String resourceName) {
        return switch (conflictType) {
            case "RESOURCE_EXCLUSIVE" -> "Разнесите задания, которым нужен эксклюзивный ресурс " + resourceName;
            case "RESOURCE_CAPACITY" -> "Разнесите запуски или увеличьте емкость ресурса " + resourceName;
            default -> "Наблюдайте за ресурсом " + resourceName + " или разнесите ближайшие запуски";
        };
    }

    private List<ScheduledJobResourceRequirement> toEntities(Long scheduledJobId,
                                                             List<ScheduleResourceRequirementRequest> requests,
                                                             ResourceSnapshot snapshot) {
        Map<String, ScheduleResourceRequirementRequest> byCode = new LinkedHashMap<>();
        for (ScheduleResourceRequirementRequest request : requests) {
            String code = normalizeCode(request.resourceCode());
            if (code == null) {
                throw new IllegalArgumentException("resourceCode is required");
            }
            if (!snapshot.hasPool(code)) {
                throw new IllegalArgumentException("Unknown schedule resource: " + code);
            }
            int requiredUnits = request.requiredUnits() == null ? 1 : request.requiredUnits();
            if (requiredUnits <= 0) {
                throw new IllegalArgumentException("requiredUnits must be positive");
            }
            byCode.put(code, request);
        }
        Instant now = Instant.now();
        return byCode.entrySet().stream()
                .map(entry -> {
                    ScheduleResourceRequirementRequest request = entry.getValue();
                    ScheduledJobResourceRequirement requirement = new ScheduledJobResourceRequirement();
                    requirement.setScheduledJobId(scheduledJobId);
                    requirement.setResourceCode(entry.getKey());
                    requirement.setRequiredUnits(request.requiredUnits() == null ? 1 : request.requiredUnits());
                    requirement.setUsageMode(usageMode(request.usageMode()));
                    requirement.setNotes(trimToNull(request.notes()));
                    requirement.setCreatedAt(now);
                    requirement.setUpdatedAt(now);
                    return requirement;
                })
                .toList();
    }

    private ScheduleResourcePoolResponse toPoolResponse(ScheduleResourcePool pool) {
        return new ScheduleResourcePoolResponse(
                pool.getId(),
                pool.getCode(),
                pool.getName(),
                pool.getType(),
                capacity(pool),
                warningThreshold(pool),
                criticalThreshold(pool),
                pool.isEnabled(),
                pool.getCreatedAt(),
                pool.getUpdatedAt()
        );
    }

    private ScheduleResourceRequirementResponse toRequirementResponse(ScheduledJobResourceRequirement requirement,
                                                                      ScheduleResourcePool pool) {
        return new ScheduleResourceRequirementResponse(
                requirement.getId(),
                requirement.getScheduledJobId(),
                requirement.getResourceCode(),
                pool.getName(),
                pool.getType(),
                Math.max(1, requirement.getRequiredUnits() == null ? 1 : requirement.getRequiredUnits()),
                usageMode(requirement.getUsageMode()),
                requirement.getNotes()
        );
    }

    private String utilizationSeverity(double percent, ScheduleResourcePool pool, boolean exclusiveContention) {
        if (exclusiveContention || percent >= criticalThreshold(pool)) {
            return "critical";
        }
        if (percent >= warningThreshold(pool)) {
            return "warning";
        }
        return "success";
    }

    private static ResourceSnapshot snapshot(List<ScheduleResourcePool> pools,
                                             List<ScheduledJobResourceRequirement> requirements) {
        List<ScheduleResourcePool> safePools = pools == null || pools.isEmpty() ? defaultPools() : List.copyOf(pools);
        Map<String, ScheduleResourcePool> poolsByCode = safePools.stream()
                .filter(pool -> pool.getCode() != null && !pool.getCode().isBlank())
                .collect(Collectors.toMap(pool -> normalizeCode(pool.getCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<Long, List<ScheduledJobResourceRequirement>> requirementsByJob = (requirements == null ? List.<ScheduledJobResourceRequirement>of() : requirements)
                .stream()
                .filter(requirement -> requirement.getScheduledJobId() != null)
                .filter(requirement -> normalizeCode(requirement.getResourceCode()) != null)
                .collect(Collectors.groupingBy(
                        ScheduledJobResourceRequirement::getScheduledJobId,
                        LinkedHashMap::new,
                        Collectors.mapping(ScheduleResourceService::normalizeRequirement, Collectors.toList())
                ));
        return new ResourceSnapshot(safePools, poolsByCode, requirementsByJob);
    }

    private static ScheduledJobResourceRequirement normalizeRequirement(ScheduledJobResourceRequirement source) {
        ScheduledJobResourceRequirement requirement = new ScheduledJobResourceRequirement();
        requirement.setId(source.getId());
        requirement.setScheduledJobId(source.getScheduledJobId());
        requirement.setResourceCode(normalizeCode(source.getResourceCode()));
        requirement.setRequiredUnits(source.getRequiredUnits() == null || source.getRequiredUnits() <= 0 ? 1 : source.getRequiredUnits());
        requirement.setUsageMode(usageMode(source.getUsageMode()));
        requirement.setNotes(source.getNotes());
        requirement.setCreatedAt(source.getCreatedAt());
        requirement.setUpdatedAt(source.getUpdatedAt());
        return requirement;
    }

    private static List<ScheduleResourcePool> defaultPools() {
        return List.of(
                defaultPool(DEFAULT_WORKER_POOL_CODE, "Пул обработчиков", "WORKER", DEFAULT_WORKER_CAPACITY, 75, 100),
                defaultPool("GPU_POOL", "Пул GPU", "GPU", 1, 75, 100),
                defaultPool("VECTOR_DB_PROD", "Векторная БД (прод)", "VECTOR_DB", 10, 75, 90)
        );
    }

    private static ScheduleResourcePool defaultPool(String code,
                                                    String name,
                                                    String type,
                                                    int capacity,
                                                    double warningThreshold,
                                                    double criticalThreshold) {
        ScheduleResourcePool pool = new ScheduleResourcePool();
        pool.setCode(code);
        pool.setName(name);
        pool.setType(type);
        pool.setCapacityUnits(capacity);
        pool.setWarningThresholdPercent(warningThreshold);
        pool.setCriticalThresholdPercent(criticalThreshold);
        pool.setEnabled(true);
        return pool;
    }

    private static int capacity(ScheduleResourcePool pool) {
        return Math.max(1, pool.getCapacityUnits() == null ? 1 : pool.getCapacityUnits());
    }

    private static double warningThreshold(ScheduleResourcePool pool) {
        return pool.getWarningThresholdPercent() == null ? DEFAULT_WARNING_THRESHOLD : pool.getWarningThresholdPercent();
    }

    private static double criticalThreshold(ScheduleResourcePool pool) {
        return pool.getCriticalThresholdPercent() == null ? DEFAULT_CRITICAL_THRESHOLD : pool.getCriticalThresholdPercent();
    }

    private static String usageMode(String value) {
        String normalized = value == null || value.isBlank() ? "SHARED" : value.trim().toUpperCase(Locale.ROOT);
        if (!"EXCLUSIVE".equals(normalized) && !"SHARED".equals(normalized)) {
            throw new IllegalArgumentException("usageMode must be SHARED or EXCLUSIVE");
        }
        return normalized;
    }

    private static String normalizeCode(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private boolean sameCode(String left, String right) {
        return normalizeCode(left) != null && normalizeCode(left).equals(normalizeCode(right));
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public record ResourceSnapshot(
            List<ScheduleResourcePool> pools,
            Map<String, ScheduleResourcePool> poolsByCode,
            Map<Long, List<ScheduledJobResourceRequirement>> requirementsByJobId
    ) {
        public ResourceSnapshot {
            pools = pools == null ? List.of() : List.copyOf(pools);
            poolsByCode = poolsByCode == null ? Map.of() : Map.copyOf(poolsByCode);
            requirementsByJobId = requirementsByJobId == null ? Map.of() : Map.copyOf(requirementsByJobId);
        }

        public ScheduleResourcePool pool(String code) {
            String normalized = normalizeCode(code);
            ScheduleResourcePool pool = normalized == null ? null : poolsByCode.get(normalized);
            if (pool != null) {
                return pool;
            }
            return poolsByCode.getOrDefault(DEFAULT_WORKER_POOL_CODE, defaultPools().getFirst());
        }

        public boolean hasPool(String code) {
            String normalized = normalizeCode(code);
            return normalized != null && poolsByCode.containsKey(normalized);
        }
    }

    public record ResourceAnalysis(
            List<ScheduleTimelineResourceUtilization> utilization,
            List<ScheduleTimelineConflict> conflicts
    ) {
        public ResourceAnalysis {
            utilization = utilization == null ? List.of() : List.copyOf(utilization);
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }
    }

    private record ItemResourceUsage(
            ScheduleTimelineItem item,
            ScheduleResourceRequirementResponse requirement
    ) {
    }
}
