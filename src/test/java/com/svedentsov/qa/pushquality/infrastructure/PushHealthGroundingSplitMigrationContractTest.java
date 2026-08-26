package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushHealthGroundingSplitMigrationContractTest {

    @Test
    void splitsHealthGroundingIntoIndependentMatchedReferenceOwners()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V720__Split_health_fact_grounding.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_PRODUCT_PROPERTY_GROUNDING",
                "TOV_HEALTH_CLAIM_GROUNDING",
                "'PRODUCT_CATALOG'",
                "'LEGAL_REFERENCE'",
                "'reference_product_catalog'",
                "'reference_legal_reference'",
                "'operator','MATCHED'",
                "'missingContextOutcome','NOT_APPLICABLE'",
                "'mode','CONTINUOUS'",
                "octet_length(convert_to(version.compiled_prompt,'UTF8')) + 9 > 16384",
                "Health grounding split failed V720 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .contains(
                "CREATE TEMP TABLE health_promise_snapshot_v720",
                "definition.current_version_id IS DISTINCT FROM snapshot.current_version_id",
                "WHERE evaluator_code = 'TOV_HEALTH_FACT_GROUNDING'",
                "SET lifecycle_state = 'ARCHIVED'"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM",
                "TRUNCATE TABLE"
            );

        String productPrompt = between(
            sql,
            "$product_property_grounding_v720$"
        );
        String healthPrompt = between(
            sql,
            "$health_claim_grounding_v720$"
        );

        assertThat(productPrompt.getBytes(StandardCharsets.UTF_8).length + 9)
            .isLessThanOrEqualTo(16_384);
        assertThat(healthPrompt.getBytes(StandardCharsets.UTF_8).length + 9)
            .isLessThanOrEqualTo(16_384);

        assertThat(productPrompt)
            .contains(
                "составе, наличии или отсутствии ингредиента",
                "это TOV_HEALTH_CLAIM_GROUNDING",
                "reference_product_catalog",
                "score — последнее поле"
            )
            .doesNotContain(
                "используя только совпавшие записи reference_legal_reference"
            );
        assertThat(healthPrompt)
            .contains(
                "медицинском или физиологическом эффекте",
                "это TOV_PRODUCT_PROPERTY_GROUNDING",
                "это TOV_HEALTH_PROMISE",
                "reference_legal_reference",
                "score — последнее поле"
            )
            .doesNotContain(
                "используя только совпавшие записи reference_product_catalog"
            );
    }

    private static String between(String source, String delimiter) {
        int start = source.indexOf(delimiter);
        int end = source.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return source.substring(start + delimiter.length(), end);
    }
}
