package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleTimelineConflict;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineItem;
import com.svedentsov.qa.schedule.model.JobStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

@Service
public class ScheduleTimelineConflictDetector {

    public List<ScheduleTimelineConflict> detect(List<ScheduleTimelineItem> items, int limit) {
        if (items == null || items.size() < 2) {
            return List.of();
        }
        int max = limit <= 0 ? 200 : limit;
        List<ScheduleTimelineItem> sorted = items.stream()
                .sorted(Comparator.comparing(ScheduleTimelineItem::scheduledAt))
                .toList();
        List<ScheduleTimelineConflict> conflicts = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (int i = 0; i < sorted.size(); i++) {
            ScheduleTimelineItem left = sorted.get(i);
            for (int j = i + 1; j < sorted.size(); j++) {
                ScheduleTimelineItem right = sorted.get(j);
                if (!right.scheduledAt().isBefore(left.estimatedEndAt())) {
                    break;
                }
                if (!overlaps(left, right)) {
                    continue;
                }
                ConflictReason reason = conflictReason(left, right);
                if (reason == null) {
                    continue;
                }
                String key = reason.code() + ":" + left.itemId() + ":" + right.itemId();
                if (!seen.add(key)) {
                    continue;
                }
                conflicts.add(conflict(left, right, reason));
                if (conflicts.size() >= max) {
                    return conflicts;
                }
            }
        }
        return conflicts;
    }

    private ScheduleTimelineConflict conflict(ScheduleTimelineItem left,
                                              ScheduleTimelineItem right,
                                              ConflictReason reason) {
        Instant start = max(left.scheduledAt(), right.scheduledAt());
        Instant end = min(left.estimatedEndAt(), right.estimatedEndAt());
        String severity = critical(left) || critical(right) ? "critical" : "warning";
        List<Long> jobIds = Stream.of(left.scheduledJobId(), right.scheduledJobId())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<String> names = Stream.of(left.name(), right.name())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return new ScheduleTimelineConflict(
                reason.code() + "-" + left.itemId() + "-" + right.itemId(),
                start,
                start,
                end,
                reason.label(),
                severity,
                reason.handlerClass(),
                reason.targetKey(),
                jobIds,
                names,
                200.0,
                recommendation(reason.code()),
                reason.code(),
                List.of(),
                jobIds.size(),
                java.time.Duration.between(start, end).toMillis(),
                recommendation(reason.code()),
                humanRecommendation(reason.code())
        );
    }

    private ConflictReason conflictReason(ScheduleTimelineItem left, ScheduleTimelineItem right) {
        if (sameNonBlank(left.handlerClass(), right.handlerClass())) {
            return new ConflictReason("HANDLER_OVERLAP", "Пересечение по обработчику", left.handlerClass(), null);
        }
        String leftTarget = targetKey(left);
        String rightTarget = targetKey(right);
        if (leftTarget != null && leftTarget.equals(rightTarget)) {
            return new ConflictReason("TARGET_OVERLAP", "Пересечение по целевому объекту", null, leftTarget);
        }
        if (JobStatus.RUNNING.equals(left.status()) || JobStatus.RUNNING.equals(right.status())) {
            return new ConflictReason("RUNNING_OVERLAP", "Пересечение с выполняющимся запуском",
                    sameNonBlank(left.handlerClass(), right.handlerClass()) ? left.handlerClass() : null, null);
        }
        return null;
    }

    private boolean overlaps(ScheduleTimelineItem left, ScheduleTimelineItem right) {
        return left.scheduledAt().isBefore(right.estimatedEndAt()) && right.scheduledAt().isBefore(left.estimatedEndAt());
    }

    private boolean sameNonBlank(String left, String right) {
        return left != null && !left.isBlank() && left.equals(right);
    }

    private String targetKey(ScheduleTimelineItem item) {
        if (item.targetType() == null || item.targetName() == null || item.targetName().isBlank()) {
            return null;
        }
        return item.targetType().name() + ":" + item.targetName();
    }

    private boolean critical(ScheduleTimelineItem item) {
        return JobStatus.FAILED.equals(item.status())
                || JobStatus.CANCELLED.equals(item.status())
                || "critical".equals(item.severity());
    }

    private Instant max(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    private Instant min(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }

    private String recommendation(String reason) {
        return switch (reason) {
            case "HANDLER_OVERLAP" -> "stagger_start_time";
            case "TARGET_OVERLAP" -> "review_schedule";
            case "RUNNING_OVERLAP" -> "check_running_execution";
            default -> "review_schedule";
        };
    }

    private String humanRecommendation(String reason) {
        return switch (reason) {
            case "HANDLER_OVERLAP" -> "Разнесите запуски одного обработчика по времени";
            case "TARGET_OVERLAP" -> "Проверьте расписание задач для одного целевого объекта";
            case "RUNNING_OVERLAP" -> "Проверьте зависший или долгий запуск перед новым стартом";
            default -> "Проверьте расписание конфликтующих задач";
        };
    }

    private record ConflictReason(String code, String label, String handlerClass, String targetKey) {
    }
}
