package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushReviewerFeedbackAdvisoryEvaluatorsMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V883__Add_reviewer_feedback_advisory_evaluators.sql"
    );

    @Test
    void addsBothReferenceGatedAdvisoryOwnersWithoutFormulaBindings()
        throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains(
                "TOV_MESSAGE_NOVELTY",
                "TOV_BRAND_PROMOTION_GROUNDING",
                "'EDITORIAL_LEXICON'",
                "'BRAND_DICTIONARY'",
                "'PRODUCT_CATALOG'",
                "'inputName','reference_editorial_lexicon'",
                "'inputName','reference_brand_dictionary'",
                "'inputName','reference_product_catalog'",
                "'operator','PRESENT'",
                "'missingContextOutcome','NOT_APPLICABLE'",
                "'contentVersion','push-evaluator-template-content-v5'",
                "'[]'::jsonb",
                "'configurationVersion','push-evaluator-template-renderer-configuration-v3'",
                "'promptTemplate','{{additionalInstructions}}'",
                "'evidenceRequired',true",
                "'mode','CONTINUOUS'",
                "score — последнее поле",
                "Reviewer feedback advisory evaluators failed V883 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "DELETE FROM",
                "TRUNCATE TABLE",
                "push_evaluator_profile",
                "push_evaluator_formula",
                "CAMPAIGN_CONTEXT",
                "PROVIDER"
            );
    }

    @Test
    void promptsKeepReferenceBoundariesAndTheRequiredEvidenceContract()
        throws Exception {
        String sql = Files.readString(MIGRATION);
        String novelty = between(
            sql,
            "$message_novelty_prompt_v883$"
        );
        String brand = between(
            sql,
            "$brand_promotion_grounding_prompt_v883$"
        );

        assertThat(novelty)
            .contains("{{reference:EDITORIAL_LEXICON}}")
            .doesNotContain(
                "SAMOKAT-",
                "GOOD:",
                "BAD:",
                "BOUNDARY:"
            );
        assertThat(brand)
            .contains(
                "{{reference:BRAND_DICTIONARY}}",
                "{{reference:PRODUCT_CATALOG}}"
            )
            .doesNotContain(
                "SAMOKAT-",
                "GOOD:",
                "BAD:",
                "BOUNDARY:"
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
