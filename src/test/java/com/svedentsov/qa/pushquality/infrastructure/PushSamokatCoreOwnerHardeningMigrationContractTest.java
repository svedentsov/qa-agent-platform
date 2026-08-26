package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatCoreOwnerHardeningMigrationContractTest {

    @Test
    void publishesCalibratedSuccessorsWithoutRecordLevelAnchors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V710__Harden_samokat_core_quality_owners.sql"
        ));

        assertThat(sql)
            .contains("TOV_MESSAGE_SPECIFICITY")
            .contains("TOV_METAPHOR_NATURALNESS")
            .contains("TOV_PRAGMATIC_APPROPRIATENESS")
            .contains("TOV_RUSSIAN_ORTHOGRAPHY")
            .contains("TOV_RUSSIAN_AGREEMENT")
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("score — последнее поле")
            .contains("SAMOKAT-20260828-CORE-FLOOR-AND-OWNER-REGRESSION-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .contains("title и description — два самостоятельных поля")
            .contains("слово «кофе» относится к мужскому роду")
            .contains("регионального или относящегося к кухне")
            .doesNotContain("Восточное настроение")
            .doesNotContain("Мороженое на жаркий день")
            .doesNotContain("Батарейка садится")
            .doesNotContain("Сыр и колбаса для сочного бутерброда")
            .doesNotContain("Растворимый кофе для вашего привычного утра")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
