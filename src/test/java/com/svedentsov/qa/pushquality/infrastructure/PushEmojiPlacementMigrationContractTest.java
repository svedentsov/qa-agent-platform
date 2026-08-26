package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEmojiPlacementMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V687__Add_emoji_placement_and_retire_question_mark.sql"
    );

    @Test
    void addsIndependentEmojiPlacementAndRetiresBlanketQuestionBan()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_EMOJI_PLACEMENT")
            .contains("'algorithm', 'EMOJI_PLACEMENT'")
            .contains("'mode', 'BINARY'")
            .contains("Пробел принадлежит TOV_EMOJI_SPACING")
            .contains("Количество принадлежит TOV_EMOJI_COUNT")
            .contains("lifecycle_state = 'ARCHIVED'")
            .contains("evaluator_code = 'TOV_QUESTION_MARK'")
            .contains("chk_push_evaluator_question_mark_not_active_v687")
            .contains("push_numeric_v2_runtime_eligible")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE");
    }

    @Test
    void recordsAllThreeSourceDigestsWithoutSourceRowsInPrompt()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains(
                "97d8717c90022ef483e67b6a987a508b065ffda1f02c400a5db8f3c4878f2144"
            )
            .contains(
                "9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c"
            )
            .contains(
                "cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2"
            )
            .doesNotContain("SAMOKAT-20260722-R")
            .doesNotContain("SAMOKAT-20260807-R")
            .doesNotContain("SAMOKAT-20260825-R");
    }
}
