package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.TraceabilityHistory;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityHistory.ChangeSource;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityHistory.EventType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Repository для работы с историей изменений связей.
 */
@Repository
public interface TraceabilityHistoryRepository extends R2dbcRepository<TraceabilityHistory, UUID> {

    // === Поиск по связи ===

    /**
     * Найти всю историю для конкретной связи
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE link_id = :linkId
            ORDER BY changed_at DESC
            """)
    Flux<TraceabilityHistory> findByLinkId(UUID linkId);

    /**
     * Найти последние N записей истории для связи
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE link_id = :linkId
            ORDER BY changed_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityHistory> findByLinkIdLimited(UUID linkId, int limit);

    // === Поиск по типу события ===

    /**
     * Найти все события определённого типа
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE event_type = :eventType
            ORDER BY changed_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityHistory> findByEventType(EventType eventType, int limit);

    // === Поиск по источнику изменения ===

    /**
     * Найти все изменения от определённого источника
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE change_source = :changeSource
            ORDER BY changed_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityHistory> findByChangeSource(ChangeSource changeSource, int limit);

    // === Поиск по пользователю ===

    /**
     * Найти все изменения, сделанные пользователем
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE changed_by = :changedBy
            ORDER BY changed_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityHistory> findByChangedBy(String changedBy, int limit);

    // === Поиск по времени ===

    /**
     * Найти изменения за период
     */
    @Query("""
            SELECT * FROM traceability_history 
            WHERE changed_at >= :fromDate AND changed_at <= :toDate
            ORDER BY changed_at DESC
            """)
    Flux<TraceabilityHistory> findByDateRange(String fromDate, String toDate);

    /**
     * Найти последние изменения
     */
    @Query("""
            SELECT * FROM traceability_history 
            ORDER BY changed_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityHistory> findRecent(int limit);

    // === Подсчёт ===

    /**
     * Подсчитать количество событий для связи
     */
    @Query("SELECT COUNT(*) FROM traceability_history WHERE link_id = :linkId")
    Mono<Long> countByLinkId(UUID linkId);

    /**
     * Подсчитать количество событий определённого типа
     */
    @Query("SELECT COUNT(*) FROM traceability_history WHERE event_type = :eventType")
    Mono<Long> countByEventType(EventType eventType);

    // === Аналитика ===

    /**
     * Подсчитать количество изменений по источникам
     */
    @Query("""
            SELECT change_source, COUNT(*) as count 
            FROM traceability_history 
            GROUP BY change_source
            """)
    Flux<ChangeSourceCount> countGroupedBySource();

    /**
     * Интерфейс для результата группировки
     */
    interface ChangeSourceCount {
        ChangeSource getChangeSource();

        Long getCount();
    }
}