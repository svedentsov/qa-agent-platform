package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatLanguageNaturalnessMigrationContractTest {

    @Test
    void migrationUsesStructuralEditorialPairsWithoutSourceRows()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V682__Calibrate_russian_language_editorial_naturalness.sql"
        ));
        String prompt = sql.substring(
            sql.indexOf("$prompt_v682$") + "$prompt_v682$".length(),
            sql.indexOf("$prompt_v682$::text")
        );

        assertThat(sql)
            .contains("ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ")
            .contains("нормативную лексическую сочетаемость")
            .contains("score — последнее поле")
            .contains("'expectedScore', 0.68")
            .contains("'expectedScore', 0.46")
            .contains("'expectedScore', 0.66");
        assertThat(prompt)
            .doesNotContain("Прохладный глоток")
            .doesNotContain("Мороженое на жаркий день")
            .doesNotContain("Овощи на плиту")
            .doesNotContain("Сладкий перерыв")
            .doesNotContain("сочного бутерброда")
            .doesNotContain("привычного утра");
    }
}
