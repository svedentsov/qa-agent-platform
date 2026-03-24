package com.svedentsov.rag.agent.pipelines.core.repository;

import com.svedentsov.rag.agent.pipelines.core.domain.PipelineExecution;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Репозиторий для истории запусков пайплайнов.
 */
@Repository
public interface PipelineExecutionRepository extends R2dbcRepository<PipelineExecution, UUID> {

    /**
     * Найти все запуски пайплайна по имени.
     */
    Flux<PipelineExecution> findByPipelineNameOrderByStartedAtDesc(String pipelineName, Pageable pageable);

    /**
     * Найти запуски по статусу.
     */
    Flux<PipelineExecution> findByStatusOrderByStartedAtDesc(PipelineExecution.Status status, Pageable pageable);

    /**
     * Найти запуски за период.
     */
    Flux<PipelineExecution> findByStartedAtBetweenOrderByStartedAtDesc(Instant start, Instant end, Pageable pageable);

    /**
     * Подсчитать количество запусков пайплайна.
     */
    Mono<Long> countByPipelineName(String pipelineName);

    /**
     * Подсчитать успешные запуски пайплайна.
     */
    Mono<Long> countByPipelineNameAndStatus(String pipelineName, PipelineExecution.Status status);

    /**
     * Получить среднюю длительность выполнения пайплайна.
     */
    @Query("SELECT AVG(duration_ms) FROM pipeline_execution_history WHERE pipeline_name = :pipelineName AND status = 'COMPLETED' AND duration_ms IS NOT NULL")
    Mono<Double> getAverageDurationByPipelineName(String pipelineName);

    /**
     * Получить статистику по запускам пайплайна.
     */
    @Query("SELECT COUNT(*) as total, " +
            "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) as completed, " +
            "COALESCE(SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END), 0) as failed, " +
            "AVG(CASE WHEN status = 'COMPLETED' THEN duration_ms END) as avg_duration " +
            "FROM pipeline_execution_history WHERE pipeline_name = :pipelineName")
    Mono<PipelineStats> getStatsByPipelineName(String pipelineName);

    /**
     * Найти последние запуски всех пайплайнов.
     */
    @Query("SELECT * FROM pipeline_execution_history ORDER BY started_at DESC LIMIT :limit")
    Flux<PipelineExecution> findRecentExecutions(int limit);

    /**
     * Статистика пайплайна.
     */
    record PipelineStats(
            long total,
            long completed,
            long failed,
            Double avgDuration
    ) {
    }
}
