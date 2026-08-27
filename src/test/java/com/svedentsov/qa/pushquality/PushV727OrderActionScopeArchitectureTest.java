package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushV727OrderActionScopeArchitectureTest {

    @Test
    void immutableEvaluatorAndProfileSuccessorsHaveTheSameNarrowOwnerDelta()
        throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V727__Exclude_order_actions_from_product_scenarios.sql"
        ));
        String publisher = Files.readString(Path.of(
            "scripts/push-quality/Publish-V727OrderActionScopeProfile.ps1"
        ));

        assertThat(migration)
            .contains("TOV_PRODUCT_SCENARIO_FIT")
            .contains("source.version_number <> 9")
            .contains("version.version_number <> 10")
            .contains("source.successor_compiled_prompt")
            .doesNotContain("UPDATE push_evaluation_profile_publications");
        assertThat(publisher)
            .contains("EvaluatorCode = 'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("SourceVersion = 9")
            .contains("ProductionVersion = 10")
            .contains("FormulaWeightExpected = $false")
            .contains("$ExpectedChangedBindingCount = 1")
            .contains("$ExpectedChangedFormulaWeightCount = 0")
            .contains("$ExpectedChangedVersionFieldCount = 1")
            .contains("$ExpectedTargetVersion = 31")
            .contains("forbidden v32+ successors");
    }
}
