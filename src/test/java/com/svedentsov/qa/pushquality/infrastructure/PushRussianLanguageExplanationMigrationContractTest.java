package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageExplanationMigrationContractTest {

    @Test
    void rejectsTheObservedOneWordPerfectScoreExplanation()
        throws IOException {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V643__Require_complete_russian_language_explanations.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
                "Оценка 1",
                "В заголовке и описании нет ошибок русского языка",
                "O=G=L=S=1",
                "Russian-language explanation publication failed"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions"
            );
    }
}
