package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProductScenarioEmptyCatalogMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V728__Enforce_empty_catalog_product_scenario_score.sql";

    @Test
    void publishesOnlyScenarioV11AndKeepsRuntimeAndApplicabilityImmutable()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("WHERE definition.evaluator_code = 'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("source.version_number <> 10")
            .contains("    11,\n    source.base_version_id")
            .contains("version.runtime_configuration_json IS DISTINCT FROM")
            .contains("version.content_json #> '{applicability}' IS DISTINCT FROM")
            .contains("product_scenario_unaffected_v728")
            .contains("'TOV_PRODUCT_PROPERTY_GROUNDING'")
            .contains("'TOV_HEALTH_CLAIM_GROUNDING'")
            .doesNotContain("to_jsonb('MATCHED'::text)")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("push_evaluation_profile_publications");
    }

    @Test
    void closesTheObservedEmptyCatalogDecisionAndKeepsScoreLast()
        throws IOException {
        String sql = readMigration();
        String prompt = extractPrompt(sql);

        assertThat(prompt)
            .contains("contentState=\"AVAILABLE\" и entries=[] означает")
            .contains("Пустой массив никогда не подтверждает сценарий")
            .contains("Сценарное утверждение есть, а entries=[]")
            .contains("Любой score=1 в этой ветке запрещён")
            .contains("score=1 при entries=[] допустим только с точным reason")
            .contains("Овощная смесь для жарки")
            .contains("Эта овощная смесь подходит для жарки")
            .contains("Блюдо готово к подаче")
            .contains("Блюдо готово к употреблению")
            .contains("Ответ score=1 для этого входа является ошибкой")
            .contains("evidence=[{\"field\":\"description\",\"quote\":\"Эта овощная смесь подходит для жарки\",\"occurrence\":1}], score=0.50")
            .contains("Верните только JSON с полями reason, evidence, score именно в этом порядке")
            .contains("затем последним вычислите score")
            .doesNotContain("score=0,");
        assertThat(prompt.getBytes(StandardCharsets.UTF_8).length + 9)
            .isLessThanOrEqualTo(16_384);
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String extractPrompt(String sql) {
        String delimiter = "$prompt_v728$";
        int start = sql.indexOf(delimiter);
        int end = sql.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return sql.substring(start + delimiter.length(), end);
    }
}
