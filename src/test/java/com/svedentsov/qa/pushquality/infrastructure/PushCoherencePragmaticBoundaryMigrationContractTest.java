package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCoherencePragmaticBoundaryMigrationContractTest {

    @Test
    void publishesJointlyCalibratedOwnerSuccessors() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V712__Calibrate_coherence_and_pragmatic_boundaries.sql"
        ));

        assertThat(sql)
            .contains("TOV_PART_COHERENCE")
            .contains("TOV_PRAGMATIC_APPROPRIATENESS")
            .contains("Номинативный заголовок")
            .contains("пора + инфинитив")
            .contains("score — последнее поле")
            .contains("SAMOKAT-20260828-COHERENCE-PRAGMATIC-BOUNDARY-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("Готовая еда 🍽️")
            .doesNotContain("Смотрим кино 🍿")
            .doesNotContain("Пора готовить 🍽️")
            .doesNotContain("Стол накрыт")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
