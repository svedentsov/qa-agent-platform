package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageBoundaryCalibrationMigrationContractTest {

    @Test
    void migrationAddsStructuralBoundaryWithoutChangingPrompt() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V685__Add_russian_language_boundary_calibration.sql"
        ));

        assertThat(sql)
            .contains("'kind', 'BOUNDARY'")
            .contains("'expectedScore', 0.86")
            .contains("version.compiled_prompt <> source.compiled_prompt")
            .doesNotContain("Прохладный глоток")
            .doesNotContain("Мороженое на жаркий день")
            .doesNotContain("Овощи на плиту")
            .doesNotContain("Бодрое начало");
    }
}
