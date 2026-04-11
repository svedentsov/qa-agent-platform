package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface ScheduledJobRepository extends ReactiveCrudRepository<ScheduledJob, Long> {

    Flux<ScheduledJob> findAllByEnabledTrueAndStatus(JobStatus status);

    @Query("SELECT * FROM scheduled_jobs WHERE enabled = true AND status = 'PENDING' AND ( (trigger_type = 'ONE_TIME' AND execute_at <= CURRENT_TIMESTAMP) OR (trigger_type = 'INTERVAL' AND (last_execution_at IS NULL OR last_execution_at + (interval_ms * INTERVAL '1 millisecond') <= CURRENT_TIMESTAMP)) )")
    Flux<ScheduledJob> findAllDueJobs();

    Flux<ScheduledJob> findAllBy(Pageable pageable);
}
