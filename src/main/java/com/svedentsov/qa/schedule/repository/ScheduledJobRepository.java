package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface ScheduledJobRepository extends ReactiveCrudRepository<ScheduledJob, Long> {

    Flux<ScheduledJob> findAllByEnabledTrueAndStatus(JobStatus status);

    Flux<ScheduledJob> findAllByEnabledTrue();

    @Query("SELECT * FROM scheduled_jobs WHERE enabled = true AND status <> 'RUNNING' AND next_execution_at IS NOT NULL AND next_execution_at <= CURRENT_TIMESTAMP")
    Flux<ScheduledJob> findAllDueJobs();

    Flux<ScheduledJob> findAllBy(Pageable pageable);
}
