package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.ScheduleAuditEvent;
import com.svedentsov.qa.schedule.repository.ScheduleAuditEventRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;

@Service
public class ScheduleAuditService {

    private static final String SYSTEM_ACTOR = "система";

    private final ScheduleAuditEventRepository repository;
    private final Clock clock;

    public ScheduleAuditService(ScheduleAuditEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public Mono<ScheduleAuditEvent> record(Long scheduledJobId,
                                           Long executionId,
                                           String action,
                                           String source,
                                           String message,
                                           String metadata) {
        if (scheduledJobId == null || action == null || action.isBlank()) {
            return Mono.empty();
        }
        ScheduleAuditEvent event = new ScheduleAuditEvent();
        event.setScheduledJobId(scheduledJobId);
        event.setJobExecutionId(executionId);
        event.setAction(action);
        event.setActor(SYSTEM_ACTOR);
        event.setSource(source);
        event.setMessage(message);
        event.setMetadata(metadata);
        event.setCreatedAt(clock.instant());
        return repository.save(event);
    }

    public Flux<ScheduleAuditEvent> findEvents(Long scheduledJobId, int page, int size) {
        return repository.findAllByScheduledJobIdOrderByCreatedAtDesc(scheduledJobId, PageRequest.of(Math.max(0, page), normalizeSize(size)));
    }

    public Mono<Long> countEvents(Long scheduledJobId) {
        return repository.countByScheduledJobId(scheduledJobId);
    }

    public static ScheduleAuditService noop() {
        return new ScheduleAuditService(new NoopScheduleAuditEventRepository(), Clock.systemUTC());
    }

    private int normalizeSize(int size) {
        if (size <= 0) {
            return 50;
        }
        return Math.min(size, 200);
    }

    private static final class NoopScheduleAuditEventRepository implements ScheduleAuditEventRepository {
        @Override public <S extends ScheduleAuditEvent> Mono<S> save(S entity) { return Mono.just(entity); }
        @Override public <S extends ScheduleAuditEvent> Flux<S> saveAll(Iterable<S> entities) { return Flux.fromIterable(entities); }
        @Override public <S extends ScheduleAuditEvent> Flux<S> saveAll(org.reactivestreams.Publisher<S> entityStream) { return Flux.from(entityStream); }
        @Override public Mono<ScheduleAuditEvent> findById(Long aLong) { return Mono.empty(); }
        @Override public Mono<ScheduleAuditEvent> findById(org.reactivestreams.Publisher<Long> id) { return Mono.empty(); }
        @Override public Mono<Boolean> existsById(Long aLong) { return Mono.just(false); }
        @Override public Mono<Boolean> existsById(org.reactivestreams.Publisher<Long> id) { return Mono.just(false); }
        @Override public Flux<ScheduleAuditEvent> findAll() { return Flux.empty(); }
        @Override public Flux<ScheduleAuditEvent> findAllById(Iterable<Long> longs) { return Flux.empty(); }
        @Override public Flux<ScheduleAuditEvent> findAllById(org.reactivestreams.Publisher<Long> idStream) { return Flux.empty(); }
        @Override public Mono<Long> count() { return Mono.just(0L); }
        @Override public Mono<Void> deleteById(Long aLong) { return Mono.empty(); }
        @Override public Mono<Void> deleteById(org.reactivestreams.Publisher<Long> id) { return Mono.empty(); }
        @Override public Mono<Void> delete(ScheduleAuditEvent entity) { return Mono.empty(); }
        @Override public Mono<Void> deleteAllById(Iterable<? extends Long> longs) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll(Iterable<? extends ScheduleAuditEvent> entities) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll(org.reactivestreams.Publisher<? extends ScheduleAuditEvent> entityStream) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll() { return Mono.empty(); }
        @Override public Flux<ScheduleAuditEvent> findAllByScheduledJobIdOrderByCreatedAtDesc(Long scheduledJobId, org.springframework.data.domain.Pageable pageable) { return Flux.empty(); }
        @Override public Mono<Long> countByScheduledJobId(Long scheduledJobId) { return Mono.just(0L); }
    }
}
