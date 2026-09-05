package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushScoreDecisionPolicyV768MigrationContractTest {

    private static final String MIGRATION =
        "V768__Publish_profile_owned_score_decision_policy.sql";

    @Test
    void publishesAppendOnlyTypedSuccessorWithoutReinterpretingHistory()
        throws Exception {
        String sql;
        try (var input = getClass().getResourceAsStream(
            "/db/migration/" + MIGRATION
        )) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
            .contains(
                "ADD COLUMN score_decision_policy_schema_version",
                "ADD COLUMN score_decision_policy_digest",
                "push-score-decision-policy-v1",
                "push-score-decision-policy-snapshot-v1",
                "push-hard-gates-v1",
                "'minInclusive', 0::numeric",
                "'maxExclusive', 0.65::numeric",
                "'maxExclusive', 0.8::numeric",
                "'minimumScore', 0.75::numeric",
                "'minimumScore', 0::numeric",
                "'partialFailureAction', 'REVIEW'",
                "'incompleteAuditAction', 'REVIEW'",
                "'belowMinimumAction', 'REVIEW'",
                "INSERT INTO push_evaluation_profiles",
                "INSERT INTO push_profile_publication_snapshots",
                "INSERT INTO push_evaluator_profile_publications",
                "INSERT INTO push_evaluator_profile_default_events"
            )
            .contains(
                "TOV_MESSAGE_SPECIFICITY",
                "TOV_PART_COHERENCE",
                "TOV_PART_INDEPENDENCE",
                "TOV_METAPHOR_NATURALNESS",
                "TOV_SEMANTIC_REDUNDANCY",
                "TOV_PRAGMATIC_APPROPRIATENESS",
                "TOV_RUSSIAN_ORTHOGRAPHY",
                "TOV_RUSSIAN_SYNTAX",
                "TOV_RUSSIAN_GOVERNMENT",
                "TOV_RUSSIAN_AGREEMENT",
                "TOV_RUSSIAN_COLLOCATION"
            )
            .contains("NOT jsonb_path_exists(")
            .contains(
                "LOCK TABLE push_evaluation_profile_defaults "
                    + "IN SHARE ROW EXCLUSIVE MODE",
                "profile.thresholds_json -> 'batchThreshold'",
                "'{score,batchThreshold}'",
                "'{scorePolicy,batchThreshold}'",
                "IS DISTINCT FROM",
                "IS NOT DISTINCT FROM"
            )
            .doesNotContain(
                "UPDATE push_evaluation_profiles",
                "UPDATE push_profile_publication_snapshots",
                "UPDATE push_evaluator_profile_publications",
                "'onBreach', 'BLOCK'",
                "'partialFailureAction', 'BLOCK'",
                "'belowMinimumAction', 'BLOCK'",
                "'minimumScore', 1::numeric",
                " <> "
            );
        assertThat(sql.indexOf(
            "LOCK TABLE push_evaluation_profile_defaults"
        )).isLessThan(sql.indexOf(
            "CREATE TEMP TABLE push_score_decision_policy_base_v768"
        ));
    }
}
