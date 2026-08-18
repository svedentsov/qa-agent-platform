package com.svedentsov.qa.audit.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityDefinerPrivilegeMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V430__Harden_security_definer_execution_privileges.sql"
    );
    private static final Path EVALUATOR_QUALITY_HARDENING = Path.of(
            "src/main/resources/db/migration/"
                    + "V753__Harden_evaluator_quality_lineage_and_release_gates.sql"
    );

    @Test
    void forwardMigrationReplacesBroadExecuteWithExactOwnerScopedAllowlists()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains("SECURITY INVOKER")
                .contains("ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public")
                .contains("REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC")
                .contains("REVOKE EXECUTE ON FUNCTIONS FROM qa_runtime")
                .contains("defaults.defaclrole <> migration_owner")
                .contains("grantee_role.rolname = 'qa_runtime'")
                .contains("dependency.deptype = 'e'")
                .contains("procedure.proowner <> migration_owner")
                .contains("procedure.prosecdef")
                .contains("has_function_privilege(")
                .contains("reconcile_application_security_definer_privileges()")
                .doesNotContain(
                        "GRANT EXECUTE ON ALL FUNCTIONS",
                        "ALTER DEFAULT PRIVILEGES FOR ROLE qa_runtime"
                );
    }

    @Test
    void runtimeAndRetentionAllowlistsContainOnlyReviewedExactSignatures()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains(
                        "public.reserve_workspace_defect_journey_command(uuid,uuid,uuid,character varying,character varying,uuid,character,bigint,character,character varying,character,timestamp with time zone)",
                        "public.complete_workspace_defect_journey_command(uuid,uuid,character)",
                        "public.append_workspace_regression_ci_receipt(uuid,uuid,uuid,character varying,character varying,character varying,character varying,character varying,integer,character,character,character varying,character varying,character,character,character,character,character,character,character varying,integer,character,character varying,timestamp with time zone,timestamp with time zone,timestamp with time zone,character,character,text)",
                        "public.create_local_j3_platform_defect(uuid,character varying,character,uuid,character varying,uuid,uuid,character,character varying,character,character,character,character varying,character varying,text,text,timestamp with time zone)",
                        "public.append_j4_local_browser_receipt(character varying,uuid,uuid,uuid,uuid,uuid,character varying,character,text,character,text,character,timestamp with time zone)",
                        "public.purge_agent_j6_local_dataset(uuid,character varying,character,timestamp with time zone)",
                        "public.audit_retention_prepare_manifest(text,integer,text,interval)",
                        "public.audit_retention_apply_manifest(uuid,text,integer,text)"
                );

        assertThat(occurrences(migration, "GRANT EXECUTE ON FUNCTION %s TO qa_runtime"))
                .isOne();
        assertThat(occurrences(
                migration,
                "GRANT EXECUTE ON FUNCTION %s TO qa_audit_retention_operator"
        )).isOne();
    }

    @Test
    void evaluatorQualityFunctionsExtendTheOwnerOnlyChainedAllowlist()
            throws IOException {
        String migration = Files.readString(EVALUATOR_QUALITY_HARDENING);
        String signature = "public.rotate_push_evaluator_quality_rate_card("
                + "uuid,character varying,character varying,character,"
                + "numeric,numeric,numeric,numeric,timestamp with time zone,"
                + "character,character varying,timestamp with time zone)";

        assertThat(migration)
                .contains(
                        "ALTER FUNCTION reconcile_application_security_definer_privileges()",
                        "reconcile_application_security_definer_privileges_v527",
                        "PERFORM public.reconcile_application_security_definer_privileges_v527()",
                        "SECURITY INVOKER",
                        signature,
                        "public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])",
                        "public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)",
                        "procedure.proowner",
                        "procedure.prosecdef",
                        "dependency.deptype = 'e'",
                        "has_function_privilege(",
                        "SELECT reconcile_application_security_definer_privileges()"
                )
                .doesNotContain(
                        "GRANT EXECUTE ON ALL FUNCTIONS",
                        "ALTER DEFAULT PRIVILEGES FOR ROLE qa_runtime"
                );
    }

    private int occurrences(String value, String fragment) {
        return (value.length() - value.replace(fragment, "").length()) / fragment.length();
    }
}
