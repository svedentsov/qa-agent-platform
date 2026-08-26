package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageOwnerSourceTraceMigrationContractTest {

    @Test
    void preservesCalibrationClauseAndRestoresThreeDigestContract()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V695__Normalize_split_russian_language_source_trace.sql"
        ));

        assertThat(sql)
            .contains("TOV_RUSSIAN_ORTHOGRAPHY")
            .contains("TOV_RUSSIAN_AGREEMENT")
            .contains("TOV_RUSSIAN_GOVERNMENT")
            .contains("TOV_RUSSIAN_SYNTAX")
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("SAMOKAT-20260825-RUSSIAN-SPLIT-CALIBRATION-V1")
            .contains("sourceTrace,sourceDigests")
            .contains("<> 4")
            .contains("<> 3")
            .contains("version.version_number <> 3")
            .contains("version.compiled_prompt <> source.compiled_prompt");
    }
}
