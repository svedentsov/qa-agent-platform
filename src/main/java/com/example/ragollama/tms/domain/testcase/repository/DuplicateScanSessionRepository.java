package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.DuplicateScanSession;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с сессиями сканирования дубликатов.
 */
@Repository
public interface DuplicateScanSessionRepository extends R2dbcRepository<DuplicateScanSession, UUID> {

    /**
     * Найти все сессии по проекту.
     */
    Flux<DuplicateScanSession> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    /**
     * Найти сессии по статусу.
     */
    Flux<DuplicateScanSession> findAllByStatus(String status);

    /**
     * Найти последнюю сессию по проекту.
     */
    Mono<DuplicateScanSession> findFirstByProjectIdOrderByCreatedAtDesc(UUID projectId);

    /**
     * Найти активные (в процессе) сессии по проекту.
     */
    @Query("SELECT * FROM duplicate_scan_sessions WHERE project_id = :projectId AND status = 'IN_PROGRESS'")
    Flux<DuplicateScanSession> findActiveSessionsByProjectId(@Param("projectId") UUID projectId);

    /**
     * Подсчитать количество сессий по проекту.
     */
    Mono<Long> countByProjectId(UUID projectId);

    /**
     * Найти сессии за период.
     */
    @Query("""
            SELECT * FROM duplicate_scan_sessions 
            WHERE project_id = :projectId 
            AND created_at >= :fromDate 
            AND created_at <= :toDate
            ORDER BY created_at DESC
            """)
    Flux<DuplicateScanSession> findByProjectIdAndDateRange(
            @Param("projectId") UUID projectId,
            @Param("fromDate") java.time.OffsetDateTime fromDate,
            @Param("toDate") java.time.OffsetDateTime toDate
    );

    /**
     * Получить статистику по сессиям проекта.
     */
    @Query("""
            SELECT 
                COUNT(*) as total_sessions,
                COALESCE(SUM(duplicates_found), 0) as total_duplicates,
                COALESCE(AVG(duration_ms), 0) as avg_duration_ms
            FROM duplicate_scan_sessions 
            WHERE project_id = :projectId AND status = 'COMPLETED'
            """)
    Mono<SessionStatistics> getStatisticsByProjectId(@Param("projectId") UUID projectId);

    /**
     * Статистика сессий.
     */
    record SessionStatistics(
            Long totalSessions,
            Long totalDuplicates,
            Double avgDurationMs
    ) {
    }
}