package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorImplementationKeyRemovalMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V584__Remove_push_evaluator_implementation_key.sql"
    );

    @Test
    void removesRetiredTemplateIdentityFromEvaluatorDefinitions() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("DROP CONSTRAINT chk_push_evaluator_definition_ownership")
                .contains("DROP COLUMN implementation_key")
                .contains("CREATE OR REPLACE FUNCTION "
                        + "guard_push_evaluator_definition_mutation()")
                .doesNotContain("NEW.implementation_key")
                .doesNotContain("OLD.implementation_key");
    }
}
