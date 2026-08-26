package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightRussianLanguageSplitMigrationContractTest {

    @Test
    void replacesInsightLanguageMonolithWithFiveIndependentOwners()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V697__Split_insight_russian_language_evaluator.sql"
        ));

        assertThat(sql)
            .contains(
                "INSIGHT_RUSSIAN_ORTHOGRAPHY",
                "INSIGHT_RUSSIAN_AGREEMENT",
                "INSIGHT_RUSSIAN_GOVERNMENT",
                "INSIGHT_RUSSIAN_SYNTAX",
                "INSIGHT_RUSSIAN_COLLOCATION",
                "'source', 'INSIGHT_TITLE'",
                "'source', 'INSIGHT_DESCRIPTION'",
                "'evidenceRequired', true",
                "'mode', 'CONTINUOUS'",
                "score — последнее поле",
                "lifecycle_state = 'ARCHIVED'",
                "chk_push_evaluator_insight_russian_monolith_not_active_v697",
                "Insight Russian language split failed V697 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions",
                "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS"
            )
            .doesNotContain(
                "CAMPAIGN_TYPE",
                "LOCALE",
                "PLATFORM",
                "PROVIDER",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }
}
