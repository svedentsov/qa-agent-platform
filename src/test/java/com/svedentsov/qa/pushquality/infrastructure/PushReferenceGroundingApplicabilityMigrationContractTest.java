package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushReferenceGroundingApplicabilityMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V724__Make_reference_grounding_applicability_complete.sql";

    @Test
    void publishesAlwaysClassifyingReferenceGroundingSuccessors()
        throws IOException {
        String sql;
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
            .contains("TOV_HEALTH_CLAIM_GROUNDING")
            .contains("TOV_PRODUCT_PROPERTY_GROUNDING")
            .contains("TOV_PRODUCT_SCENARIO_FIT")
            .contains("to_jsonb('PRESENT'::text)")
            .contains("Медицинских или физиологических утверждений")
            .contains("Объективных утверждений о свойствах продукта")
            .contains("Товарных или сценарных утверждений")
            .contains("получает 0,50")
            .contains("Записи о доставке")
            .contains("последним вычислите score")
            .contains("ЦЕЛЬНАЯ ИНСТРУКЦИЯ V724")
            .contains("source.successor_prompt AS successor_compiled_prompt")
            .contains("'{objective}'")
            .contains("to_jsonb(source.objective_text)")
            .doesNotContain("source.compiled_prompt ||")
            .doesNotContain("description = source.definition_description")
            .doesNotContain("DROP TABLE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions");
    }
}
