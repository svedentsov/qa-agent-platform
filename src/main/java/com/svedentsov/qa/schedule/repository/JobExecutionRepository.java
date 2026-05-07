package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.model.JobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.time.Instant;

public interface JobExecutionRepository extends ReactiveCrudRepository<JobExecution, Long> {

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId);

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId, Pageable pageable);

    Flux<JobExecution> findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(Instant startedAtFrom, Instant startedAtTo);

    Flux<JobExecution> findAllByStatus(JobStatus status);
}
