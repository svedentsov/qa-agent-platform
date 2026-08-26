package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatRecordAnchorRemovalMigrationContractTest {

    @Test
    void migrationReplacesEveryRemainingReviewedRecordAnchor()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V684__Remove_samokat_record_level_prompt_anchors.sql"
        ));

        assertThat(sql)
            .contains("'TOV_FORMAT_FIT'")
            .contains("'TOV_INFORMATION_ORDER'")
            .contains("'TOV_PERSONALIZATION_GROUNDING'")
            .contains("'TOV_SITUATIONAL_FACT_GROUNDING'")
            .contains("Нужна подзарядка")
            .contains("Обед по-домашнему")
            .contains("samokat-anchor-removal-v684");
    }
}
