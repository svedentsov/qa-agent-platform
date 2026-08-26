package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProjectDictionaryDraftAbandonV765MigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V765__Allow_project_dictionary_draft_abandonment.sql"
    );

    @Test
    void migrationAddsOnlyTheDraftAbandonmentEvent() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "ALTER TABLE push_project_dictionary_events",
                "DROP CONSTRAINT chk_push_project_dictionary_event_type",
                "'DRAFT_CREATED'",
                "'DRAFT_UPDATED'",
                "'DRAFT_ABANDONED'",
                "'VERSION_PUBLISHED'"
        );
        assertThat(sql).doesNotContain(
                "DELETE FROM push_project_dictionary_versions",
                "DROP TRIGGER",
                "DISABLE TRIGGER"
        );
    }
}
