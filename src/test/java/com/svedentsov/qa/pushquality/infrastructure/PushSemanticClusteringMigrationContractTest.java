package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticClusteringMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V496__Create_push_semantic_clustering_runtime.sql"
    );
    private static final Path OPTIONAL_ID_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V632__Allow_not_applicable_push_semantic_clustering.sql"
    );

    @Test
    void createsVersionedReceiptWithExplicitAvailabilityAndBounds()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_semantic_clustering_runs")
                .contains("UNIQUE (project_id, run_id)")
                .contains(
                        "'RUNNING', 'COMPLETED', 'PARTIAL', "
                                + "'FAILED', 'NOT_CONFIGURED'"
                )
                .contains(
                        "cosine_threshold >= 0.5 "
                                + "AND cosine_threshold < 1.0"
                )
                .contains(
                        "max_candidates_per_content BETWEEN 1 AND 128"
                )
                .contains("near_duplicate_row_count")
                .contains("effective_variant_count DOUBLE PRECISION")
                .contains("reason_counts_json JSONB")
                .contains("chk_push_semantic_clustering_runs_terminal")
                .contains("chk_push_semantic_clustering_runs_profile")
                .contains(
                        "absence is never interpreted as zero "
                                + "near-duplicates"
                );
    }

    @Test
    void createsPrivateVectorStoreWithConditionalHnswAndArrayFallback()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_semantic_content_embeddings")
                .contains(
                        "fk_push_semantic_content_embeddings_receipt"
                )
                .contains("dimensions = 1024")
                .contains("pg_available_extensions")
                .contains("CREATE EXTENSION IF NOT EXISTS vector")
                .contains(
                        "ADD COLUMN embedding public.vector(1024) NOT NULL"
                )
                .contains(
                        "USING hnsw "
                                + "(embedding public.vector_cosine_ops)"
                )
                .contains("ADD COLUMN embedding REAL[] NOT NULL")
                .contains(
                        "idx_push_semantic_content_embeddings_scope"
                )
                .contains(
                        "idx_push_semantic_content_embeddings_retention"
                );
        assertThat(Pattern.compile(
                "(?im)^\\s*(user_id|recipient_id|title|body|"
                        + "raw_content|normalized_content)\\s+"
        ).matcher(ddl).find()).isFalse();
    }

    @Test
    void allowsExplicitNotApplicableReceiptWhenUserIdIsAbsent()
            throws Exception {
        String ddl = Files.readString(OPTIONAL_ID_MIGRATION);

        assertThat(ddl)
                .contains("DROP CONSTRAINT "
                        + "chk_push_semantic_clustering_runs_status")
                .contains("'NOT_APPLICABLE'");
    }

    @Test
    void addsVersionedClustersAndAuthoritativeMemberships() throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("ALTER TABLE push_evaluation_clusters")
                .contains("candidate_index_version VARCHAR(160)")
                .contains("cosine_threshold NUMERIC(9,8)")
                .contains("unique_content_count INTEGER")
                .contains("semantic_near_duplicate BOOLEAN")
                .contains("members_fingerprint VARCHAR(64)")
                .contains("uq_push_evaluation_clusters_members")
                .contains("CREATE TABLE push_semantic_cluster_memberships")
                .contains("PRIMARY KEY (run_id, row_id)")
                .contains("UNIQUE (project_id, run_id, row_id)")
                .contains(
                        "idx_push_semantic_cluster_memberships_cluster"
                )
                .contains(
                        "idx_push_semantic_cluster_memberships_semantic"
                )
                .contains(
                        "Append-only authoritative row membership"
                )
                .contains(
                        "push_evaluation_rows.cluster_id "
                                + "is its read projection"
                );
    }

    @Test
    void protectsReceiptsMembershipsVectorsAndRuntimePrivileges()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");

        assertThat(ddl)
                .contains(
                        "guard_push_semantic_clustering_run_mutation()"
                )
                .contains(
                        "semantic clustering receipts cannot be "
                                + "deleted directly"
                )
                .contains(
                        "terminal semantic clustering receipt is immutable"
                )
                .contains(
                        "semantic clustering receipt identity is immutable"
                )
                .contains("trg_push_semantic_clustering_runs_guard")
                .contains(
                        "trg_push_semantic_cluster_memberships_append_only"
                )
                .contains(
                        "trg_push_semantic_content_embeddings_no_update"
                )
                .contains("reject_pushquality_append_only_mutation()")
                .contains("REVOKE ALL ON TABLE")
                .contains("FROM PUBLIC");
        assertThat(normalized)
                .contains(
                        "GRANT SELECT, INSERT, UPDATE ON TABLE "
                                + "push_semantic_clustering_runs TO qa_runtime"
                )
                .contains(
                        "GRANT SELECT, INSERT ON TABLE "
                                + "push_semantic_cluster_memberships "
                                + "TO qa_runtime"
                )
                .contains(
                        "GRANT SELECT, INSERT, DELETE ON TABLE "
                                + "push_semantic_content_embeddings "
                                + "TO qa_runtime"
                );
    }
}
