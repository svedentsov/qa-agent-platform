package com.svedentsov.qa.audit.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityDefinerPrivilegeV879MigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V879__Reconcile_golden_source_intent_function_privileges.sql"
    );

    @Test
    void explicitlyRebuildsTheV844OwnerOnlyChainWithTheV870RuntimeFunction()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains(
                        "ALTER FUNCTION public.reconcile_application_security_definer_privileges()",
                        "RENAME TO reconcile_application_security_definer_privileges_v844",
                        "CREATE OR REPLACE FUNCTION public.reconcile_application_security_definer_privileges()",
                        "PERFORM public.reconcile_application_security_definer_privileges_v844()",
                        "public.rotate_push_evaluator_quality_rate_card(uuid,character varying,character varying,character,numeric,numeric,numeric,numeric,timestamp with time zone,character,character varying,timestamp with time zone)",
                        "public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])",
                        "public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)",
                        "public.lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)",
                        "public.validate_golden_source_intent_observation_v870()"
                );
    }

    @Test
    void keepsOwnerExtensionPublicAndProtectedRoleChecksWithoutDefinitionRewriting()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains(
                        "SECURITY INVOKER",
                        "migration_owner",
                        "procedure.proowner",
                        "procedure.prosecdef",
                        "dependency.deptype = 'e'",
                        "REVOKE ALL ON FUNCTION %s FROM PUBLIC",
                        "protected_roles",
                        "has_function_privilege(",
                        "REVOKE ALL ON FUNCTION\n    public.reconcile_application_security_definer_privileges_v844()\n    FROM PUBLIC",
                        "SELECT public.reconcile_application_security_definer_privileges()"
                )
                .doesNotContain(
                        "pg_get_functiondef",
                        "regexp_replace",
                        "EXECUTE replace("
                );
    }
}
