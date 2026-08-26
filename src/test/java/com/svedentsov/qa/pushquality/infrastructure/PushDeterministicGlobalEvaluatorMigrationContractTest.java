package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDeterministicGlobalEvaluatorMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V610__Allow_trusted_deterministic_global_evaluators.sql"
    );
    private static final Path SUCCESSORS = Path.of(
        "src/main/resources/db/migration/"
            + "V611__Publish_deterministic_false_zero_successors.sql"
    );
    private static final Path CONTINUOUS_LENGTH = Path.of(
        "src/main/resources/db/migration/"
            + "V612__Allow_continuous_deterministic_length_scoring.sql"
    );
    private static final Path EDITORIAL_ALGORITHMS = Path.of(
        "src/main/resources/db/migration/"
            + "V615__Allow_editorial_deterministic_fraction_scoring.sql"
    );
    private static final Path POLICY_CUTOVER = Path.of(
        "src/main/resources/db/migration/"
            + "V616__Retire_two_editorial_scores_to_policy.sql"
    );
    private static final Path CONTINUOUS_ENDPOINT_GUIDANCE = Path.of(
        "src/main/resources/db/migration/"
            + "V617__Allow_endpoint_guidance_for_continuous_evaluator_scales.sql"
    );
    private static final Path PUNCTUATION_SPACING = Path.of(
        "src/main/resources/db/migration/"
            + "V619__Allow_punctuation_spacing_fraction_scoring.sql"
    );

    @Test
    void allowsOnlyVersionedNumericLlmOrTrustedDeterministicRuntime()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("mechanism NOT IN ('LLM', 'DETERMINISTIC')")
            .contains("push-configurable-evaluator-runtime-v2")
            .contains("configurable-evaluator-score-v2")
            .contains("push-evaluator-score-scale-v2")
            .contains("push-deterministic-evaluator-v1")
            .contains("TITLE_CODE_POINT_LIMIT")
            .contains("RETURN mechanism = 'LLM'")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }

    @Test
    void replacesOnlyTheJsonGuardAndValidatesExistingRows()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("DROP CONSTRAINT "
                + "chk_push_evaluator_template_version_json")
            .contains("ADD CONSTRAINT "
                + "chk_push_evaluator_template_version_json")
            .contains("ineligible global evaluator runtime survived V610");
    }

    @Test
    void publishesExactlyTheReviewedBinaryDeterministicSuccessors()
        throws IOException {
        String sql = Files.readString(SUCCESSORS);

        assertThat(sql)
            .contains("('TOV_AGE_RATING', 'AGE_MARKER_ABSENT'")
            .contains("('TOV_EMOJI_COUNT', 'MAX_EMOJI_COUNT'")
            .contains("('TOV_TITLE_LENGTH', 'TITLE_CODE_POINT_LIMIT'")
            .contains("'{\"plainLimit\":21,\"emojiLimit\":23}'")
            .contains("all nine deterministic predecessors")
            .contains("<> 9")
            .contains("push_numeric_v2_runtime_eligible")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }

    @Test
    void allowsOnlyTheReviewedContinuousDeterministicLengthAlgorithm()
        throws IOException {
        String sql = Files.readString(CONTINUOUS_LENGTH);

        assertThat(sql)
            .contains("DESCRIPTION_CODE_POINT_LINEAR_LIMIT")
            .contains("fullScoreMax")
            .contains("zeroScoreMin")
            .contains("zero_score_min <= full_score_max")
            .contains("mode <> 'CONTINUOUS'")
            .contains("ELSIF mode <> 'BINARY'")
            .contains("ineligible global evaluator runtime survived V612")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }

    @Test
    void allowsOnlyReviewedNumericV2EditorialAlgorithms()
        throws IOException {
        String sql = Files.readString(EDITORIAL_ALGORITHMS);

        assertThat(sql)
            .contains("REFERENCE_CANONICAL_VALUE_FRACTION")
            .contains("TYPOGRAPHIC_QUOTES_FRACTION")
            .contains("MONEY_FORMAT_FRACTION")
            .contains("ELSIF mode <> 'CONTINUOUS'")
            .contains("ineligible global evaluator runtime survived V615")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }

    @Test
    void retiresOnlyTheTwoPolicySignalsWithoutDeletingHistory()
        throws IOException {
        String sql = Files.readString(POLICY_CUTOVER);

        assertThat(sql)
            .contains("TOV_CRM_NUMBER_EXCEPTION")
            .contains("TOV_CULTURAL_REFERENCE_FREQUENCY")
            .contains("SET lifecycle_state = 'DRAFT'")
            .contains("DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("E13 policy-only codes remain selectable")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }

    @Test
    void continuousScalesUseEndpointGuidanceInsteadOfAHiddenValueGrid()
        throws IOException {
        String sql = Files.readString(CONTINUOUS_ENDPOINT_GUIDANCE);

        assertThat(sql)
            .contains("scale -> 'allowedValues' = '[]'::jsonb")
            .contains("jsonb_array_length(scale -> 'anchors') >= 2")
            .contains("scale #> '{anchors,0,value}' = '0'::jsonb")
            .contains("(jsonb_array_length(scale -> 'anchors') - 1)::TEXT")
            .doesNotContain("jsonb_array_length(scale -> 'anchors') >= 3")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }

    @Test
    void allowsReviewedPunctuationSpacingAsAContinuousDeterministicFraction()
        throws IOException {
        String sql = Files.readString(PUNCTUATION_SPACING);

        assertThat(sql)
            .contains("PUNCTUATION_SPACING_FRACTION")
            .contains("ELSIF mode <> 'CONTINUOUS'")
            .contains("ineligible global evaluator runtime survived V619")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("CASCADE");
    }
}
