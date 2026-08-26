package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguagePromptCompactionMigrationContractTest {

    @Test
    void migrationCompactsPromptBelowPublicationLimitWithoutChangingRubric()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V686__Compact_russian_language_prompt_for_publication.sql"
        ));

        assertThat(sql)
            .contains("char_length(version.compiled_prompt) <> 3991")
            .contains("char_length(version.compiled_prompt) > 4000")
            .contains("Выбирайте произвольное десятичное значение")
            .contains("ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ")
            .contains("$.examples[*] ? (@.kind == \"GOOD\")")
            .contains("$.examples[*] ? (@.kind == \"BAD\")")
            .contains("$.examples[*] ? (@.kind == \"BOUNDARY\")")
            .contains("version.content_json - 'rendererConfiguration'")
            .contains("russian-language-prompt-compaction-v686")
            .doesNotContain("score=0.25")
            .doesNotContain("score=0.50")
            .doesNotContain("score=0.75");
    }
}
