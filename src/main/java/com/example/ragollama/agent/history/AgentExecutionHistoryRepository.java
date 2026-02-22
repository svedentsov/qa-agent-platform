package com.example.ragollama.agent.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Репозиторий для работы с историей запусков агентов.
 */
@Repository
public interface AgentExecutionHistoryRepository extends R2dbcRepository<AgentExecutionHistory, UUID> {

    /**
     * Найти все запуски конкретного агента с пагинацией.
     */
    Flux<AgentExecutionHistory> findByAgentNameOrderByStartedAtDesc(String agentName, Pageable pageable);

    /**
     * Подсчитать количество запусков агента.
     */
    Mono<Long> countByAgentName(String agentName);

    /**
     * Найти запуски по статусу.
     */
    Flux<AgentExecutionHistory> findByStatusOrderByStartedAtDesc(AgentExecutionHistory.Status status, Pageable pageable);

    /**
     * Найти запуски в составе пайплайна.
     */
    Flux<AgentExecutionHistory> findByPipelineNameOrderByStartedAtDesc(String pipelineName, Pageable pageable);

    /**
     * Найти запуски по execution_id (в рамках одного выполнения пайплайна).
     */
    Flux<AgentExecutionHistory> findByExecutionIdOrderByStartedAtAsc(UUID executionId);

    /**
     * Найти последние запуски за период.
     */
    Flux<AgentExecutionHistory> findByStartedAtBetweenOrderByStartedAtDesc(
            OffsetDateTime start, OffsetDateTime end, Pageable pageable);

    /**
     * Получить статистику по агенту: количество успешных/неуспешных запусков.
     */
    @Query("""
        SELECT COUNT(*) as count, status
        FROM agent_execution_history
        WHERE agent_name = :agentName
        GROUP BY status
        """)
    Flux<AgentExecutionStatusStats> getStatusStatsByAgentName(String agentName);

    /**
     * Получить среднее время выполнения агента.
     */
    @Query("""
        SELECT AVG(duration_ms) as avgDurationMs
        FROM agent_execution_history
        WHERE agent_name = :agentName AND status = 'SUCCESS' AND duration_ms IS NOT NULL
        """)
    Mono<Double> getAverageDurationByAgentName(String agentName);

    /**
     * Получить последние N запусков агента.
     */
    Flux<AgentExecutionHistory> findTop10ByAgentNameOrderByStartedAtDesc(String agentName);

    /**
     * Получить все запуски с пагинацией, отсортированные по дате.
     */
    Flux<AgentExecutionHistory> findAllByOrderByStartedAtDesc(Pageable pageable);

    /**
     * Поиск по имени агента (частичное совпадение).
     */
    Flux<AgentExecutionHistory> findByAgentNameContainingIgnoreCaseOrderByStartedAtDesc(String agentName, Pageable pageable);

    /**
     * Подсчитать общее количество записей.
     */
    Mono<Long> count();

    /**
     * Интерфейс для статистики по статусам.
     */
    interface AgentExecutionStatusStats {
        Long getCount();
        AgentExecutionHistory.Status getStatus();
    }
    
    // ==================== Новые методы для тест-кейсов ====================
    
    /**
     * Найти запуски для конкретного тест-кейса.
     */
    Flux<AgentExecutionHistory> findByTestCaseIdOrderByStartedAtDesc(UUID testCaseId);
    
    /**
     * Найти запуски для конкретного проекта.
     */
    Flux<AgentExecutionHistory> findByProjectIdOrderByStartedAtDesc(UUID projectId);
    
    /**
     * Найти запуски для тест-кейса с пагинацией.
     */
    Flux<AgentExecutionHistory> findByTestCaseIdOrderByStartedAtDesc(UUID testCaseId, Pageable pageable);
    
    /**
     * Найти запуски для проекта с пагинацией.
     */
    Flux<AgentExecutionHistory> findByProjectIdOrderByStartedAtDesc(UUID projectId, Pageable pageable);
    
    /**
     * Подсчитать запуски для тест-кейса.
     */
    Mono<Long> countByTestCaseId(UUID testCaseId);
    
    /**
     * Подсчитать запуски для проекта.
     */
    Mono<Long> countByProjectId(UUID projectId);
    
    /**
     * Найти запуски агента для тест-кейса.
     */
    Flux<AgentExecutionHistory> findByAgentNameAndTestCaseIdOrderByStartedAtDesc(String agentName, UUID testCaseId);
    
    /**
     * Найти запуски агента для проекта.
     */
    Flux<AgentExecutionHistory> findByAgentNameAndProjectIdOrderByStartedAtDesc(String agentName, UUID projectId);
    
    /**
     * Получить статистику по проекту: количество успешных/неуспешных запусков.
     */
    @Query("""
        SELECT COUNT(*) as count, status
        FROM agent_execution_history
        WHERE project_id = :projectId
        GROUP BY status
        """)
    Flux<AgentExecutionStatusStats> getStatusStatsByProjectId(UUID projectId);
    
    /**
     * Получить среднее время выполнения для проекта.
     */
    @Query("""
        SELECT AVG(duration_ms) as avgDurationMs
        FROM agent_execution_history
        WHERE project_id = :projectId AND status = 'SUCCESS' AND duration_ms IS NOT NULL
        """)
    Mono<Double> getAverageDurationByProjectId(UUID projectId);
}
