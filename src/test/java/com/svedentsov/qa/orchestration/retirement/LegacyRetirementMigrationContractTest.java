package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyRetirementMigrationContractTest {

    @Test
    void migrationMakesEvidenceDurableImmutableAndImpossibleToBackfillByThirtyDays() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V376__Create_legacy_retirement_evidence.sql"));

        assertTrue(sql.contains("agent_legacy_traffic_events"));
        assertTrue(sql.contains("probe_id         VARCHAR(180)"));
        assertTrue(sql.contains("agent_legacy_traffic_coverage"));
        assertTrue(sql.contains("agent_legacy_consumer_inventories"));
        assertTrue(sql.contains("append_agent_legacy_traffic_event"));
        assertTrue(sql.contains("Traffic call probe is not connected and declared"));
        assertTrue(sql.contains("append_agent_legacy_traffic_coverage"));
        assertTrue(sql.contains("ended_at - started_at <= INTERVAL '10 minutes'"));
        assertTrue(sql.contains("started_at >= recorded_at - INTERVAL '20 minutes'"));
        assertTrue(sql.contains("coverage_status <> 'COMPLETE' OR failed_event_count = 0"));
        assertTrue(sql.contains("observed_at >= recorded_at - INTERVAL '24 hours'"));
        assertTrue(sql.contains("evaluated_at >= evidence_cutoff + INTERVAL '11 minutes'"));
        assertTrue(sql.contains("pg_advisory_xact_lock"));
        assertTrue(sql.contains("Zero-consumer proof is missing or incomplete"));
        assertTrue(sql.contains("Legacy traffic exists in the protected window"));
        assertTrue(sql.contains("Continuous 30-day coverage is missing"));
        assertTrue(sql.contains("Legacy retirement evidence is append-only"));
        assertTrue(sql.contains("BEFORE UPDATE OR DELETE OR TRUNCATE"));
        assertTrue(sql.contains("READY_FOR_HUMAN_REVIEW"));
        assertFalse(sql.toLowerCase().contains("generate_series"));
    }
}
