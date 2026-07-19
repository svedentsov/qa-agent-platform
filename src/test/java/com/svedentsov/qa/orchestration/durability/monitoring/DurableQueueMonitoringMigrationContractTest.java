package com.svedentsov.qa.orchestration.durability.monitoring;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DurableQueueMonitoringMigrationContractTest {

    @Test
    void migrationAddsOnlyReadSideIndexesForDomainOwnedQueues() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V348__Index_durable_queue_reconciliation.sql"));

        assertThat(sql).contains(
                "idx_agent_runtime_tasks_queue_snapshot",
                "idx_agent_runtime_native_runs_queue_snapshot",
                "idx_agent_source_ingestion_queue_snapshot",
                "idx_conversation_projection_published_delivery");
        assertThat(sql).doesNotContain(
                "CREATE TABLE",
                "UPDATE ",
                "DELETE FROM",
                "DROP TABLE");
    }
}
