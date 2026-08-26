package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorFocusedRegressionMigrationContractTest {

    @Test
    void publishesExactCaseSensitiveAndEarlyInformationRegressionContracts()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V717__Harden_word_repetition_and_information_order_regressions.sql"
        ));

        assertThat(sql)
            .contains("TOV_INFORMATION_ORDER")
            .contains("TOV_WORD_REPETITION")
            .contains("Ключевая фраза начинается среди первых пяти смысловых слов")
            .contains("quote «Кофе» occurrence=1")
            .contains("quote «кофе» occurrence=1")
            .contains("Запрещены quote «Кофе» occurrence=2")
            .contains("Повтор категории необходим для различения разновидностей товара")
            .contains("SAMOKAT-20260829-E2E-V24-BOUNDARY-V2")
            .contains("score — последнее поле")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PLATFORM")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
