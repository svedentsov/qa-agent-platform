package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecutionLogEntry;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface JobExecutionLogRepository extends ReactiveCrudRepository<JobExecutionLogEntry, Long> {

    Flux<JobExecutionLogEntry> findAllByJobExecutionIdOrderBySequenceNumberAsc(Long jobExecutionId, Pageable pageable);

    Mono<Long> countByJobExecutionId(Long jobExecutionId);
}
