package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
import com.svedentsov.qa.audit.application.AuditRuntimeExpectationCoverageRegistry;
import com.svedentsov.qa.audit.application.AuditRuntimeProducerCompleteness;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only bounded expected/actual classification over immutable source identities. */
@Repository
public class AuditRuntimeCompletenessRepository {

    private final DatabaseClient databaseClient;

    public AuditRuntimeCompletenessRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<AuditRuntimeCompletenessSnapshot> snapshot(
            Instant windowFrom,
            Instant matureThrough,
            Instant observedAt
    ) {
        if (windowFrom == null || matureThrough == null || observedAt == null
                || windowFrom.isAfter(matureThrough) || matureThrough.isAfter(observedAt)) {
            return Mono.error(new IllegalArgumentException("A valid runtime completeness window is required"));
        }

        return databaseClient.sql("""
                        WITH scoped_expectations AS (
                            SELECT expectation.producer_id,
                                   expectation.registered_at,
                                   expectation.expected_event_type,
                                   count(event.event_id) AS observed_count,
                                   count(event.event_id) FILTER (
                                       WHERE event.event_type = expectation.expected_event_type
                                   ) AS matching_type_count,
                                   count(event.event_id) FILTER (
                                       WHERE event.event_type = expectation.expected_event_type
                                         AND encode(
                                             digest(convert_to(event.canonical_payload, 'UTF8'), 'sha256'),
                                             'hex'
                                         ) = btrim(event.integrity_hash)
                                   ) AS exact_count
                              FROM audit_source_expectations expectation
                         LEFT JOIN audit_events event
                                ON event.source_system = expectation.source_system
                               AND event.source_record_type = expectation.source_record_type
                               AND event.source_record_id = expectation.source_record_id
                               AND event.source_sequence = expectation.source_sequence
                             WHERE expectation.registered_at >= :windowFrom
                               AND expectation.registered_at <= :observedAt
                          GROUP BY expectation.producer_id,
                                   expectation.source_system,
                                   expectation.source_record_type,
                                   expectation.source_record_id,
                                   expectation.source_sequence,
                                   expectation.registered_at,
                                   expectation.expected_event_type
                        ), classified AS (
                            SELECT producer_id,
                                   registered_at,
                                   CASE
                                       WHEN registered_at > :matureThrough THEN 'PENDING'
                                       WHEN observed_count = 0 THEN 'MISSING'
                                       WHEN observed_count > 1 THEN 'DUPLICATE'
                                       WHEN matching_type_count = 0 THEN 'EVENT_TYPE_MISMATCH'
                                       WHEN exact_count = 0 THEN 'INTEGRITY_MISMATCH'
                                       ELSE 'ACTUAL'
                                   END AS classification
                              FROM scoped_expectations
                        )
                        SELECT producer_id,
                               count(*) FILTER (WHERE classification <> 'PENDING') AS expected_events,
                               count(*) FILTER (WHERE classification = 'ACTUAL') AS actual_events,
                               count(*) FILTER (WHERE classification = 'MISSING') AS missing_events,
                               count(*) FILTER (WHERE classification = 'DUPLICATE') AS duplicate_events,
                               count(*) FILTER (
                                   WHERE classification = 'EVENT_TYPE_MISMATCH'
                               ) AS event_type_mismatches,
                               count(*) FILTER (
                                   WHERE classification = 'INTEGRITY_MISMATCH'
                               ) AS integrity_mismatches,
                               count(*) FILTER (WHERE classification = 'PENDING') AS pending_expectations,
                               COALESCE(
                                   max(GREATEST(
                                       0,
                                       EXTRACT(EPOCH FROM (:matureThrough - registered_at))
                                   )) FILTER (WHERE classification IN (
                                       'MISSING', 'DUPLICATE',
                                       'EVENT_TYPE_MISMATCH', 'INTEGRITY_MISMATCH'
                                   )),
                                   0
                               ) AS oldest_violation_age_seconds
                          FROM classified
                      GROUP BY producer_id
                      ORDER BY producer_id
                        """)
                .bind("windowFrom", windowFrom.atOffset(ZoneOffset.UTC))
                .bind("matureThrough", matureThrough.atOffset(ZoneOffset.UTC))
                .bind("observedAt", observedAt.atOffset(ZoneOffset.UTC))
                .map((row, metadata) -> new AuditRuntimeProducerCompleteness(
                        required(row.get("producer_id", String.class), "producer_id"),
                        number(row.get("expected_events", Number.class)),
                        number(row.get("actual_events", Number.class)),
                        number(row.get("missing_events", Number.class)),
                        number(row.get("duplicate_events", Number.class)),
                        number(row.get("event_type_mismatches", Number.class)),
                        number(row.get("integrity_mismatches", Number.class)),
                        number(row.get("pending_expectations", Number.class)),
                        number(row.get("oldest_violation_age_seconds", Number.class))
                ))
                .all()
                .collect(
                        LinkedHashMap<String, AuditRuntimeProducerCompleteness>::new,
                        (values, value) -> {
                            if (!AuditRuntimeExpectationCoverageRegistry.producers()
                                    .containsKey(value.producerId())) {
                                throw new IllegalStateException(
                                        "Unexpected runtime completeness producer: " + value.producerId()
                                );
                            }
                            if (values.putIfAbsent(value.producerId(), value) != null) {
                                throw new IllegalStateException(
                                        "Duplicate runtime completeness aggregate: " + value.producerId()
                                );
                            }
                        }
                )
                .map(values -> result(windowFrom, matureThrough, observedAt, values));
    }

    private AuditRuntimeCompletenessSnapshot result(
            Instant windowFrom,
            Instant matureThrough,
            Instant observedAt,
            Map<String, AuditRuntimeProducerCompleteness> observed
    ) {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> complete = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                complete.put(
                        producerId,
                        observed.getOrDefault(
                                producerId,
                                AuditRuntimeProducerCompleteness.empty(producerId)
                        )
                )
        );
        return new AuditRuntimeCompletenessSnapshot(
                windowFrom,
                matureThrough,
                observedAt,
                true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                complete
        );
    }

    private static long number(Number value) {
        return value == null ? 0L : value.longValue();
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("Runtime completeness row is missing " + field);
        }
        return value;
    }
}
