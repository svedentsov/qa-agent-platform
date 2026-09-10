package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushV727OrderActionScopeArchitectureTest {

    @Test
    void immutableEvaluatorSuccessorHasTheNarrowOwnerDelta()
        throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V727__Exclude_order_actions_from_product_scenarios.sql"
        ));

        assertThat(migration)
            .contains("TOV_PRODUCT_SCENARIO_FIT")
            .contains("source.version_number <> 9")
            .contains("version.version_number <> 10")
            .contains("source.successor_compiled_prompt")
            .doesNotContain("UPDATE push_evaluation_profile_publications");
    }
}
