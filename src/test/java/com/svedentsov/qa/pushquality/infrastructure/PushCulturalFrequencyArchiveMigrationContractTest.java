package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCulturalFrequencyArchiveMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V640__Archive_campaign_level_cultural_frequency_evaluator.sql"
    );

    @Test
    void archivesCampaignPolicyWithoutChangingImmutableVersionHistory()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_CULTURAL_REFERENCE_FREQUENCY")
            .contains("SET lifecycle_state = 'ARCHIVED'")
            .contains("AND lifecycle_state = 'DRAFT'")
            .contains("DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}
