package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecutionAttempt;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface JobExecutionAttemptRepository extends ReactiveCrudRepository<JobExecutionAttempt, Long> {

    Flux<JobExecutionAttempt> findAllByJobExecutionIdOrderByAttemptNumberAsc(Long jobExecutionId);
}
