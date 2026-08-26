package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightLanguageByteExactMigrationContractTest {

    @Test
    void stripsAllOuterWhitespaceAndGuardsBoundaryBytes() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V699__Enforce_byte_exact_insight_language_prompts.sql"
        ));

        assertThat(sql)
            .contains(
                "regexp_replace(",
                "normalized_prompt",
                "version_number <> 2",
                "version.version_number <> 3",
                "ascii(left(normalized_prompt, 1)) IN (9, 10, 13, 32)",
                "ascii(right(version.compiled_prompt, 1)) IN (9, 10, 13, 32)",
                "SAMOKAT-20260827-INSIGHT-LANGUAGE-BYTE-EXACT-CALIBRATION",
                "Byte-exact insight language prompts failed V699 checks"
            );
    }
}
