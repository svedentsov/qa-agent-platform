package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorGapOwnersMigrationContractTest {

    @Test
    void addsInsightUtilizationAndMatchedProductScenarioOwners()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V700__Add_insight_utilization_and_product_scenario_fit.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_INSIGHT_UTILIZATION",
                "TOV_PRODUCT_SCENARIO_FIT",
                "'source','INSIGHT_TITLE'",
                "'source','INSIGHT_DESCRIPTION'",
                "'PRODUCT_CATALOG'",
                "'inputName','reference_product_catalog'",
                "'operator','MATCHED'",
                "'missingContextOutcome','NOT_APPLICABLE'",
                "'evidenceRequired',true",
                "'mode','CONTINUOUS'",
                "score — последнее поле",
                "Samokat evaluator gap owners failed V700 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "CAMPAIGN_CONTEXT",
                "CAMPAIGN_TYPE",
                "LOCALE",
                "PLATFORM",
                "PROVIDER",
                "DELETE FROM",
                "TRUNCATE TABLE"
            );

        String utilizationPrompt = between(
            sql,
            "$insight_utilization_prompt_v700$"
        );
        String productPrompt = between(
            sql,
            "$product_scenario_fit_prompt_v700$"
        );
        assertThat(utilizationPrompt)
            .contains(
                "title, description, insight_title и insight_description",
                "Эта проверка advisory",
                "score — последнее поле"
            )
            .doesNotContain("SAMOKAT-", "cd11895c");
        assertThat(productPrompt)
            .contains(
                "только совпавшие записи reference_product_catalog",
                "не нашла совпавшую запись",
                "NOT_APPLICABLE",
                "справочник не является evidence",
                "score — последнее поле"
            )
            .doesNotContain("SAMOKAT-", "cd11895c");
    }

    private static String between(String source, String delimiter) {
        int start = source.indexOf(delimiter);
        int end = source.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return source.substring(start + delimiter.length(), end);
    }
}
