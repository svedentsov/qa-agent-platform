package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorBoundaryEvidenceMigrationContractTest {

    @Test
    void publishesIsolatedOwnersWithFirstAttemptEvidenceContracts()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V716__Correct_evaluator_boundary_and_evidence_contracts.sql"
        ));

        assertThat(sql)
            .contains("TOV_INFORMATION_ORDER")
            .contains("TOV_PART_INDEPENDENCE")
            .contains("TOV_USER_BENEFIT")
            .contains("TOV_WORD_REPETITION")
            .contains("Отсутствие ключевого элемента принадлежит другим проверкам")
            .contains("Запрещено использовать title как опору")
            .contains("Запрещено возвращать evidence=[] при score<1")
            .contains("occurrence нумерует только побайтово одинаковую quote")
            .contains("score — последнее поле")
            .contains("SAMOKAT-20260829-E2E-BOUNDARY-EVIDENCE-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
