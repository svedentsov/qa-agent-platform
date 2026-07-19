package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FileSourceUploadMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V326__Create_agent_source_file_upload_receipts.sql";

    @Test
    void migrationDefinesAppendOnlyIdempotencyAndCanonicalLineageValidation() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_source_file_upload_receipts",
                "UNIQUE (storage_uri)",
                "UNIQUE (source_id, version_id)",
                "FOREIGN KEY (source_id, version_id)",
                "REFERENCES agent_source_versions(source_id, version_id)",
                "REFERENCES agent_source_ingestion_outbox(event_id)",
                "event_payload ->> 'sourceId'",
                "event_payload ->> 'versionId'",
                "event_payload ->> 'contentHash'",
                "event_payload ->> 'fileId'",
                "event_payload ->> 'knowledgePageId'",
                "event_payload ->> 'storageUri'",
                "event_payload ->> 'contentSizeBytes'",
                "event_payload ->> 'mimeType'",
                "agent source file upload receipts are append-only",
                "CREATE TRIGGER trg_agent_source_file_outbox_lineage",
                "file upload outbox event is missing canonical immutable source lineage",
                "must never be exposed through SourceHandle, trace, or public API DTOs"
        );
        assertThat(sql).doesNotContain(
                "REFERENCES file_metadata",
                "REFERENCES knowledge_pages",
                "ON DELETE CASCADE"
        );
    }

    @Test
    void databaseWriterKeepsWholeRegistryAndOutboxMutationTransactional() throws Exception {
        assertThat(DatabaseFileSourceUploadWriter.class.getDeclaredMethod(
                "register", FileSourceUploadRegistration.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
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
