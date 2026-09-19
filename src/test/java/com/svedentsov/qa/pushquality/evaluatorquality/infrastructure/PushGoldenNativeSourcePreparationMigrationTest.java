package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenNativeSourcePreparationMigrationTest {
    @Test
    void migrationDefinesAnImmutablePostgresStagingBoundary() throws Exception {
        String migration = Files.readString(
            Path.of("src/main/resources/db/migration/V871__Add_native_golden_source_preparation.sql"),
            StandardCharsets.UTF_8
        );

        assertThat(migration)
            .contains("push_quality_golden_native_source_candidates")
            .contains("import_id")
            .contains("ordinal")
            .contains("source_intent_hash")
            .contains("lineage_hash")
            .contains("candidate_hash")
            .contains("oracle_free")
            .contains("'STAGED'")
            .contains("'REJECTED'")
            .contains("'PROMOTED'")
            .contains("prepared_wave_id")
            .contains("GOLDEN_DATASET_SOURCE")
            .contains("reference_sha256")
            .contains("BEFORE UPDATE OR DELETE")
            .doesNotContain(".ps1")
            .doesNotContain("COPY ")
            .doesNotContain("Cipher");
    }
}
