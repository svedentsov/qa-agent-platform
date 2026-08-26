package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageCorrectionSelfCheckMigrationContractTest {

    @Test
    void rejectsIdentityCorrectionsAndPreservesFullSyntacticContext()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V689__Harden_russian_language_correction_self_check.sql"
        ));

        assertThat(sql)
            .contains("САМОПРОВЕРКА ПЕРЕД ОТВЕТОМ")
            .contains("оригинал и замена различаются")
            .contains("После «для» нормативен родительный падеж")
            .contains("нижней границы вида «от N минут»")
            .contains("Набор для два завтрака")
            .contains("Ингредиенты для горячего бутерброда")
            .contains("score — последнее поле")
            .contains("russian-language-correction-self-check-v689")
            .doesNotContain("Томаты → Томаты")
            .doesNotContain("Горячие блюда доставим от 15 минут")
            .doesNotContain("сочного бутерброда")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }
}
