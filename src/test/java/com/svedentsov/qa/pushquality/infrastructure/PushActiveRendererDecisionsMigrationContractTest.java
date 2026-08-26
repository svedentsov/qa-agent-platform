package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushActiveRendererDecisionsMigrationContractTest {

    @Test
    void completesAllMandatoryDecisionsThroughImmutableSuccessors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V703__Complete_active_evaluator_renderer_decisions.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_INSIGHT_UTILIZATION",
                "TOV_PRODUCT_SCENARIO_FIT",
                "INSIGHT_RUSSIAN_ORTHOGRAPHY",
                "TOV_RUSSIAN_ORTHOGRAPHY",
                "reviewFactCheck",
                "Нужна проверка фактов",
                "deferred",
                "Отложено до получения контекста",
                "SAMOKAT-20260827-RENDERER-DECISIONS-V703",
                "version_number + 1",
                "remaining_invalid_count <> 0",
                "Active renderer decision repair failed V703 checks"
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
