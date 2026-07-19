package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SourceIngestionMigrationContractTest {

    private static final String MIGRATION = "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";

    @Test
    void migrationDefinesIdempotentOutboxLeaseCasAndDeadLetterIndexes() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_source_ingestion_outbox",
                "FOREIGN KEY (source_id, version_id)",
                "REFERENCES agent_source_versions(source_id, version_id)",
                "UNIQUE (idempotency_key)",
                "UNIQUE (version_id, stage)",
                "claim_token UUID",
                "lease_expires_at TIMESTAMPTZ",
                "attempt_count INTEGER NOT NULL",
                "max_attempts INTEGER NOT NULL",
                "optimistic_version BIGINT NOT NULL",
                "idx_agent_source_ingestion_outbox_available",
                "idx_agent_source_ingestion_outbox_expired_claim",
                "idx_agent_source_ingestion_outbox_dead_letter",
                "WHERE status IN ('PENDING', 'RETRY_WAIT')",
                "WHERE status = 'CLAIMED'",
                "WHERE status = 'DEAD_LETTER'"
        );
        Arrays.stream(SourceIngestionStage.values())
                .forEach(stage -> assertThat(sql).contains("'" + stage.name() + "'"));
        Arrays.stream(SourceOutboxStatus.values())
                .forEach(status -> assertThat(sql).contains("'" + status.name() + "'"));
    }

    @Test
    void migrationDefinesAuditableCasBackfillCounters() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_source_backfill_runs",
                "run_key VARCHAR(255) NOT NULL",
                "discovered_count BIGINT NOT NULL",
                "migrated_count BIGINT NOT NULL",
                "reconciled_count BIGINT NOT NULL",
                "quarantined_count BIGINT NOT NULL",
                "failed_count BIGINT NOT NULL",
                "checkpoint JSONB NOT NULL",
                "optimistic_version BIGINT NOT NULL",
                "idx_agent_source_backfill_runs_status"
        );
        Arrays.stream(SourceBackfillStatus.values())
                .forEach(status -> assertThat(sql).contains("'" + status.name() + "'"));
    }

    @Test
    void migrationIsExplicitlyFoundationOnly() {
        String sql = resource();

        assertThat(sql).contains("adds no worker", "enables", "no legacy dual-write path");
        assertThat(sql).doesNotContain(
                "CREATE TRIGGER ON file_metadata",
                "UPDATE file_metadata",
                "INSERT INTO agent_source_ingestion_outbox SELECT"
        );
    }

    @Test
    void lifecycleMethodsKeepVersionAndOutboxMutationsInOneTransaction() throws NoSuchMethodException {
        assertThat(SourceIngestionLifecycleService.class.getDeclaredMethod(
                "scheduleExtraction", UUID.class, UUID.class, String.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(SourceIngestionLifecycleService.class.getDeclaredMethod(
                "completeExtraction", SourceIngestionOutboxEvent.class, String.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(SourceIngestionLifecycleService.class.getDeclaredMethod(
                "completeIndexing", SourceIngestionOutboxEvent.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
    }

    private String resource() {
        try (InputStream stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).as("migration resource %s", MIGRATION).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + MIGRATION, error);
        }
    }
}
