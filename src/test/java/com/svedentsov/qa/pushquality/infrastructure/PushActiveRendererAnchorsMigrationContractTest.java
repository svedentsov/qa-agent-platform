package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushActiveRendererAnchorsMigrationContractTest {

    @Test
    void completesNumericRendererAnchorsThroughImmutableSuccessors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V704__Complete_active_numeric_renderer_anchors.sql"
        ));

        assertThat(sql)
            .contains(
                "push-evaluator-template-renderer-configuration-v2",
                "anchorTemplate",
                "{{value}} — {{label}}: {{description}}",
                "TOV_INSIGHT_UTILIZATION",
                "TOV_PRODUCT_SCENARIO_FIT",
                "INSIGHT_RUSSIAN_ORTHOGRAPHY",
                "TOV_RUSSIAN_ORTHOGRAPHY",
                "SAMOKAT-20260827-RENDERER-ANCHORS-V704",
                "version_number + 1",
                "remaining_invalid_count <> 0",
                "Active numeric renderer anchor repair failed V704 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM",
                "TRUNCATE TABLE"
            );
    }
}
