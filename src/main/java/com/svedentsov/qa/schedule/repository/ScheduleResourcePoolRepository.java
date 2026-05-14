package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.ScheduleResourcePool;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ScheduleResourcePoolRepository extends ReactiveCrudRepository<ScheduleResourcePool, Long> {

    Flux<ScheduleResourcePool> findAllByEnabledTrue();

    Mono<ScheduleResourcePool> findByCode(String code);
}
