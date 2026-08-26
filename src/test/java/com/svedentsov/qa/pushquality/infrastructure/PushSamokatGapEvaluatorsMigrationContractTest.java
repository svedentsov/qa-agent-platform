package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatGapEvaluatorsMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V679__Add_samokat_quality_gap_evaluators.sql"
    );

    @Test
    void addsThreeNonOverlappingContinuousEvaluators()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_SEMANTIC_REDUNDANCY")
            .contains("TOV_MESSAGE_SPECIFICITY")
            .contains("TOV_PRAGMATIC_APPROPRIATENESS")
            .contains("'mode', 'CONTINUOUS'")
            .contains("'evidenceRequired', true")
            .contains("'{sourceTrace,contributionOwner}'")
            .contains("Буквальный повтор слов принадлежит")
            .contains("Польза принадлежит TOV_USER_BENEFIT")
            .contains("Враждебность принадлежит TOV_FRIENDLY_TONE")
            .contains("version.compiled_prompt LIKE '%верните ДОСЛОВНО%'")
            .doesNotContain("LOCALE")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}

