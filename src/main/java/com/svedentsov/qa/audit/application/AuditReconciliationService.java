package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRuntimeCompletenessRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class AuditReconciliationService {

    private final DatabaseClient databaseClient;
    private final Clock clock;
    private final Optional<AuditRuntimeCompletenessService> runtimeCompleteness;

    @Autowired
    public AuditReconciliationService(
            DatabaseClient databaseClient,
            Optional<AuditRuntimeCompletenessService> runtimeCompleteness
    ) {
        this(databaseClient, Clock.systemUTC(), runtimeCompleteness);
    }

    public AuditReconciliationService(DatabaseClient databaseClient) {
        this(databaseClient, Clock.systemUTC());
    }

    private AuditReconciliationService(DatabaseClient databaseClient, Clock clock) {
        this(
                databaseClient,
                clock,
                Optional.of(new AuditRuntimeCompletenessService(
                        new AuditRuntimeCompletenessRepository(databaseClient),
                        Duration.ofDays(1),
                        Duration.ofMinutes(2),
                        clock,
                        null
                ))
        );
    }

    AuditReconciliationService(
            DatabaseClient databaseClient,
            Clock clock,
            Optional<AuditRuntimeCompletenessService> runtimeCompleteness
    ) {
        this.databaseClient = databaseClient;
        this.clock = clock;
        this.runtimeCompleteness = runtimeCompleteness;
    }

    public Mono<AuditReconciliationReport> reconcile() {
        Mono<Long> total = count("SELECT count(*) AS value FROM audit_events");
        Mono<Long> duplicates = count("""
                SELECT count(*) AS value
                  FROM (
                      SELECT source_system, source_record_type, source_record_id, source_sequence
                        FROM audit_events
                       GROUP BY source_system, source_record_type, source_record_id, source_sequence
                      HAVING count(*) > 1
                  ) duplicate_sources
                """);
        Mono<Long> mismatches = count("""
                SELECT count(*) AS value
                  FROM audit_events
                 WHERE encode(digest(convert_to(canonical_payload, 'UTF8'), 'sha256'), 'hex')
                       <> btrim(integrity_hash)
                """);
        Mono<Long> missingPublished = count("""
                SELECT count(*) AS value
                  FROM audit_event_outbox outbox
             LEFT JOIN audit_events event ON event.event_id = outbox.event_id
                 WHERE outbox.status = 'PUBLISHED' AND event.event_id IS NULL
                """);
        Mono<Long> claimable = count("""
                SELECT count(*) AS value
                  FROM audit_event_outbox
                 WHERE (status IN ('PENDING', 'RETRY') AND available_at <= now())
                    OR (status = 'PROCESSING' AND lease_until < now())
                """);
        Mono<Long> processing = count("""
                SELECT count(*) AS value FROM audit_event_outbox WHERE status = 'PROCESSING'
                """);
        Mono<Long> quarantined = count("""
                SELECT count(*) AS value FROM audit_event_outbox WHERE status = 'QUARANTINED'
                """);
        Mono<Long> missingRetentionCompletionEvents = count("""
                SELECT count(*) AS value
                  FROM audit_retention_purge_runs receipt
                 WHERE NOT EXISTS (
                     SELECT 1
                       FROM audit_events event
                      WHERE event.source_system = 'audit_retention'
                        AND event.source_record_type = 'purge_run'
                        AND event.source_record_id = receipt.run_id::TEXT
                        AND event.source_sequence = 0
                 )
                """);

        Mono<AuditRuntimeCompletenessSnapshot> runtime = runtimeCompleteness
                .map(AuditRuntimeCompletenessService::snapshot)
                .orElseGet(() -> Mono.fromSupplier(
                        () -> AuditRuntimeCompletenessSnapshot.unavailable(clock.instant())
                ))
                .onErrorResume(ignored -> Mono.fromSupplier(
                        () -> AuditRuntimeCompletenessSnapshot.unavailable(clock.instant())
                ));

        return Mono.zip(
                        total, duplicates, mismatches, missingPublished,
                        claimable, processing, quarantined, missingRetentionCompletionEvents
                )
                .zipWith(sourceCounts())
                .zipWith(runtime)
                .map(tuple -> {
                    var core = tuple.getT1().getT1();
                    return new AuditReconciliationReport(
                            clock.instant(),
                            core.getT1(),
                            core.getT2(),
                            core.getT3(),
                            core.getT4(),
                            core.getT5(),
                            core.getT6(),
                            core.getT7(),
                            core.getT8(),
                            tuple.getT1().getT2(),
                            tuple.getT2()
                    );
                });
    }

    private Mono<Long> count(String sql) {
        return databaseClient.sql(sql)
                .map((row, metadata) -> {
                    Long value = row.get("value", Long.class);
                    return value == null ? 0L : value;
                })
                .one()
                .defaultIfEmpty(0L);
    }

    private Mono<Map<String, Long>> sourceCounts() {
        return databaseClient.sql("""
                        SELECT source_system, count(*) AS event_count
                          FROM audit_events
                         GROUP BY source_system
                         ORDER BY source_system
                        """)
                .map((row, metadata) -> Map.entry(
                        row.get("source_system", String.class),
                        number(row.get("event_count", Number.class))
                ))
                .all()
                .collect(
                        () -> new LinkedHashMap<String, Long>(),
                        (map, entry) -> map.put(entry.getKey(), entry.getValue())
                )
                .map(values -> Map.copyOf(values));
    }

    private long number(Number value) {
        return value == null ? 0L : value.longValue();
    }
}
