package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SourceIngestionVersionedEventMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V354__Version_source_ingestion_events.sql";

    @Test
    void migrationIsAdditiveVersionedAndProtectsEventIdentity() throws Exception {
        String sql;
        try (InputStream input = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql).contains(
                "ADD COLUMN IF NOT EXISTS event_schema_version",
                "GENERATED ALWAYS AS",
                "EXTRACTION_REQUESTED",
                "INDEXING_REQUESTED",
                "chk_agent_source_ingestion_event_schema",
                "guard_agent_source_ingestion_event_identity",
                "source ingestion event identity and payload are immutable"
        );
        assertThat(sql).doesNotContain(
                "DROP TABLE agent_source_ingestion_outbox",
                "TRUNCATE agent_source_ingestion_outbox",
                "DELETE FROM agent_source_ingestion_outbox"
        );
    }
}
