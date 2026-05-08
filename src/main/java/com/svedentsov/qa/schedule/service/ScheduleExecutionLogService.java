package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.JobExecutionLogEntry;
import com.svedentsov.qa.schedule.repository.JobExecutionLogRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;

@Service
public class ScheduleExecutionLogService {

    private final JobExecutionLogRepository repository;
    private final Clock clock;

    public ScheduleExecutionLogService(JobExecutionLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public Mono<JobExecutionLogEntry> record(Long executionId, String level, String source, String message, long sequenceNumber) {
        if (executionId == null || message == null || message.isBlank()) {
            return Mono.empty();
        }
        JobExecutionLogEntry entry = new JobExecutionLogEntry();
        entry.setJobExecutionId(executionId);
        entry.setTimestamp(clock.instant());
        entry.setLevel(level == null || level.isBlank() ? "INFO" : level);
        entry.setSource(source);
        entry.setMessage(message);
        entry.setSequenceNumber(sequenceNumber);
        return repository.save(entry);
    }

    public Flux<JobExecutionLogEntry> findLogs(Long executionId, int page, int size) {
        return repository.findAllByJobExecutionIdOrderBySequenceNumberAsc(executionId, PageRequest.of(Math.max(0, page), normalizeSize(size)));
    }

    public Mono<Long> countLogs(Long executionId) {
        return repository.countByJobExecutionId(executionId);
    }

    public static ScheduleExecutionLogService noop() {
        return new ScheduleExecutionLogService(new NoopJobExecutionLogRepository(), Clock.systemUTC());
    }

    private int normalizeSize(int size) {
        if (size <= 0) {
            return 100;
        }
        return Math.min(size, 500);
    }

    private static final class NoopJobExecutionLogRepository implements JobExecutionLogRepository {
        @Override public <S extends JobExecutionLogEntry> Mono<S> save(S entity) { return Mono.just(entity); }
        @Override public <S extends JobExecutionLogEntry> Flux<S> saveAll(Iterable<S> entities) { return Flux.fromIterable(entities); }
        @Override public <S extends JobExecutionLogEntry> Flux<S> saveAll(org.reactivestreams.Publisher<S> entityStream) { return Flux.from(entityStream); }
        @Override public Mono<JobExecutionLogEntry> findById(Long aLong) { return Mono.empty(); }
        @Override public Mono<JobExecutionLogEntry> findById(org.reactivestreams.Publisher<Long> id) { return Mono.empty(); }
        @Override public Mono<Boolean> existsById(Long aLong) { return Mono.just(false); }
        @Override public Mono<Boolean> existsById(org.reactivestreams.Publisher<Long> id) { return Mono.just(false); }
        @Override public Flux<JobExecutionLogEntry> findAll() { return Flux.empty(); }
        @Override public Flux<JobExecutionLogEntry> findAllById(Iterable<Long> longs) { return Flux.empty(); }
        @Override public Flux<JobExecutionLogEntry> findAllById(org.reactivestreams.Publisher<Long> idStream) { return Flux.empty(); }
        @Override public Mono<Long> count() { return Mono.just(0L); }
        @Override public Mono<Void> deleteById(Long aLong) { return Mono.empty(); }
        @Override public Mono<Void> deleteById(org.reactivestreams.Publisher<Long> id) { return Mono.empty(); }
        @Override public Mono<Void> delete(JobExecutionLogEntry entity) { return Mono.empty(); }
        @Override public Mono<Void> deleteAllById(Iterable<? extends Long> longs) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll(Iterable<? extends JobExecutionLogEntry> entities) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll(org.reactivestreams.Publisher<? extends JobExecutionLogEntry> entityStream) { return Mono.empty(); }
        @Override public Mono<Void> deleteAll() { return Mono.empty(); }
        @Override public Flux<JobExecutionLogEntry> findAllByJobExecutionIdOrderBySequenceNumberAsc(Long jobExecutionId, org.springframework.data.domain.Pageable pageable) { return Flux.empty(); }
        @Override public Mono<Long> countByJobExecutionId(Long jobExecutionId) { return Mono.just(0L); }
    }
}
