package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticV1BudgetMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V581__Align_semantic_budget_with_v1_configurable_profiles.sql"
    );

    @Test
    void durableBudgetAdmitsOnlyTheCanonicalV1ProfileSchema()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "active_profile_schema <> 'push-evaluation-profile-v1'",
                "row_call_limit := 147",
                "row_token_limit := 3500000",
                "row_configurable_evaluator_calls >= 128"
        );
        assertThat(migration).contains(
                "position('push-evaluation-profile-v2' IN function_definition)",
                "position('push-evaluation-profile-v3' IN function_definition)"
        );
    }

    @Test
    void migrationKeepsTheStableDatabaseApiAndExistingPrivileges()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "reserve_push_semantic_budget_attempt_schema_aware",
                "EXECUTE function_definition",
                "assert_v1_configurable_evaluator_budget"
        );
        assertThat(migration).doesNotContain("DROP FUNCTION");
    }
}
