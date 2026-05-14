package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.ScheduledJobResourceRequirement;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ScheduledJobResourceRequirementRepository extends ReactiveCrudRepository<ScheduledJobResourceRequirement, Long> {

    Flux<ScheduledJobResourceRequirement> findAllByScheduledJobId(Long scheduledJobId);

    @Query("DELETE FROM scheduled_job_resource_requirements WHERE scheduled_job_id = :scheduledJobId")
    Mono<Void> deleteAllByScheduledJobId(@Param("scheduledJobId") Long scheduledJobId);
}
