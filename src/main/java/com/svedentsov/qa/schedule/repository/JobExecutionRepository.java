package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecution;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface JobExecutionRepository extends ReactiveCrudRepository<JobExecution, Long> {

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId);

    Flux<JobExecution> findAllByScheduledJobId(Long scheduledJobId, Pageable pageable);
}
