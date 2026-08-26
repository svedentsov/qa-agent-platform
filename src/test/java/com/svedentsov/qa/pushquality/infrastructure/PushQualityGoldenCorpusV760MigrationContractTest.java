package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenCorpusV760MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V760__Add_golden_corpus_import_and_overlap_review.sql"
    );

    @Test
    void storesOnlyImmutableHashAndManifestImportEvidence() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("CREATE TABLE push_quality_golden_corpus_imports")
            .contains("artifact_sha256 CHAR(64) NOT NULL")
            .contains("import_manifest JSONB NOT NULL")
            .contains("input_schema_version = 'push-candidate-row-v2'")
            .contains("exact_overlap_count = 0")
            .contains("normalized_overlap_count = 0")
            .contains("trg_push_quality_golden_import_append_only_v760")
            .doesNotContain("push_title TEXT")
            .doesNotContain("push_body TEXT")
            .doesNotContain("oracle_snapshot JSONB");
    }

    @Test
    void rejectsHistoricalExactAndNormalizedOverlapAtTheDatabaseBoundary()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("validate_push_quality_golden_source_independence_v760")
            .contains("NEW.source_created_at <= cutoff")
            .contains("revision.created_at <= cutoff")
            .contains("revision.content_hash = NEW.content_sha256")
            .contains("push_quality_golden_normalized_hash_v760")
            .contains("= NEW.normalized_sha256")
            .contains("USING ERRCODE = '23505'");
    }

    @Test
    void createsAHashOnlyManualNearMatchQueue() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("CREATE TABLE push_quality_golden_overlap_candidates")
            .contains("'OTHER_GOLDEN_CORPUS', 'IMPORT_CORPUS'")
            .contains("similarity >= 0.8500000 AND similarity < 1")
            .contains("source.eligibility_status = 'NEAR_REVIEW'")
            .contains("decision IN ('ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE')")
            .contains("push_quality_golden_overlap_reviews")
            .contains("Golden near-match decision is not exact append-only evidence")
            .contains("DEFERRABLE INITIALLY DEFERRED");
    }

    @Test
    void KeepsRuntimeAclLeastPrivilege() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("REVOKE ALL ON TABLE")
            .contains("FROM PUBLIC")
            .contains("REVOKE UPDATE, DELETE, TRUNCATE ON TABLE")
            .contains("push_quality_golden_corpus_imports,")
            .contains("push_quality_golden_overlap_candidates")
            .contains("GRANT SELECT, INSERT ON TABLE")
            .contains("GRANT UPDATE (")
            .contains("status, decision, review_id, aggregate_revision, reviewed_at")
            .contains("FROM qa_runtime")
            .doesNotContain("GRANT UPDATE ON TABLE push_quality_golden_corpus_imports")
            .doesNotContain("GRANT DELETE");
    }
}
