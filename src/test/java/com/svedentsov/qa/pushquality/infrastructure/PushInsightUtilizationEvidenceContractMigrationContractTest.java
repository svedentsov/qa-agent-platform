package com.svedentsov.qa.pushquality.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("push-quality-migration-contract")
class PushInsightUtilizationEvidenceContractMigrationContractTest {

    @Test
    void keepsInsightAsContextAndGroundsEvidenceOnlyInPushFields()
            throws Exception {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V709__Align_insight_utilization_evidence_contract.sql"));

        assertThat(migration)
                .contains(
                        "TOV_INSIGHT_UTILIZATION",
                        "Поля insight_title и insight_description являются только контекстом сравнения",
                        "запрещены в evidence",
                        "SAMOKAT-20260828-INSIGHT-EVIDENCE-CONTRACT-V709",
                        "version_number + 1",
                        "Insight utilization evidence alignment failed V709 checks")
                .contains(
                        "[{\"field\":\"description\",\"exactExcerpt\":\"Загляните в приложение\"}]",
                        "[{\"field\":\"title\",\"exactExcerpt\":\"Роллы к ужину\"}]")
                .doesNotContain("DELETE FROM", "TRUNCATE TABLE");
    }
}
