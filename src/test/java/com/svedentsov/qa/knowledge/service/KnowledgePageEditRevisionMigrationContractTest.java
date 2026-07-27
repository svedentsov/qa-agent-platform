package com.svedentsov.qa.knowledge.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgePageEditRevisionMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V466__Add_knowledge_page_edit_revision.sql";

    @Test
    void migrationAddsBackfilledNonNullEditorRevision() {
        String sql = resource();

        assertThat(sql).contains(
                "ADD COLUMN IF NOT EXISTS edit_revision BIGINT",
                "SET edit_revision = 0",
                "ALTER COLUMN edit_revision SET DEFAULT 0",
                "ALTER COLUMN edit_revision SET NOT NULL"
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
