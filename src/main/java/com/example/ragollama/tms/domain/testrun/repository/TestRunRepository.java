package com.example.ragollama.tms.domain.testrun.repository;

import com.example.ragollama.tms.domain.testrun.entity.TestRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface TestRunRepository extends R2dbcRepository<TestRun, UUID> {

    Flux<TestRun> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<TestRun> findAllByProjectIdAndStatusOrderByCreatedAtDesc(
            UUID projectId, TestRun.RunStatus status);

    Flux<TestRun> findAllByPlanIdOrderByCreatedAtDesc(UUID planId);

    Flux<TestRun> findAllByCreatedByOrderByCreatedAtDesc(String createdBy);

    Mono<Long> countByProjectId(UUID projectId);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, TestRun.RunStatus status);

    @Query("SELECT * FROM test_runs WHERE project_id = :projectId AND status IN ('PLANNED', 'IN_PROGRESS') ORDER BY created_at DESC")
    Flux<TestRun> findActiveByProjectId(@Param("projectId") UUID projectId);

    @Query("""
            SELECT * FROM test_runs 
            WHERE project_id = :projectId 
            AND planned_start_date >= :from AND planned_start_date <= :to
            ORDER BY planned_start_date
            """)
    Flux<TestRun> findByProjectIdAndDateRange(
            @Param("projectId") UUID projectId,
            @Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to);

    @Query("""
            SELECT * FROM test_runs 
            WHERE project_id = :projectId 
            AND (name ILIKE '%' || :search || '%' OR description ILIKE '%' || :search || '%')
            ORDER BY created_at DESC
            """)
    Flux<TestRun> searchByProjectIdAndText(
            @Param("projectId") UUID projectId,
            @Param("search") String search);

    @Query("""
            SELECT * FROM test_runs 
            WHERE project_id = :projectId 
            AND environment = :environment
            ORDER BY created_at DESC
            """)
    Flux<TestRun> findByProjectIdAndEnvironment(
            @Param("projectId") UUID projectId,
            @Param("environment") String environment);

    @Query("""
            SELECT COUNT(*) FROM test_runs 
            WHERE project_id = :projectId 
            AND status = 'COMPLETED' 
            AND actual_end_date >= :from
            """)
    Mono<Long> countCompletedAfter(@Param("projectId") UUID projectId, @Param("from") OffsetDateTime from);

    @Query("""
            SELECT AVG(passed_count::FLOAT / NULLIF(total_cases, 0) * 100)
            FROM test_runs 
            WHERE project_id = :projectId 
            AND status = 'COMPLETED' 
            AND total_cases > 0
            """)
    Mono<Double> calculateAveragePassRate(@Param("projectId") UUID projectId);

    @Query("""
            SELECT * FROM test_runs 
            WHERE status = 'IN_PROGRESS' 
            AND actual_start_date < :timeout
            ORDER BY actual_start_date
            """)
    Flux<TestRun> findStaleRuns(@Param("timeout") OffsetDateTime timeout);

    // Analytics methods
    @Query("SELECT * FROM test_runs WHERE project_id = :projectId ORDER BY created_at DESC LIMIT :limit")
    Flux<TestRun> findRecentByProjectId(@Param("projectId") UUID projectId, @Param("limit") int limit);
}
