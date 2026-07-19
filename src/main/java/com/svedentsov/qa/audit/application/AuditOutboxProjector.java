package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRecord;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Service
public class AuditOutboxProjector {

    private final AuditOutboxRepository outboxRepository;
    private final AuditEventStore eventStore;
    private final AuditEventFactory eventFactory;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxAttempts;
    private final AuditIngestionMetrics ingestionMetrics;

    @Autowired
    public AuditOutboxProjector(
            AuditOutboxRepository outboxRepository,
            AuditEventStore eventStore,
            AuditEventFactory eventFactory,
            ObjectMapper objectMapper,
            AuditIngestionMetrics ingestionMetrics,
            @Value("${app.audit.outbox.max-attempts:5}") int maxAttempts
    ) {
        this(outboxRepository, eventStore, eventFactory, objectMapper, Clock.systemUTC(), maxAttempts,
                ingestionMetrics);
    }

    AuditOutboxProjector(
            AuditOutboxRepository outboxRepository,
            AuditEventStore eventStore,
            AuditEventFactory eventFactory,
            ObjectMapper objectMapper,
            Clock clock,
            int maxAttempts
    ) {
        this(outboxRepository, eventStore, eventFactory, objectMapper, clock, maxAttempts, null);
    }

    private AuditOutboxProjector(
            AuditOutboxRepository outboxRepository,
            AuditEventStore eventStore,
            AuditEventFactory eventFactory,
            ObjectMapper objectMapper,
            Clock clock,
            int maxAttempts,
            AuditIngestionMetrics ingestionMetrics
    ) {
        this.outboxRepository = outboxRepository;
        this.eventStore = eventStore;
        this.eventFactory = eventFactory;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.ingestionMetrics = ingestionMetrics;
    }

    public Mono<Long> projectBatch(String owner, int limit, Duration lease) {
        return outboxRepository.claimBatch(owner, limit, lease)
                .concatMap(this::projectOne)
                .filter(Boolean::booleanValue)
                .count();
    }

    private Mono<Boolean> projectOne(AuditOutboxRecord record) {
        return Mono.fromCallable(() -> decode(record))
                .doOnError(ignored -> rejected())
                .flatMap(event -> {
                    Mono<Void> append = eventStore.append(event)
                            .doOnSuccess(ignored -> appended(event.category()))
                            .doOnError(ignored -> appendFailed());
                    Mono<Void> trackedAppend = ingestionMetrics == null
                            ? append
                            : ingestionMetrics.trackAppend(append);
                    return trackedAppend.then(outboxRepository.markPublished(record));
                })
                .flatMap(updated -> updated
                        ? Mono.just(true)
                        : Mono.error(new IllegalStateException("Audit outbox claim was lost before publish")))
                .onErrorResume(error -> {
                    boolean quarantine = record.attemptCount() >= maxAttempts;
                    Instant retryAt = clock.instant().plus(backoff(record.attemptCount()));
                    return outboxRepository.markFailed(
                                    record, error.getClass().getSimpleName(), retryAt, quarantine
                            )
                            .thenReturn(false);
                });
    }

    private void appended(com.svedentsov.qa.audit.domain.AuditCategory category) {
        if (ingestionMetrics != null) {
            ingestionMetrics.appended(category);
        }
    }

    private void appendFailed() {
        if (ingestionMetrics != null) {
            ingestionMetrics.appendFailed();
        }
    }

    private void rejected() {
        if (ingestionMetrics != null) {
            ingestionMetrics.rejected();
        }
    }

    private AuditEventEnvelope decode(AuditOutboxRecord record) throws JsonProcessingException {
        AuditEventEnvelope event = objectMapper.readValue(record.payloadJson(), AuditEventEnvelope.class);
        if (!record.eventId().equals(event.eventId()) || !record.eventType().equals(event.eventType())) {
            throw new IllegalStateException("Audit outbox coordinates do not match canonical payload");
        }
        if (!eventFactory.hasValidIntegrityHash(event)) {
            throw new IllegalStateException("Audit outbox payload integrity hash mismatch");
        }
        return event;
    }

    private Duration backoff(int attempt) {
        long seconds = Math.min(300L, 1L << Math.min(8, Math.max(0, attempt - 1)));
        return Duration.ofSeconds(seconds);
    }
}
