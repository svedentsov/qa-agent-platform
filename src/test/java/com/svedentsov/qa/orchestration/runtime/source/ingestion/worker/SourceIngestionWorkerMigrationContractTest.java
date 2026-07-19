package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SourceIngestionWorkerMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V327__Create_agent_source_ingestion_worker_receipts.sql";

    @Test
    void migrationRequiresExactLeaseLineageImmutableCheckpointsAndReadyProof() {
        String sql = resource(MIGRATION);

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_source_extraction_results",
                "CREATE TABLE IF NOT EXISTS agent_source_indexing_receipts",
                "claim_token UUID NOT NULL",
                "extraction_event.claim_token IS DISTINCT FROM NEW.claim_token",
                "indexing_event.claim_token IS DISTINCT FROM NEW.claim_token",
                "agent_source_legacy_version_lineage",
                "agent_source_file_upload_receipts",
                "source extraction result content hash mismatch",
                "agent source ingestion worker receipts are append-only",
                "indexed_chunk_count > 0",
                "cannot become READY without an indexing receipt",
                "trg_agent_source_ready_indexing_receipt",
                "DEFERRABLE INITIALLY DEFERRED",
                "trg_agent_source_ready_upload_lineage_deferred",
                "trg_agent_source_ready_legacy_lineage_deferred",
                "registered_version.status <> 'EXTRACTING'"
        );
    }

    @Test
    void productionSchedulerIsDefaultOffAndStageFinalizationIsTransactional() throws Exception {
        ConditionalOnProperty condition = SourceIngestionWorkerScheduler.class
                .getAnnotation(ConditionalOnProperty.class);
        assertThat(condition).isNotNull();
        assertThat(condition.matchIfMissing()).isFalse();
        assertThat(condition.havingValue()).isEqualTo("true");

        String application = resource("/application.yml");
        assertThat(application).contains(
                "source-ingestion-worker:",
                "APP_AGENT_WORKFLOW_SOURCE_INGESTION_WORKER_ENABLED:false"
        );

        assertThat(SourceIngestionStageFinalizer.class.getDeclaredMethod(
                "completeExtraction",
                com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent.class,
                SourceIngestionWorkItem.class,
                SourceExtractionDraft.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(SourceIngestionStageFinalizer.class.getDeclaredMethod(
                "completeIndexing",
                com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent.class,
                SourceIngestionWorkItem.class,
                SourceExtractionResult.class,
                long.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
    }

    private String resource(String path) {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
