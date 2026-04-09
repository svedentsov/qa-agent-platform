package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.api.dto.IssueAnalyticsDto;
import com.svedentsov.rag.issues.domain.model.IssueStatus;
import com.svedentsov.rag.issues.domain.repository.IssueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Сервис аналитики и статистики по задачам.
 * Рассчитывает метрики производительности: Cycle Time, MTTR, Throughput.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IssueAnalyticsService {

    private final IssueRepository IssueRepository;

    /**
     * Получить сводную аналитику по проекту.
     */
    public Mono<IssueAnalyticsDto> getProjectAnalytics(UUID projectId, LocalDateTime from, LocalDateTime to) {
        return Mono.zip(
                IssueRepository.countByProjectIdAndStatus(projectId, IssueStatus.OPEN),
                IssueRepository.countByProjectIdAndStatus(projectId, IssueStatus.IN_PROGRESS),
                IssueRepository.countByProjectIdAndStatus(projectId, IssueStatus.RESOLVED),
                IssueRepository.countByProjectIdAndStatus(projectId, IssueStatus.CLOSED),
                IssueRepository.countOverdueByProjectId(projectId)
        ).map(tuple -> IssueAnalyticsDto.builder()
                .openCount(tuple.getT1())
                .inProgressCount(tuple.getT2())
                .resolvedCount(tuple.getT3())
                .closedCount(tuple.getT4())
                .overdueCount(tuple.getT5())
                .periodFrom(from)
                .periodTo(to)
                .build());
    }

    /**
     * Рассчитать среднее время решения задач (MTTR).
     */
    public Mono<Double> calculateAverageResolutionTime(UUID projectId, LocalDateTime from, LocalDateTime to) {
        return IssueRepository.findResolvedBetween(projectId, from, to)
                .map(Issue -> java.time.Duration.between(Issue.getCreatedAt(), Issue.getResolvedAt()).toHours())
                .collectList()
                .filter(list -> !list.isEmpty())
                .map(list -> list.stream().mapToLong(Long::longValue).average().orElse(0.0));
    }

    /**
     * Рассчитать среднее время цикла (Cycle Time).
     */
    public Mono<Double> calculateCycleTime(UUID projectId, LocalDateTime from, LocalDateTime to) {
        return IssueRepository.findClosedBetween(projectId, from, to)
                .map(Issue -> java.time.Duration.between(Issue.getCreatedAt(), Issue.getUpdatedAt()).toHours())
                .collectList()
                .filter(list -> !list.isEmpty())
                .map(list -> list.stream().mapToLong(Long::longValue).average().orElse(0.0));
    }

    /**
     * Рассчитать пропускную способность (Throughput).
     */
    public Mono<Long> calculateThroughput(UUID projectId, LocalDateTime from, LocalDateTime to) {
        return IssueRepository.countClosedBetween(projectId, from, to);
    }
}
