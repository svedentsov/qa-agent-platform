package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatLanguageHardeningMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V677__Harden_push_language_severity_scoring.sql"
    );

    @Test
    void replacesRecordOverridesWithContinuousSeverityScoring()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_RUSSIAN_LANGUAGE_CORRECTNESS")
            .contains("непрерывную тяжесть p от 0,05 до 0,80")
            .contains("Не округляйте к четвертям")
            .contains("не может дать score выше 0,79")
            .contains("Поле score должно быть последним")
            .contains("score=1 требует evidence=[]")
            .contains("runtime_configuration_json #>>")
            .contains("'{output,scoreScale,mode}' <> 'CONTINUOUS'")
            .contains("version.compiled_prompt LIKE '%Овощи на плиту%'")
            .contains("version.compiled_prompt LIKE '%Агуша для малыша%'")
            .contains("version.compiled_prompt LIKE '%верните ДОСЛОВНО%'")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}

