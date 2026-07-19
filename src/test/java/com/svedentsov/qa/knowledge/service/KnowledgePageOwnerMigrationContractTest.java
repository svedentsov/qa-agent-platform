package com.svedentsov.qa.knowledge.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgePageOwnerMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V324__Protect_file_backed_knowledge_page_ownership.sql";

    @Test
    void migrationBackfillsIndexesAndProtectsImmutableOwnerSnapshot() {
        String sql = resource();

        assertThat(sql).contains(
                "ADD COLUMN IF NOT EXISTS source_owner_id VARCHAR(255)",
                "SET source_owner_id = file.user_name",
                "idx_knowledge_pages_source_owner_id",
                "enforce_knowledge_page_source_owner_snapshot",
                "trg_knowledge_page_source_owner_snapshot",
                "ON DELETE SET NULL must not turn private imported content into a global page",
                "NEW.source_owner_id := OLD.source_owner_id",
                "Knowledge page source ownership cannot be transferred"
        );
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
