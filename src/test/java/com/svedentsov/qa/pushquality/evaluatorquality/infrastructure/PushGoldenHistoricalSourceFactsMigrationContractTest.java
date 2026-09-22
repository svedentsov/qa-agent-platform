package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushGoldenHistoricalSourceFactsMigrationContractTest {
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V893__Migrate_historical_golden_source_facts.sql"
    );
    private static final Path NATIVE_ADMISSION_REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/"
            + "infrastructure/PostgresPushGoldenNativeAdmissionRepository.java"
    );
    private static final Path DATASET_REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/"
            + "infrastructure/PostgresPushGoldenDatasetRepository.java"
    );
    private static final Path DATASET_CORPUS_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality/"
            + "application/PushGoldenDatasetCorpusService.java"
    );

    @Test
    void movesHistoricalOverlapFactsWithoutCreatingAnotherPayloadReader()
        throws Exception {
        String migration = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        String repository = Files.readString(
            NATIVE_ADMISSION_REPOSITORY,
            StandardCharsets.UTF_8
        );
        String datasetRepository = Files.readString(
            DATASET_REPOSITORY, StandardCharsets.UTF_8
        );
        String corpusService = Files.readString(
            DATASET_CORPUS_SERVICE, StandardCharsets.UTF_8
        );

        assertThat(migration)
            .contains("push_quality_golden_historical_source_facts")
            .contains("content_sha256")
            .contains("normalized_sha256")
            .contains("fact_sha256")
            .contains("GOLDEN_HISTORICAL_SOURCE_FACT_IMMUTABLE")
            .contains("pg_get_functiondef")
            .contains("validate_push_quality_golden_ds_source_v769")
            .contains("Golden historical source fact backfill integrity mismatch")
            .doesNotContain("artifact_locator")
            .doesNotContain("COPY ")
            .doesNotContain(".ps1")
            .doesNotContain("Cipher");

        assertThat(repository)
            .contains("push_quality_golden_historical_source_facts historical")
            .doesNotContain("push_quality_golden_source_items legacy");
        assertThat(datasetRepository)
            .contains("push_quality_golden_historical_source_facts historical")
            .contains("HISTORICAL_GOLDEN")
            .doesNotContain("push_quality_golden_source_items source")
            .doesNotContain("LEGACY_GOLDEN");
        assertThat(corpusService)
            .contains("resolveHistoricalFact")
            .doesNotContain("case \"LEGACY_GOLDEN\"")
            .doesNotContain(".readGoldenSource(");
    }
}
