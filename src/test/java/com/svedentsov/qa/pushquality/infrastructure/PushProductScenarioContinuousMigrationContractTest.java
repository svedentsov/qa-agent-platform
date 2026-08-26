package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProductScenarioContinuousMigrationContractTest {

    @Test
    void distinguishesProductIdentityFromIndependentClaims() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V702__Stabilize_product_scenario_continuous_scores.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_PRODUCT_SCENARIO_FIT",
                "идентичность товара",
                "0,10…0,20",
                "score=0,15",
                "одно подтверждённое и одно опровергнутое дают около 0,50",
                "SAMOKAT-20260827-PRODUCT-SCENARIO-CONTINUOUS-3X-V3",
                "version_number + 1",
                "Product scenario continuous calibration failed V702 checks"
            )
            .doesNotContain(
                "DELETE FROM",
                "TRUNCATE TABLE",
                "CAMPAIGN_CONTEXT"
            );

        String prompt = between(sql, "$product_scenario_fit_prompt_v702$");
        assertThat(prompt)
            .contains(
                "Промежуточные значения предпочтительны",
                "пустой evidence при score<1 запрещён",
                "score — последнее поле"
            );
        assertThat(prompt.length()).isLessThanOrEqualTo(4_000);
    }

    private static String between(String source, String delimiter) {
        int start = source.indexOf(delimiter);
        int end = source.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return source.substring(start + delimiter.length(), end);
    }
}
