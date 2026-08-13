package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericHardCutoverMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V604__Retire_categorical_push_profiles_for_numeric_cutover.sql"
    );

    @Test
    void retiresCategoricalProfilesWithoutRewritingHistoricalPayloads()
        throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
            .contains("push_numeric_v2_runtime_eligible")
            .contains("push_numeric_v2_publication_eligible")
            .contains("push-evaluator-score-scale-v2")
            .contains("CONTINUOUS")
            .contains("BINARY")
            .contains("NOT VALID")
            .contains("availability_status = 'RETIRED'")
            .contains("PROFILE_RETIRED")
            .contains("PCQG_E11_NUMERIC_V2_CUTOVER")
            .contains("DEFAULT_CHANGED")
            .contains("ineligible profile remains selectable");
        assertThat(sql)
            .doesNotContain("DELETE FROM push_evaluation_profiles")
            .doesNotContain("DELETE FROM push_profile_publication_snapshots")
            .doesNotContain("UPDATE push_profile_publication_snapshots")
            .doesNotContain("UPDATE push_evaluator_profile_publications");
    }
}
