package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageSplitMigrationContractTest {

    @Test
    void replacesTheLanguageMonolithWithFiveSingleOwnerEvaluators()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V693__Split_russian_language_evaluator.sql"
        ));

        assertThat(sql)
            .contains("TOV_RUSSIAN_ORTHOGRAPHY")
            .contains("TOV_RUSSIAN_AGREEMENT")
            .contains("TOV_RUSSIAN_GOVERNMENT")
            .contains("TOV_RUSSIAN_SYNTAX")
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("SELECT count(*) FROM russian_language_split_seeds_v693) <> 5")
            .contains("lifecycle_state = 'ARCHIVED'")
            .contains("DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("chk_push_evaluator_russian_language_monolith_not_active_v693")
            .contains("score — последнее поле")
            .contains("'mechanism', 'LLM'")
            .contains("'mode', 'CONTINUOUS'")
            .contains("russian-language-split-v693")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER");
    }
}
