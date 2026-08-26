package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageOwnerCalibrationMigrationContractTest {

    @Test
    void promotesFiveCalibratedOwnerPromptsWithExplicitScopeGates()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V694__Calibrate_split_russian_language_owners.sql"
        ));

        assertThat(sql)
            .contains("TOV_RUSSIAN_ORTHOGRAPHY")
            .contains("TOV_RUSSIAN_AGREEMENT")
            .contains("TOV_RUSSIAN_GOVERNMENT")
            .contains("TOV_RUSSIAN_SYNTAX")
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("классифицируйте дефект ровно в один тип")
            .contains("Для любого другого типа верните score=1")
            .contains("полное предложение только по-русски")
            .contains("score — последнее поле")
            .contains("SAMOKAT-20260825-RUSSIAN-SPLIT-CALIBRATION-V1")
            .contains("83ddd18718d1a5b6ce9e7edf1449100a579170fa3d6e29244e1e11562179bfbf")
            .contains("version.version_number <> 2")
            .contains("char_length(version.compiled_prompt) > 3000")
            .doesNotContain("TOV_RUSSIAN_LANGUAGE_CORRECTNESS")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER");
    }
}
