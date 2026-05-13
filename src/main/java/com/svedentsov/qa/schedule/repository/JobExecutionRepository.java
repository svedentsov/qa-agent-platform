package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

public interface JobExecutionRepository extends ReactiveCrudRepository<JobExecution, Long> {

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId);

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId, Pageable pageable);

    @Query("""
            SELECT * FROM job_executions
            WHERE scheduled_job_id = :scheduledJobId
              AND (:startedAtFrom IS NULL OR started_at >= :startedAtFrom)
              AND (:startedAtTo IS NULL OR started_at < :startedAtTo)
              AND (:status IS NULL OR status = :status)
            ORDER BY started_at DESC NULLS LAST, id DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<JobExecution> findHistory(@Param("scheduledJobId") Long scheduledJobId,
                                   @Param("startedAtFrom") Instant startedAtFrom,
                                   @Param("startedAtTo") Instant startedAtTo,
                                   @Param("status") String status,
                                   @Param("limit") int limit,
                                   @Param("offset") long offset);

    @Query("""
            SELECT * FROM job_executions
            WHERE scheduled_job_id = :scheduledJobId
              AND (:startedAtFrom IS NULL OR started_at >= :startedAtFrom)
              AND (:startedAtTo IS NULL OR started_at < :startedAtTo)
              AND (:status IS NULL OR status = :status)
            ORDER BY started_at ASC NULLS LAST, id ASC
            LIMIT :limit OFFSET :offset
            """)
    Flux<JobExecution> findHistoryAsc(@Param("scheduledJobId") Long scheduledJobId,
                                      @Param("startedAtFrom") Instant startedAtFrom,
                                      @Param("startedAtTo") Instant startedAtTo,
                                      @Param("status") String status,
                                      @Param("limit") int limit,
                                      @Param("offset") long offset);

    @Query("""
            SELECT COUNT(*) FROM job_executions
            WHERE scheduled_job_id = :scheduledJobId
              AND (:startedAtFrom IS NULL OR started_at >= :startedAtFrom)
              AND (:startedAtTo IS NULL OR started_at < :startedAtTo)
              AND (:status IS NULL OR status = :status)
            """)
    Mono<Long> countHistory(@Param("scheduledJobId") Long scheduledJobId,
                            @Param("startedAtFrom") Instant startedAtFrom,
                            @Param("startedAtTo") Instant startedAtTo,
                            @Param("status") String status);

    @Query("""
            SELECT * FROM job_executions
            WHERE scheduled_job_id = :scheduledJobId
            ORDER BY COALESCE(started_at, scheduled_at) DESC NULLS LAST, id DESC
            LIMIT 1
            """)
    Mono<JobExecution> findLatestByScheduledJobId(@Param("scheduledJobId") Long scheduledJobId);

    Flux<JobExecution> findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(Instant startedAtFrom, Instant startedAtTo);

    @Query("""
            SELECT * FROM job_executions
            WHERE (started_at >= :from AND started_at < :to)
               OR (scheduled_at IS NOT NULL AND scheduled_at >= :from AND scheduled_at < :to)
               OR (status = 'RUNNING' AND started_at < :to)
            ORDER BY COALESCE(scheduled_at, started_at) ASC NULLS LAST, id ASC
            """)
    Flux<JobExecution> findTimelineExecutions(@Param("from") Instant from, @Param("to") Instant to);

    Flux<JobExecution> findAllByStatus(JobStatus status);

    Flux<JobExecution> findAllByScheduledJobIdAndStatus(Long scheduledJobId, JobStatus status);

    Flux<JobExecution> findAllByRetryState(RetryState retryState);

    @Query("SELECT * FROM job_executions WHERE retry_state = 'QUEUED' AND next_retry_at IS NOT NULL AND next_retry_at <= CURRENT_TIMESTAMP")
    Flux<JobExecution> findAllQueuedRetries();
}
