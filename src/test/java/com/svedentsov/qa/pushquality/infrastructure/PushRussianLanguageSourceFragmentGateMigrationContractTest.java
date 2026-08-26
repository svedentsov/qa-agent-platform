package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageSourceFragmentGateMigrationContractTest {

    @Test
    void bindsEveryNegativeToAnExactSourceFragmentBeforeScoring()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V690__Reject_language_source_fragment_hallucinations.sql"
        ));

        assertThat(sql)
            .contains("ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ИСТОЧНИКА")
            .contains("непрерывной подстрокой входа")
            .contains("Оригинал и замена обязаны различаться")
            .contains("для свежего салата")
            .contains("Овощи на противень")
            .contains("множественное «томаты»")
            .contains("score — последнее поле")
            .contains("russian-language-source-fragment-gate-v690")
            .doesNotContain("Сыр и колбаса для сочного бутерброда")
            .doesNotContain("Овощи на плиту 🥕")
            .doesNotContain("Томаты, огурцы и зелень для ужина дома")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }
}
