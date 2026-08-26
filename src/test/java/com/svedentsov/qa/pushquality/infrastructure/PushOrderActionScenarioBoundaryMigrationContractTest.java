package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushOrderActionScenarioBoundaryMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V727__Exclude_order_actions_from_product_scenarios.sql";

    @Test
    void publishesOnlyScenarioV10AndPreservesApplicabilityAndOtherOwners()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("WHERE definition.evaluator_code = 'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("source.version_number <> 9")
            .contains("    10,\n    source.base_version_id")
            .contains("(SELECT count(*) FROM product_scenario_payload_v727) <> 1")
            .contains("version.runtime_configuration_json IS DISTINCT FROM")
            .contains("version.content_json #> '{applicability}' IS DISTINCT FROM")
            .contains("product_scenario_unaffected_v727")
            .contains("'TOV_PRODUCT_PROPERTY_GROUNDING'")
            .contains("'TOV_HEALTH_CLAIM_GROUNDING'")
            .doesNotContain("to_jsonb('MATCHED'::text)")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("score_formula")
            .doesNotContain("push_evaluation_profile_publications");
    }

    @Test
    void excludesOrderActionsAndKeepsNumericScoreLastContract()
        throws IOException {
        String sql = readMigration();
        String prompt = extractPrompt(sql);

        assertThat(sql)
            .contains("действия с заказом, доставкой, получением или самовывозом")
            .contains("открытие приложения; проверка статуса; оплата")
            .contains("сообщение о готовности заказа, доставки или самовывоза")
            .contains("Местоимения «его», «её» и «их» не превращают действие")
            .contains("title=\"Заказ готов\", description=\"Заберите его в удобное время\"")
            .contains("evidence=[], score=1")
            .contains("title=\"Овощная смесь для супа\"")
            .contains("IN-SCOPE — готовность продукта")
            .contains("title=\"Блюдо готово к подаче\", description=\"Блюдо готово к употреблению\"")
            .contains("Если точная запись подтверждает готовность блюда к употреблению")
            .contains("score=0.50")
            .contains("title=\"Горячее мороженое\"")
            .contains("BOUNDARY — получение и использование разделены")
            .contains("Разрешено любое число от 0 до 1")
            .contains("не округляйте автоматически к 0,25, 0,50 или 0,75")
            .contains("Верните только JSON с полями reason, evidence, score именно в этом порядке")
            .contains("затем последним вычислите score")
            .contains("ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ")
            .contains("octet_length(")
            .contains(") + 9 > 16384");
        assertThat(prompt)
            .doesNotContain("сообщение о готовности или наличии")
            .doesNotContain("score=0,");
    }

    @Test
    void evidenceMustBeCopiedCharacterForCharacterWithoutPunctuationRepair()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("Каждую evidence.quote копируйте посимвольно")
            .contains("Запрещено добавлять, удалять или заменять любые символы")
            .contains("включая точку в конце цитаты")
            .contains("description=\"Заберите его в удобное время\"")
            .doesNotContain("quote\":\"Заберите его в удобное время.\"");
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String extractPrompt(String sql) {
        String delimiter = "$prompt_v727$";
        int start = sql.indexOf(delimiter);
        int end = sql.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return sql.substring(start + delimiter.length(), end);
    }
}
