package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightRussianLanguageMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V642__Add_insight_russian_language_correctness_evaluator.sql"
    );

    @Test
    void addsDedicatedContinuousInsightLanguageEvaluator()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains(
                "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
                "Корректность русского языка в инсайте",
                "'source', 'INSIGHT_TITLE'",
                "'source', 'INSIGHT_DESCRIPTION'",
                "'{output,evidenceRequired}'",
                "'false'::jsonb",
                "score последним",
                "крупный-format",
                "Сольёные",
                "один конкретный горячий блюдо",
                "Insight Russian-language evaluator seed failed"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }
}
