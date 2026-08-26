package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRussianLanguageBoundaryOwnershipMigrationContractTest {

    @Test
    void separatesGovernmentFromCollocationAndRejectsIdentityCorrection()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V696__Separate_government_and_collocation_boundaries.sql"
        ));

        assertThat(sql)
            .contains("TOV_RUSSIAN_GOVERNMENT")
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("совпадает с исходной цитатой")
            .contains("лишь изменяет окончание того же слова или предлог")
            .contains("SAMOKAT-20260827-RUSSIAN-OWNER-BOUNDARY-CALIBRATION-V2")
            .contains("version_number <> 3")
            .contains("version.version_number <> 4")
            .contains("sourceTrace,sourceDigests")
            .contains("<> 3")
            .contains("score — последнее поле")
            .doesNotContain("TOV_RUSSIAN_ORTHOGRAPHY',")
            .doesNotContain("TOV_RUSSIAN_AGREEMENT',")
            .doesNotContain("TOV_RUSSIAN_SYNTAX',")
            .doesNotContain("TOV_RUSSIAN_LANGUAGE_CORRECTNESS")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER");
    }
}
