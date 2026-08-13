package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericCutoverGuardAclMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V605__Grant_numeric_cutover_guards_to_runtime.sql"
    );

    @Test
    void grantsOnlyTheNumericCutoverGuardFunctionsToRuntime() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
            "push_numeric_v2_runtime_eligible(JSONB) TO qa_runtime",
            "push_numeric_v2_publication_eligible(JSONB) TO qa_runtime",
            "guard_push_numeric_v2_template_labels() TO qa_runtime",
            "guard_push_numeric_v2_prompt_labels() TO qa_runtime",
            "has_function_privilege(",
            "numeric cutover guard ACL is incomplete"
        ).doesNotContain(
            "GRANT ALL",
            "TO PUBLIC",
            "GRANT EXECUTE ON ALL FUNCTIONS",
            "ALTER DEFAULT PRIVILEGES"
        );
    }
}
