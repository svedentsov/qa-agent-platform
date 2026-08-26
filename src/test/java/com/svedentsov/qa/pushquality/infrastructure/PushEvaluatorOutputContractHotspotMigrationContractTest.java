package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorOutputContractHotspotMigrationContractTest {

    @Test
    void publishesRussianFirstAttemptAndNoDefectSuccessors() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V715__Harden_evaluator_output_contract_hotspots.sql"
        ));

        assertThat(sql)
            .contains("TOV_CONCISE_STYLE")
            .contains("TOV_SEMANTIC_REDUNDANCY")
            .contains("TOV_WORD_REPETITION")
            .contains("TOV_FRIENDLY_TONE")
            .contains("TOV_PART_INDEPENDENCE")
            .contains("ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ")
            .contains("Нет доказанного дефекта — score=1")
            .contains("score 0,90…0,99 при evidence=[]")
            .contains("score — последнее поле")
            .contains("SAMOKAT-20260829-FIRST-ATTEMPT-OUTPUT-CONTRACT-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
