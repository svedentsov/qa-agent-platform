package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticRetentionMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V497__Add_push_semantic_clustering_retention.sql"
    );
    private static final Path PRIVILEGE_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V498__Reconcile_push_semantic_retention_privileges.sql"
    );
    private static final Path PROJECTION_REPAIR_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V499__Repair_push_semantic_row_projection_retention.sql"
    );
    private static final Path REPOSITORY = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/"
                    + "infrastructure/PostgresPushRetentionRepository.java"
    );

    @Test
    void purgeIsFencedByClaimDatabaseClockAndAuthoritativeSourceDeadline()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");

        assertThat(normalized)
                .contains(
                        "purge_push_semantic_clustering_source_data("
                )
                .contains("LANGUAGE plpgsql")
                .contains("SECURITY DEFINER")
                .contains(
                        "SET search_path = pg_catalog, public, pg_temp"
                )
                .contains("work.status = 'CLAIMED'")
                .contains(
                        "work.work_type IN "
                                + "('DRAFT_SOURCE', 'TERMINAL_SOURCE')"
                )
                .contains("work.lease_owner = target_lease_owner")
                .contains("work.lease_token = target_lease_token")
                .contains(
                        "work.lease_expires_at > clock_timestamp()"
                )
                .contains(
                        "run.source_state IN ('EXPIRED', 'DELETED')"
                )
                .contains(
                        "receipt.retention_deadline "
                                + "IS DISTINCT FROM authoritative_deadline"
                )
                .contains(
                        "embedding.retention_deadline "
                                + "IS DISTINCT FROM authoritative_deadline"
                )
                .contains(
                        "semantic clustering retention scope or "
                                + "deadline diverges"
                );
    }

    @Test
    void purgeClearsRowProjectionThenDeletesDerivedDataInFkOrder()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        int clearProjection = ddl.indexOf(
                "UPDATE push_evaluation_rows evaluation_row"
        );
        int memberships = ddl.indexOf(
                "DELETE FROM push_semantic_cluster_memberships membership"
        );
        int embeddings = ddl.indexOf(
                "DELETE FROM push_semantic_content_embeddings embedding"
        );
        int receipts = ddl.indexOf(
                "DELETE FROM push_semantic_clustering_runs receipt"
        );

        assertThat(clearProjection).isGreaterThanOrEqualTo(0);
        assertThat(memberships).isGreaterThan(clearProjection);
        assertThat(embeddings).isGreaterThan(memberships);
        assertThat(receipts).isGreaterThan(embeddings);
        assertThat(ddl)
                .contains("SET cluster_id = NULL")
                .contains(
                        "semantic clustering source-derived purge "
                                + "was incomplete"
                )
                .doesNotContain("DELETE FROM push_evaluation_clusters");
    }

    @Test
    void forwardRepairRemovesEverySemanticClusterDisplayProjection()
            throws Exception {
        String ddl = Files.readString(PROJECTION_REPAIR_MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");
        int staleRepair = ddl.indexOf(
                "UPDATE push_evaluation_rows evaluation_row"
        );
        int functionReplacement = ddl.indexOf(
                "CREATE OR REPLACE FUNCTION "
                        + "purge_push_semantic_clustering_source_data("
        );
        int purgeProjection = ddl.indexOf(
                "UPDATE push_evaluation_rows evaluation_row",
                staleRepair + 1
        );
        int memberships = ddl.indexOf(
                "DELETE FROM push_semantic_cluster_memberships membership"
        );

        assertThat(staleRepair).isGreaterThanOrEqualTo(0);
        assertThat(functionReplacement).isGreaterThan(staleRepair);
        assertThat(purgeProjection).isGreaterThan(functionReplacement);
        assertThat(memberships).isGreaterThan(purgeProjection);
        assertThat(normalized)
                .contains(
                        "WHERE evaluation_row.cluster_id IS NULL "
                                + "AND evaluation_row.display_metrics_json ?|"
                )
                .contains("SET cluster_id = NULL, display_metrics_json =")
                .contains(
                        "evaluation_row.cluster_id IS NOT NULL "
                                + "OR evaluation_row.display_metrics_json ?|"
                );
        assertThat(ddl)
                .contains(
                        "- 'semanticClusterId'",
                        "- 'semanticClusterSize'",
                        "- 'semanticUniqueContentCount'",
                        "- 'semanticNearDuplicate'",
                        "- 'semanticClusterAnalysisVersion'"
                )
                .doesNotContain("DELETE FROM push_evaluation_clusters");
    }

    @Test
    void directMutationIsDeniedAndRuntimeGetsOnlyFencedPurge()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");

        assertThat(ddl)
                .contains(
                        "guard_push_semantic_source_derived_mutation()"
                )
                .contains(
                        "semantic source-derived data require "
                                + "fenced retention purge"
                )
                .contains(
                        "'qa.push_semantic_retention_run_id'"
                );
        assertThat(normalized)
                .contains(
                        "REVOKE ALL ON FUNCTION "
                                + "purge_push_semantic_clustering_source_data("
                )
                .contains(") FROM PUBLIC")
                .contains(
                        "REVOKE DELETE ON TABLE "
                                + "push_semantic_content_embeddings "
                                + "FROM qa_runtime"
                )
                .contains(
                        "GRANT EXECUTE ON FUNCTION "
                                + "purge_push_semantic_clustering_source_data("
                );
    }

    @Test
    void retentionReceiptAndRepositoryExposeCountsOnly()
            throws Exception {
        String ddl = Files.readString(MIGRATION);
        String source = Files.readString(REPOSITORY);
        int methodStart = source.indexOf(
                "private Mono<Void> purgeSemanticClusteringSourceData"
        );
        int methodEnd = source.indexOf(
                "private Mono<Boolean> liveClaim",
                methodStart
        );
        String method = source.substring(methodStart, methodEnd);

        assertThat(ddl)
                .contains("RETURNS TABLE (")
                .contains("cleared_row_projections BIGINT")
                .contains("purged_memberships BIGINT")
                .contains("purged_embeddings BIGINT")
                .contains("purged_receipts BIGINT")
                .contains(
                        "returns bounded counts and never vector "
                                + "or content material"
                );
        assertThat(method)
                .contains(
                        "purge_push_semantic_clustering_source_data("
                )
                .doesNotContain("SELECT embedding")
                .doesNotContain("RETURNING embedding")
                .doesNotContain("content_hash")
                .doesNotContain("title")
                .doesNotContain("description")
                .doesNotContain("log.");
    }

    @Test
    void forwardReconcilerChainsV479AndAllowsOnlyRuntimeExactExecute()
            throws Exception {
        String ddl = Files.readString(PRIVILEGE_MIGRATION);
        String normalized = ddl.replaceAll("\\s+", " ");

        assertThat(ddl)
                .contains(
                        "ALTER FUNCTION "
                                + "reconcile_application_security_definer_privileges()"
                )
                .contains(
                        "RENAME TO "
                                + "reconcile_application_security_definer_privileges_v479"
                )
                .contains(
                        "PERFORM public."
                                + "reconcile_application_security_definer_privileges_v479()"
                )
                .contains("SECURITY INVOKER")
                .contains(
                        "procedure.proowner",
                        "procedure.prosecdef",
                        "dependency.deptype = 'e'",
                        "function_owner <> migration_owner",
                        "OR NOT is_security_definer",
                        "OR is_extension_member"
                )
                .contains(
                        "public.purge_push_semantic_clustering_source_data"
                                + "(uuid,uuid,uuid,character varying,uuid)"
                )
                .contains(
                        "IS DISTINCT FROM "
                                + "(protected_role = 'qa_runtime')"
                )
                .contains(
                        "SELECT "
                                + "reconcile_application_security_definer_privileges()"
                )
                .doesNotContain(
                        "GRANT EXECUTE ON ALL FUNCTIONS",
                        "ALTER DEFAULT PRIVILEGES"
                );
        assertThat(normalized)
                .contains(
                        "REVOKE ALL ON FUNCTION "
                                + "public."
                                + "purge_push_semantic_clustering_source_data("
                )
                .contains(
                        "GRANT EXECUTE ON FUNCTION %s TO %I"
                )
                .contains(
                        "REVOKE ALL ON FUNCTION "
                                + "reconcile_application_security_definer_privileges_v479() "
                                + "FROM PUBLIC"
                )
                .contains(
                        "REVOKE ALL ON FUNCTION "
                                + "reconcile_application_security_definer_privileges() "
                                + "FROM PUBLIC"
                );
    }
}
