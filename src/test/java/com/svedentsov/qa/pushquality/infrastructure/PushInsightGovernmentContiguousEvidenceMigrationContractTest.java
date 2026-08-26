package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightGovernmentContiguousEvidenceMigrationContractTest {

    @Test
    void publishesOnlyTheImmutableInsightGovernmentSuccessor() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V722__Calibrate_insight_government_contiguous_evidence.sql"
        ));

        assertThat(sql)
            .contains("WHERE definition.evaluator_code = "
                + "'INSIGHT_RUSSIAN_GOVERNMENT'")
            .contains("version_number <> 10")
            .contains("version_number + 1")
            .contains("В 2 заказах (август и февраль) встречаются")
            .contains("обязан получить score=1 и evidence=[]")
            .contains("QUOTE-FIRST EVIDENCE")
            .contains("точную непрерывную подстроку")
            .contains("с сохранением регистра, пробелов, скобок, запятых, тире")
            .contains("нельзя образовывать evidence.quote «В 2 заказах встречаются»")
            .contains("Если точной непрерывной цитаты с ошибочным управлением нет")
            .contains("'expectedEvidence', '[]'::jsonb")
            .contains("'expectedScore', 1")
            .contains("SAMOKAT-20260829-INSIGHT-GOVERNMENT-CONTIGUOUS-EVIDENCE")
            .contains("'{rendererConfiguration,promptTemplate}'")
            .contains("'{sourceTrace,contributionOwner}'")
            .contains("octet_length(convert_to(")
            .contains(") + 9 > 16384")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("'TOV_HEALTH_FACT_GROUNDING'")
            .doesNotContain("'TOV_PRODUCT_PROPERTY_GROUNDING'")
            .doesNotContain("'TOV_HEALTH_CLAIM_GROUNDING'");
    }
}
