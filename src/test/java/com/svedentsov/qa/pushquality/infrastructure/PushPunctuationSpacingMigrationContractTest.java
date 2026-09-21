package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushPunctuationSpacingMigrationContractTest {

    private static final Path V619 = Path.of(
        "src/main/resources/db/migration/"
            + "V619__Allow_punctuation_spacing_fraction_scoring.sql"
    );

    @Test
    void keepsPunctuationSpacingAvailableOnlyAsAContinuousCapability()
        throws IOException {
        String sql = Files.readString(V619);

        assertThat(sql)
            .contains("PUNCTUATION_SPACING_FRACTION")
            .contains("ELSIF mode <> 'CONTINUOUS'")
            .contains("ineligible global evaluator runtime survived V619")
            .doesNotContain("TOV_PUNCTUATION_SPACING")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("INSERT INTO push_evaluator_template_definitions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }
}
