package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRuntimeFunctionPrivilegeMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V520__Reconcile_push_runtime_function_privileges.sql"
    );

    @Test
    void reconciliationOwnsTheExactBudgetAndBatchFunctionAllowlist()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains(
                        "reconcile_application_security_definer_privileges_v498",
                        "SECURITY INVOKER",
                        "PERFORM public.reconcile_application_security_definer_privileges_v498()",
                        "reserve_push_semantic_budget_attempt",
                        "record_push_semantic_budget_usage",
                        "stage_push_evaluation_batch",
                        "promote_push_evaluation_batch",
                        "procedure.prosecdef",
                        "dependency.deptype = 'e'",
                        "REVOKE ALL ON FUNCTION %s FROM PUBLIC",
                        "GRANT EXECUTE ON FUNCTION %s TO %I",
                        "protected_role = 'qa_runtime'",
                        "SELECT reconcile_application_security_definer_privileges()"
                )
                .doesNotContain(
                        "SECURITY DEFINER\nSET search_path",
                        "GRANT EXECUTE ON ALL FUNCTIONS",
                        "TO PUBLIC"
                );
    }
}
