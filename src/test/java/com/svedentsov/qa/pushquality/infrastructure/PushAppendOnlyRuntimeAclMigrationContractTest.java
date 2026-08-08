package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushAppendOnlyRuntimeAclMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V585__Converge_append_only_push_runtime_privileges.sql"
    );

    @Test
    void revokesMutationPrivilegesFromBothAppendOnlyRuntimeTables()
            throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("REVOKE UPDATE, DELETE")
                .contains("ON TABLE push_evaluator_profile_default_events")
                .contains("ON TABLE push_semantic_llm_exchanges")
                .contains("FROM qa_runtime");
    }
}
