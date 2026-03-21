package com.example.ragollama.tms.domain.testrun.repository;

import com.example.ragollama.tms.domain.testrun.entity.TestCaseExecutionMetrics;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с метриками выполнения тест-кейсов.
 */
@Repository
public interface TestCaseExecutionMetricsRepository extends R2dbcRepository<TestCaseExecutionMetrics, UUID> {

    /**
     * Найти метрики по ID тест-кейса.
     */
    Mono<TestCaseExecutionMetrics> findByTestCaseId(UUID testCaseId);

    /**
     * Найти тест-кейсы с высоким flaky score.
     */
    @Query("""
            SELECT * FROM test_case_execution_metrics
            WHERE flaky_score >= :threshold
            ORDER BY flaky_score DESC
            LIMIT :limit
            """)
    Flux<TestCaseExecutionMetrics> findFlakyTestCases(double threshold, int limit);

    /**
     * Найти метрики для проекта.
     */
    @Query("""
            SELECT m.* FROM test_case_execution_metrics m
            JOIN test_cases tc ON m.test_case_id = tc.id
            WHERE tc.project_id = :projectId
            """)
    Flux<TestCaseExecutionMetrics> findByProjectId(UUID projectId);

    /**
     * Получить средний pass rate по проекту.
     */
    @Query("""
            SELECT AVG(CASE WHEN m.total_executions > 0 
                           THEN m.passed_count::FLOAT / m.total_executions::FLOAT 
                           ELSE NULL END)
            FROM test_case_execution_metrics m
            JOIN test_cases tc ON m.test_case_id = tc.id
            WHERE tc.project_id = :projectId AND m.total_executions > 0
            """)
    Mono<Double> getAveragePassRateByProjectId(UUID projectId);

    /**
     * Подсчитать flaky тесты в проекте.
     */
    @Query("""
            SELECT COUNT(*) FROM test_case_execution_metrics m
            JOIN test_cases tc ON m.test_case_id = tc.id
            WHERE tc.project_id = :projectId AND m.flaky_score >= :threshold
            """)
    Mono<Long> countFlakyTestCases(UUID projectId, double threshold);
}