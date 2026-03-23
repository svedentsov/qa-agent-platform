package com.example.ragollama.tms.agent.application.service;

import com.example.ragollama.tms.agent.domain.entity.AgentCoverageMatrix;
import com.example.ragollama.tms.agent.domain.repository.AgentCoverageMatrixRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления покрытием агентов.
 * <p>
 * Отвечает за:
 * - Сохранение и обновление записей покрытия
 * - Получение агрегированных данных о покрытии
 * - Управление историей покрытия
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentCoverageService {

    private final AgentCoverageMatrixRepository repository;

    /**
     * Массовое сохранение покрытия.
     *
     * @param agentName    имя агента
     * @param projectId    ID проекта
     * @param coverageType тип покрытия
     * @param coverageData карта ключ -> (count, percentage)
     * @return количество сохраненных записей
     */
    public Mono<Long> saveBatchCoverage(
            String agentName,
            UUID projectId,
            AgentCoverageMatrix.CoverageType coverageType,
            Map<String, CoverageData> coverageData) {

        if (coverageData == null || coverageData.isEmpty()) {
            return Mono.just(0L);
        }

        log.debug("Batch saving coverage: agent={}, project={}, type={}, entries={}",
                agentName, projectId, coverageType, coverageData.size());

        // Сначала деактивируем старые записи этого типа
        return repository.deactivateByAgentNameAndProjectIdAndCoverageType(agentName, projectId, coverageType.name())
                .then(Flux.fromIterable(coverageData.entrySet())
                        .flatMap(entry -> {
                            String key = entry.getKey();
                            CoverageData data = entry.getValue();
                            return saveCoverage(agentName, projectId, coverageType, key, data.testCasesCount(), data.coveragePercentage());
                        })
                        .count());
    }

    /**
     * Получить всё покрытие проекта.
     *
     * @param projectId ID проекта
     * @return список всех активных записей
     */
    public Flux<AgentCoverageMatrix> getProjectCoverage(UUID projectId) {
        return repository.findAllByProjectIdAndIsActiveTrue(projectId);
    }

    // ==================== Private Methods ====================

    private Mono<AgentCoverageMatrix> saveCoverage(
            String agentName,
            UUID projectId,
            AgentCoverageMatrix.CoverageType coverageType,
            String coverageKey,
            int testCasesCount,
            double coveragePercentage) {

        log.debug("Saving coverage: agent={}, project={}, type={}, key={}, count={}, percent={}",
                agentName, projectId, coverageType, coverageKey, testCasesCount, coveragePercentage);

        return repository.findByAgentNameAndProjectIdAndCoverageTypeAndCoverageKey(
                        agentName, projectId, coverageType.name(), coverageKey)
                .flatMap(existing -> updateExistingCoverage(existing, testCasesCount, coveragePercentage))
                .switchIfEmpty(createNewCoverage(agentName, projectId, coverageType, coverageKey, testCasesCount, coveragePercentage));
    }

    private Mono<AgentCoverageMatrix> updateExistingCoverage(
            AgentCoverageMatrix existing,
            int testCasesCount,
            double coveragePercentage) {

        existing.setTestCasesCount(testCasesCount);
        existing.setCoveragePercentage(coveragePercentage);
        existing.setLastActivityAt(OffsetDateTime.now());
        existing.setIsActive(true);
        existing.setUpdatedAt(OffsetDateTime.now());

        return repository.save(existing);
    }

    private Mono<AgentCoverageMatrix> createNewCoverage(
            String agentName,
            UUID projectId,
            AgentCoverageMatrix.CoverageType coverageType,
            String coverageKey,
            int testCasesCount,
            double coveragePercentage) {

        OffsetDateTime now = OffsetDateTime.now();

        AgentCoverageMatrix coverage = AgentCoverageMatrix.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .projectId(projectId)
                .coverageType(coverageType.name())
                .coverageKey(coverageKey)
                .testCasesCount(testCasesCount)
                .coveragePercentage(coveragePercentage)
                .lastActivityAt(now)
                .isActive(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return repository.save(coverage);
    }

    /**
     * Данные о покрытии для массового сохранения.
     */
    public record CoverageData(int testCasesCount, double coveragePercentage) {
        public static CoverageData of(int testCasesCount, double coveragePercentage) {
            return new CoverageData(testCasesCount, coveragePercentage);
        }
    }
}
