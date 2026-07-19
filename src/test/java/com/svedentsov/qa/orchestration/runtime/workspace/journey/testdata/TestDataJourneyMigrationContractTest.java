package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TestDataJourneyMigrationContractTest {

    @Test
    void v369DefinesAppendOnlyFailClosedLifecycleAndCleanupProof() throws IOException {
        String path = "/db/migration/V369__Create_test_data_journey.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                .toLowerCase(java.util.Locale.ROOT);
        }

        assertThat(sql)
            .contains("create table if not exists agent_test_data_lifecycle_documents")
            .contains("append_agent_test_data_document")
            .contains("before update or delete")
            .contains("before insert on agent_test_data_lifecycle_documents")
            .contains("document_hash = encode(digest")
            .contains("strategy in ('synthetic', 'masked', 'subset')")
            .contains("approval_required = true")
            .contains("cleanup_status = 'deleted'")
            .contains("successful test data decision requires verified cleanup parent")
            .contains("direct successful test data decision requires verified cleanup parent")
            .contains("test data document scope is absent or different")
            .contains("unique (workspace_id, document_kind, idempotency_key)")
            .doesNotContain("on conflict do update");
    }
}
