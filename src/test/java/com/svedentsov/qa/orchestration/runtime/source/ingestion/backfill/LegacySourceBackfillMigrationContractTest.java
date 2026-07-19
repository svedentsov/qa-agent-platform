package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LegacySourceBackfillMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql";

    @Test
    void migrationDefinesStableOriginIdentityAndAppendOnlyVersionLineage() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_source_legacy_origins",
                "PRIMARY KEY (origin_type, origin_id)",
                "UNIQUE (origin_type, origin_id, source_id)",
                "FOREIGN KEY (canonical_origin_type, canonical_origin_id)",
                "FOREIGN KEY (source_id, last_version_id)",
                "CREATE TABLE IF NOT EXISTS agent_source_legacy_version_lineage",
                "previous_version_id UUID",
                "UNIQUE (source_id, version_id)",
                "Previous observed version",
                "A-to-B-to-A history"
        );
        assertThat(sql).contains("'FILE_METADATA'", "'KNOWLEDGE_PAGE'", "'CANONICAL'", "'DERIVED'");
    }

    @Test
    void quarantineCanExistWithoutFabricatedContentVersion() {
        String sql = resource();

        assertThat(sql).contains(
                "A quarantined origin may intentionally have no version",
                "last_observed_content_hash VARCHAR(64)",
                "last_version_id UUID",
                "state IN ('DISCOVERED', 'MIGRATED', 'RECONCILED', 'QUARANTINED', 'FAILED')",
                "'SOURCE_GONE'",
                "'SOURCE_FORBIDDEN'",
                "SHA-256 of bytes actually read through ArtifactStorage"
        );
        assertThat(sql).doesNotContain(
                "COALESCE(last_observed_content_hash",
                "md5(",
                "digest(origin_id",
                "placeholder hash"
        );
    }

    @Test
    void itemPersistenceMethodsAreTransactional() throws NoSuchMethodException {
        assertThat(DatabaseLegacySourceBackfillPersistence.class.getDeclaredMethod(
                "migrateVerifiedRaw",
                LegacyFileRecord.class,
                LegacyRawArtifact.class,
                java.util.List.class,
                java.util.UUID.class
        ).isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(DatabaseLegacySourceBackfillPersistence.class.getDeclaredMethod(
                "quarantine",
                LegacyFileRecord.class,
                java.util.List.class,
                java.util.UUID.class,
                com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode.class,
                String.class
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
