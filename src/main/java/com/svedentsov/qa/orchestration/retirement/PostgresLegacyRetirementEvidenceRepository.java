package com.svedentsov.qa.orchestration.retirement;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** PostgreSQL adapter for append-only retirement evidence introduced by migration V376. */
@Component
public final class PostgresLegacyRetirementEvidenceRepository
    implements LegacyRetirementEvidenceRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper mapper;
    private final LegacyRetirementHashing hashing;

    public PostgresLegacyRetirementEvidenceRepository(
        DatabaseClient databaseClient,
        ObjectMapper mapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.hashing = new LegacyRetirementHashing();
    }

    @Override
    public Mono<RegistrySnapshot> appendRegistry(RegistrySnapshot registry) {
        RegistrySnapshot value = Objects.requireNonNull(registry, "registry");
        return appendDocument(
            "SELECT stored_hash, created_new FROM append_agent_legacy_retirement_registry(:json, :documentHash)",
            value,
            value.manifestHash());
    }

    @Override
    public Mono<TrafficReceipt> appendTraffic(TrafficObservation observation) {
        TrafficObservation value = Objects.requireNonNull(observation, "observation");
        return databaseClient.sql("""
                SELECT stored_event_id, created_new
                FROM append_agent_legacy_traffic_event(
                    :eventId, :registryHash, :entrypointId, :probeId, :consumerHash,
                    :correlationHash, :occurredAt, :idempotencyKey)
                """)
            .bind("eventId", value.eventId())
            .bind("registryHash", value.registryHash())
            .bind("entrypointId", value.entrypointId())
            .bind("probeId", value.probeId())
            .bind("consumerHash", value.consumerHash())
            .bind("correlationHash", value.correlationHash())
            .bind("occurredAt", offset(value.occurredAt()))
            .bind("idempotencyKey", value.idempotencyKey())
            .map((row, metadata) -> new TrafficReceipt(
                Objects.requireNonNull(row.get("stored_event_id", UUID.class), "stored_event_id"),
                Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
            .one()
            .switchIfEmpty(storageError("Traffic event was not stored"));
    }

    @Override
    public Mono<CoverageReceipt> appendCoverage(CoverageInterval interval) {
        CoverageInterval value = Objects.requireNonNull(interval, "interval");
        return databaseClient.sql("""
                SELECT stored_interval_id, created_new
                FROM append_agent_legacy_traffic_coverage(
                    :intervalId, :registryHash, :entrypointId, :probeId, :probeVersion,
                    :startedAt, :endedAt, :status, :failedEventCount, :idempotencyKey)
                """)
            .bind("intervalId", value.intervalId())
            .bind("registryHash", value.registryHash())
            .bind("entrypointId", value.entrypointId())
            .bind("probeId", value.probeId())
            .bind("probeVersion", value.probeVersion())
            .bind("startedAt", offset(value.startedAt()))
            .bind("endedAt", offset(value.endedAt()))
            .bind("status", value.status().name())
            .bind("failedEventCount", value.failedEventCount())
            .bind("idempotencyKey", value.idempotencyKey())
            .map((row, metadata) -> new CoverageReceipt(
                Objects.requireNonNull(row.get("stored_interval_id", UUID.class), "stored_interval_id"),
                Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
            .one()
            .switchIfEmpty(storageError("Coverage interval was not stored"));
    }

    @Override
    public Mono<ConsumerInventorySnapshot> appendConsumerInventory(ConsumerInventorySnapshot inventory) {
        ConsumerInventorySnapshot value = Objects.requireNonNull(inventory, "inventory");
        return appendDocument(
            "SELECT stored_hash, created_new FROM append_agent_legacy_consumer_inventory(:json, :documentHash)",
            value,
            value.snapshotHash());
    }

    @Override
    public Mono<ConsumerInventorySnapshot> findLatestConsumerInventory(String registryHash) {
        return databaseClient.sql("""
                SELECT inventory_json
                FROM agent_legacy_consumer_inventories
                WHERE registry_hash = :registryHash
                ORDER BY observed_at DESC, recorded_at DESC, snapshot_id DESC
                LIMIT 1
                """)
            .bind("registryHash", registryHash)
            .map((row, metadata) -> decode(
                row.get("inventory_json", String.class), ConsumerInventorySnapshot.class))
            .one();
    }

    @Override
    public Mono<ClosureEvidence> appendClosureEvidence(ClosureEvidence evidence) {
        ClosureEvidence value = Objects.requireNonNull(evidence, "evidence");
        return appendDocument(
            "SELECT stored_hash, created_new FROM append_agent_legacy_closure_evidence(:json, :documentHash)",
            value,
            value.evidenceHash());
    }

    @Override
    public Mono<ClosureEvidence> findLatestClosureEvidence(String registryHash) {
        return databaseClient.sql("""
                SELECT closure_json
                FROM agent_legacy_closure_evidence
                WHERE registry_hash = :registryHash
                ORDER BY decided_at DESC, recorded_at DESC, closure_id DESC
                LIMIT 1
                """)
            .bind("registryHash", registryHash)
            .map((row, metadata) -> decode(
                row.get("closure_json", String.class), ClosureEvidence.class))
            .one();
    }

    @Override
    public Mono<TrafficWindowSnapshot> readTrafficWindow(
        String registryHash,
        String entrypointId,
        Instant windowStart,
        Instant windowEnd
    ) {
        return databaseClient.sql("""
                WITH bounds AS (
                    SELECT CAST(:windowStart AS TIMESTAMP WITH TIME ZONE) AS window_start,
                           CAST(:windowEnd AS TIMESTAMP WITH TIME ZONE) AS window_end
                ),
                registry_entry AS (
                    SELECT entry
                    FROM agent_legacy_retirement_registries registry,
                         LATERAL jsonb_array_elements(
                             registry.registry_json::JSONB -> 'entries') entry
                    WHERE registry.registry_hash = :registryHash
                      AND entry ->> 'id' = :entrypointId
                ),
                required_probes AS (
                    SELECT probes.probe_id
                    FROM registry_entry,
                         LATERAL jsonb_array_elements_text(
                             COALESCE(registry_entry.entry -> 'requiredProbeIds', '[]'::JSONB)
                         ) AS probes(probe_id)
                ),
                complete_intervals AS (
                    SELECT item.probe_id,
                           GREATEST(item.started_at, bounds.window_start) AS interval_start,
                           LEAST(item.ended_at, bounds.window_end) AS interval_end
                    FROM agent_legacy_traffic_coverage item CROSS JOIN bounds
                    WHERE item.registry_hash = :registryHash
                      AND item.entrypoint_id = :entrypointId
                      AND item.coverage_status = 'COMPLETE'
                      AND item.ended_at > bounds.window_start
                      AND item.started_at < bounds.window_end
                ),
                ordered_intervals AS (
                    SELECT probe_id, interval_start, interval_end,
                           MAX(interval_end) OVER (
                               PARTITION BY probe_id
                               ORDER BY interval_start, interval_end
                               ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
                           ) AS previous_end
                    FROM complete_intervals
                    WHERE interval_end > interval_start
                ),
                coverage_by_probe AS (
                    SELECT ordered_intervals.probe_id,
                           bounds.window_start, bounds.window_end,
                           MIN(ordered_intervals.interval_start) AS first_start,
                           MAX(ordered_intervals.interval_end) AS last_end,
                           COALESCE(BOOL_AND(
                               ordered_intervals.interval_start <= COALESCE(
                                   ordered_intervals.previous_end, bounds.window_start)
                           ), FALSE) AS no_gaps
                    FROM bounds JOIN ordered_intervals ON TRUE
                    GROUP BY ordered_intervals.probe_id,
                             bounds.window_start, bounds.window_end
                ),
                incomplete_by_probe AS (
                    SELECT item.probe_id, COUNT(*) AS incomplete_count
                    FROM agent_legacy_traffic_coverage item CROSS JOIN bounds
                    WHERE item.registry_hash = :registryHash
                      AND item.entrypoint_id = :entrypointId
                      AND item.coverage_status <> 'COMPLETE'
                      AND item.ended_at > bounds.window_start
                      AND item.started_at < bounds.window_end
                    GROUP BY item.probe_id
                ),
                probe_summary AS (
                    SELECT bounds.window_start, bounds.window_end,
                           COUNT(required_probes.probe_id) AS required_probe_count,
                           COUNT(required_probes.probe_id) FILTER (
                               WHERE coverage.first_start <= bounds.window_start
                                 AND coverage.last_end >= bounds.window_end
                                 AND coverage.no_gaps
                                 AND COALESCE(incomplete.incomplete_count, 0) = 0
                           ) AS covered_probe_count,
                           COALESCE(SUM(incomplete.incomplete_count), 0) AS incomplete_count
                    FROM bounds
                    LEFT JOIN required_probes ON TRUE
                    LEFT JOIN coverage_by_probe coverage
                        ON coverage.probe_id = required_probes.probe_id
                    LEFT JOIN incomplete_by_probe incomplete
                        ON incomplete.probe_id = required_probes.probe_id
                    GROUP BY bounds.window_start, bounds.window_end
                ),
                traffic_summary AS (
                    SELECT COUNT(*) AS traffic_count, MAX(item.occurred_at) AS last_traffic_at
                    FROM agent_legacy_traffic_events item CROSS JOIN bounds
                    WHERE item.entrypoint_id = :entrypointId
                      AND item.occurred_at >= bounds.window_start
                      AND item.occurred_at < bounds.window_end + INTERVAL '15 minutes'
                )
                SELECT probes.window_start, probes.window_end,
                       probes.required_probe_count,
                       probes.covered_probe_count,
                       probes.incomplete_count,
                       traffic.traffic_count,
                       traffic.last_traffic_at
                FROM probe_summary probes
                CROSS JOIN traffic_summary traffic
                """)
            .bind("registryHash", registryHash)
            .bind("entrypointId", entrypointId)
            .bind("windowStart", offset(windowStart))
            .bind("windowEnd", offset(windowEnd))
            .map((row, metadata) -> {
                Instant start = instant(row.get("window_start", OffsetDateTime.class));
                Instant end = instant(row.get("window_end", OffsetDateTime.class));
                long requiredProbeCount = number(row.get("required_probe_count"));
                long coveredProbeCount = number(row.get("covered_probe_count"));
                long incompleteCount = number(row.get("incomplete_count"));
                CoverageStatus status = requiredProbeCount > 0
                    && coveredProbeCount == requiredProbeCount && incompleteCount == 0
                    ? CoverageStatus.COMPLETE
                    : requiredProbeCount == 0 && incompleteCount == 0
                        ? CoverageStatus.UNKNOWN
                        : CoverageStatus.INCOMPLETE;
                return new TrafficWindowSnapshot(
                    registryHash,
                    entrypointId,
                    start,
                    end,
                    status,
                    number(row.get("traffic_count")),
                    instant(row.get("last_traffic_at", OffsetDateTime.class)),
                    incompleteCount,
                    requiredProbeCount,
                    coveredProbeCount);
            })
            .one()
            .switchIfEmpty(storageError("Traffic window query returned no row"));
    }

    @Override
    public Mono<RetirementAssessment> appendAssessment(RetirementAssessment assessment) {
        RetirementAssessment value = Objects.requireNonNull(assessment, "assessment");
        return appendDocument(
            "SELECT stored_hash, created_new FROM append_agent_legacy_retirement_assessment(:json, :documentHash)",
            value,
            value.assessmentHash());
    }

    private <T> Mono<T> appendDocument(String sql, T value, String expectedStoredHash) {
        EncodedDocument document;
        try {
            String json = mapper.writeValueAsString(value);
            document = new EncodedDocument(json, hashing.sha256(json));
        } catch (JsonProcessingException error) {
            return Mono.error(new IllegalStateException("Retirement evidence cannot be encoded", error));
        }
        return databaseClient.sql(sql)
            .bind("json", document.json())
            .bind("documentHash", document.documentHash())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(storageError("Retirement evidence was not stored"))
            .flatMap(storedHash -> storedHash.equals(expectedStoredHash)
                ? Mono.just(value)
                : Mono.error(new IllegalStateException("Stored retirement evidence hash differs")));
    }

    private <T> T decode(String json, Class<T> type) {
        try {
            return mapper.readValue(Objects.requireNonNull(json, "json"), type);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Stored retirement evidence cannot be decoded", error);
        }
    }

    private <T> Mono<T> storageError(String message) {
        return Mono.error(new IllegalStateException(message));
    }

    private OffsetDateTime offset(Instant value) {
        return Objects.requireNonNull(value, "instant").atOffset(ZoneOffset.UTC);
    }

    private Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private record EncodedDocument(String json, String documentHash) {
    }
}
