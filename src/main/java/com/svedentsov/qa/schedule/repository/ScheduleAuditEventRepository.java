package com.svedentsov.qa.schedule.repository;

import com.svedentsov.qa.schedule.entity.ScheduleAuditEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ScheduleAuditEventRepository extends ReactiveCrudRepository<ScheduleAuditEvent, Long> {

    Flux<ScheduleAuditEvent> findAllByScheduledJobIdOrderByCreatedAtDesc(Long scheduledJobId, Pageable pageable);

    Mono<Long> countByScheduledJobId(Long scheduledJobId);
}
