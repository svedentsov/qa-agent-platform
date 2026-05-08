package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.JobExecutionArtifact;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface JobExecutionArtifactRepository extends ReactiveCrudRepository<JobExecutionArtifact, Long> {

    Flux<JobExecutionArtifact> findAllByJobExecutionIdOrderByCreatedAtAsc(Long jobExecutionId);

    Mono<Long> countByJobExecutionId(Long jobExecutionId);
}
