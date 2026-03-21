package com.example.ragollama.tms.domain.testrun.repository;

import com.example.ragollama.tms.domain.testrun.entity.TestRunResult;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestRunResultRepository extends R2dbcRepository<TestRunResult, UUID> {

    Flux<TestRunResult> findAllByTestRunIdOrderByCreatedAtAsc(UUID testRunId);

    Flux<TestRunResult> findAllByTestCaseIdOrderByCreatedAtDesc(UUID testCaseId);

    Flux<TestRunResult> findAllByTestRunIdAndStatus(
            UUID testRunId, TestRunResult.ResultStatus status);

    Mono<TestRunResult> findByTestRunIdAndTestCaseId(UUID testRunId, UUID testCaseId);

    Mono<Long> countByTestRunId(UUID testRunId);

    Mono<Long> countByTestRunIdAndStatus(UUID testRunId, TestRunResult.ResultStatus status);

    Mono<Boolean> existsByTestRunIdAndTestCaseId(UUID testRunId, UUID testCaseId);

    @Modifying
    @Query("DELETE FROM test_run_results WHERE test_run_id = :testRunId")
    Mono<Void> deleteAllByTestRunId(@Param("testRunId") UUID testRunId);

    @Query("""
            SELECT * FROM test_run_results 
            WHERE test_run_id = :testRunId 
            AND status = 'NOT_RUN'
            ORDER BY created_at
            LIMIT 1
            """)
    Mono<TestRunResult> findFirstNotExecuted(@Param("testRunId") UUID testRunId);

    @Query("""
            SELECT * FROM test_run_results 
            WHERE test_run_id = :testRunId 
            AND status IN ('PASSED', 'FAILED', 'BLOCKED', 'SKIPPED')
            ORDER BY executed_at DESC
            """)
    Flux<TestRunResult> findExecutedByTestRunId(@Param("testRunId") UUID testRunId);

    @Query("""
            SELECT trr.* FROM test_run_results trr
            JOIN test_runs tr ON trr.test_run_id = tr.id
            WHERE tr.project_id = :projectId
            AND trr.test_case_id = :testCaseId
            AND trr.status != 'NOT_RUN'
            ORDER BY trr.executed_at DESC
            LIMIT :limit
            """)
    Flux<TestRunResult> findRecentResultsForTestCase(
            @Param("projectId") UUID projectId,
            @Param("testCaseId") UUID testCaseId,
            @Param("limit") int limit);

    @Query("""
            SELECT COUNT(*) FROM test_run_results 
            WHERE test_run_id = :testRunId 
            AND status IN ('PASSED', 'FAILED', 'BLOCKED', 'SKIPPED')
            """)
    Mono<Long> countExecutedByTestRunId(@Param("testRunId") UUID testRunId);

    @Query("""
            SELECT trr.status, COUNT(*) as count
            FROM test_run_results trr
            WHERE trr.test_run_id = :testRunId
            GROUP BY trr.status
            """)
    Flux<StatusCount> countByStatusForTestRun(@Param("testRunId") UUID testRunId);

    // Analytics methods
    Mono<Long> countByTestCaseId(UUID testCaseId);

    /**
     * Запись для подсчёта по статусам.
     */
    interface StatusCount {
        String getStatus();

        Long getCount();
    }
}
