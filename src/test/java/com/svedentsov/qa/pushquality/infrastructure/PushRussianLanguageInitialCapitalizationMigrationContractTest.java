package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageInitialCapitalizationMigrationContractTest {

    @Test
    void preservesNormativeCapitalizationAtTheStartOfEachField()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V691__Protect_sentence_initial_capitalization.sql"
        ));

        assertThat(sql)
            .contains("прописная первая буква нормативна")
            .contains("не заменяйте её строчной")
            .contains("Не понижать регистр первой буквы")
            .contains("russian-language-initial-capitalization-v691")
            .doesNotContain("Томаты, огурцы и зелень для ужина дома")
            .doesNotContain("Овощи на плиту 🥕")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }
}
