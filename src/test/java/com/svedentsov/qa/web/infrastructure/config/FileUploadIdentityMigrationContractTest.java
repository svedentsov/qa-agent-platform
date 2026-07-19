package com.svedentsov.qa.web.infrastructure.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FileUploadIdentityMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V428__Allow_distinct_file_uploads_with_same_name.sql";

    @Test
    void filenameIndexIsNonUniqueSoUploadIdentityRemainsTheFileId() {
        String sql = resource();

        assertThat(sql).contains(
                "DROP INDEX IF EXISTS idx_file_metadata_user_name_file_name",
                "CREATE INDEX IF NOT EXISTS idx_file_metadata_user_name_file_name",
                "ON file_metadata (user_name, file_name)"
        );
        assertThat(sql).doesNotContain("CREATE UNIQUE INDEX");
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
