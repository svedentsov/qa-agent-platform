package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageScopeGateMigrationContractTest {

    @Test
    void enforcesAllowedDefectGateWithoutRecordLevelAnchors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V688__Enforce_russian_language_scope_gate.sql"
        ));

        assertThat(sql)
            .contains("ЖЁСТКАЯ ГРАНИЦА ОБЛАСТИ")
            .contains("ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ПЕРЕД SCORE")
            .contains("единственная замеченная проблема")
            .contains("score=1 и evidence=[]")
            .contains("Хлеб,молоко и сыр")
            .contains("score — последнее поле")
            .contains("char_length(version.compiled_prompt) > 4000")
            .contains("russian-language-scope-gate-v688")
            .doesNotContain("Прохладный глоток")
            .doesNotContain("Мороженое на жаркий день")
            .doesNotContain("Овощи на плиту")
            .doesNotContain("Бодрое начало")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }
}
