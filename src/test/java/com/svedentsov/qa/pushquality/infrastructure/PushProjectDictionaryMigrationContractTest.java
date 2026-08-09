package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProjectDictionaryMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V529__Create_tone_of_voice_project_references.sql"
    );

    @Test
    void migrationIsProjectScopedVersionedAndAppendOnly() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "CREATE TABLE push_tov_project_reference_versions",
                "CREATE TABLE push_tov_project_reference_drafts",
                "CREATE TABLE push_tov_project_reference_commands",
                "CREATE TABLE push_tov_project_reference_events",
                "entries_ciphertext BYTEA NOT NULL",
                "entries_plaintext_sha256 VARCHAR(64) NOT NULL",
                "entries_plaintext_bytes INTEGER NOT NULL",
                "UNIQUE (project_id, reference_type, version)",
                "WHERE status = 'DRAFT'",
                "guard_push_tov_reference_version_mutation",
                "Tone of Voice reference versions are immutable"
        );
        assertThat(sql).contains(
                "'EDITORIAL_LEXICON'",
                "'PAIN_WORD_LIST'",
                "'BRAND_DICTIONARY'",
                "'WORD_REPLACEMENTS'",
                "'EXCEPTIONS'",
                "'EMOJI_ALLOWLIST'"
        );
        assertThat(sql).doesNotContain(
                "entries_json",
                "COUNTRY_POLICY'",
                "HOLIDAY_POLICY'",
                "LEGAL_REFERENCE'",
                "EMOJI_COMPATIBILITY_POLICY'"
        );
    }
}
