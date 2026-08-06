package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorDefinitionFamilyMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V553__Generalize_push_evaluator_definition_families.sql"
    );

    @Test
    void expandsIdentityAndBackfillsTheExistingToneOfVoiceFamily()
            throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("ADD COLUMN family_code VARCHAR(80) NOT NULL")
                .contains("SET family_code = 'TONE_OF_VOICE'")
                .contains("evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'")
                .contains("implementation_key ~ '^[A-Z][A-Z0-9_]{1,119}$'")
                .contains("family_code ~ '^[A-Z][A-Z0-9_]{1,79}$'")
                .contains("idx_push_evaluator_definitions_family_catalog")
                .doesNotContain("DROP TABLE")
                .doesNotContain("DELETE FROM");
    }
}
