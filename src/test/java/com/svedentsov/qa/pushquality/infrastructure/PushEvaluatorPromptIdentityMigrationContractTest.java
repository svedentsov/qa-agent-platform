package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorPromptIdentityMigrationContractTest {

    @Test
    void expandsPromptIdentityWithoutMutatingLegacyRows() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V554__Generalize_evaluator_prompt_definition_identity.sql"
        ));

        assertThat(sql)
                .contains("DROP CONSTRAINT chk_push_evaluator_prompt_definition_code")
                .contains("'CLAIM_EXTRACT'")
                .contains("'REMEDIATION_PLAN'")
                .contains("^[A-Z][A-Z0-9_]{1,119}$")
                .contains("chk_push_evaluator_legacy_mapping_code")
                .doesNotContain("UPDATE push_evaluator_prompt_versions")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }
}
