package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushStyleSignalOwnershipMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V680__Separate_style_signal_ownership.sql"
    );

    @Test
    void removesRecordPatchesAndPinsDistinctContributionOwners()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_USER_BENEFIT")
            .contains("TOV_FRIENDLY_TONE")
            .contains("TOV_AUDIENCE_ASSUMPTION_GROUNDING")
            .contains("TOV_CONCISE_STYLE")
            .contains("TOV_WORD_REPETITION")
            .contains("Само название товара/категории не гарантирует")
            .contains("Нейтральный CTA, краткость и императив")
            .contains("Смысловая тавтология принадлежит")
            .contains("version.compiled_prompt LIKE '%Батарейка садится%'")
            .contains("version.compiled_prompt LIKE '%верните ДОСЛОВНО%'")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}

