package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProductScopeSeparationMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V726__Separate_product_property_and_scenario_scope.sql";

    @Test
    void publishesExactlyTwoSuccessorsWithoutChangingV724Applicability()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("'TOV_PRODUCT_PROPERTY_GROUNDING',\n    2,")
            .contains("'TOV_PRODUCT_SCENARIO_FIT',\n    8,")
            .contains("actual_count <> 2")
            .contains("version_number + 1")
            .contains("'{applicabilityPolicy,conditions,0,operator}' <> 'PRESENT'")
            .contains("source.successor_prompt AS successor_compiled_prompt")
            .doesNotContain("TOV_HEALTH_CLAIM_GROUNDING")
            .doesNotContain("to_jsonb('MATCHED'::text)")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("DROP TABLE push_evaluator_template_versions");
    }

    @Test
    void rendererAndCompiledPromptStayByteIdenticalAndScoreIsLast()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("'{rendererConfiguration,promptTemplate}'")
            .contains("to_jsonb(source.successor_prompt)")
            .contains("successor_compiled_prompt")
            .contains("Верните только JSON с полями reason, evidence, score именно в этом порядке")
            .contains("Сначала сформируйте reason и evidence, затем последним вычислите score")
            .contains("ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ")
            .contains("При score<1 evidence содержит")
            .contains("При score=1 evidence=[]")
            .contains("Разрешено любое число от 0 до 1")
            .contains("не округляйте автоматически к четвертям")
            .contains("octet_length(convert_to(successor_compiled_prompt, 'UTF8')) + 9")
            .contains("version.compiled_prompt <>\n                                  source.successor_compiled_prompt")
            .contains("version.content_json #>>\n                                  '{rendererConfiguration,promptTemplate}' <>")
            .doesNotContain("source.compiled_prompt ||");
    }

    @Test
    void fixesExactTargetedCorpusBoundariesAndCombinedExtraction()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("Йогурт от простуды")
            .contains("Йогурт укрепляет иммунитет и снижает риск простуды")
            .contains("В этом йогурте нет добавленного сахара")
            .contains("Овощная смесь для жарки")
            .contains("Краковская колбаса подходит для гриля")
            .contains("Йогурт без сахара для завтрака")
            .contains("Йогурт без сахара подходит для завтрака")
            .contains("независимо извлечь «без сахара» как свойство")
            .contains("независимо извлечь «для завтрака» или «подходит для завтрака» как сценарий")
            .contains("это медицинское утверждение, а не сценарий; evidence=[], score=1")
            .contains("это статическое свойство, а не сценарий; evidence=[], score=1")
            .contains("без точной подтверждающей записи score=0.50, а не 1");
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
