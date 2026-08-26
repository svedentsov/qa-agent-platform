package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatFoodCollocationMigrationContractTest {

    @Test
    void publishesIngredientAwareCollocationSuccessor() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V711__Calibrate_samokat_food_collocation.sql"
        ));

        assertThat(sql)
            .contains("TOV_RUSSIAN_COLLOCATION")
            .contains("SAMOKAT-20260828-FOOD-COLLOCATION-REGRESSION-V1")
            .contains("прямо названными ингредиентами")
            .contains("Не придумывайте отсутствующий соус или овощи")
            .contains("целиком значение того входного поля")
            .contains("score — последнее поле")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("Сыр и колбаса для сочного бутерброда")
            .doesNotContain("CAMPAIGN_TYPE")
            .doesNotContain("LOCALE")
            .doesNotContain("PROVIDER_PROFILE");
    }
}
