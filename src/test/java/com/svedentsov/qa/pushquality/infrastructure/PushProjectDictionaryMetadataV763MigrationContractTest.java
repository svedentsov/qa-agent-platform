package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProjectDictionaryMetadataV763MigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V763__Version_project_dictionary_metadata.sql";

    @Test
    void versionsUserAuthoredPresentationWithDraftAndPublishedContents()
        throws Exception {
        String sql = readMigration();

        assertThat(sql).contains(
            "ALTER TABLE push_project_dictionary_drafts",
            "ADD COLUMN display_name VARCHAR(160)",
            "ADD COLUMN description VARCHAR(1000)",
            "ALTER TABLE push_project_dictionary_versions",
            "ALTER COLUMN display_name SET NOT NULL",
            "ALTER COLUMN description SET NOT NULL",
            "chk_push_project_dictionary_draft_metadata",
            "chk_push_project_dictionary_version_metadata"
        );
    }

    @Test
    void backfillsImmutableVersionsUnderTheExactGuardOnly() throws Exception {
        String sql = readMigration();

        assertThat(sql).contains(
            "LOCK TABLE push_project_dictionary_versions "
                + "IN ACCESS EXCLUSIVE MODE",
            "DISABLE TRIGGER "
                + "trg_guard_push_project_dictionary_version_update",
            "ENABLE TRIGGER "
                + "trg_guard_push_project_dictionary_version_update"
        ).doesNotContain(
            "DISABLE TRIGGER ALL",
            "session_replication_role",
            "DELETE FROM push_project_dictionary_versions",
            "TRUNCATE TABLE"
        );
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
