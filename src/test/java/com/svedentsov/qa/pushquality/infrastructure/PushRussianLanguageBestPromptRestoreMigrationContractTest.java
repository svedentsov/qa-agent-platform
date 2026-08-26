package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageBestPromptRestoreMigrationContractTest {

    @Test
    void restoresTheBestMeasuredPromptInsteadOfStackingMoreInstructions()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V692__Restore_best_calibrated_russian_language_prompt.sql"
        ));

        assertThat(sql)
            .contains("predecessor.compiled_prompt AS restored_compiled_prompt")
            .contains("SAMOKAT-20260825-V691-AB-ROLLBACK")
            .contains("version.compiled_prompt <> source.restored_compiled_prompt")
            .contains("russian-language-best-calibrated-prompt-v692")
            .doesNotContain("Сыр и колбаса для сочного бутерброда")
            .doesNotContain("Томаты, огурцы и зелень для ужина дома")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }
}
