package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenExactReplayV770MigrationContractTest {

    private static final String MIGRATION =
        "V770__Require_exact_replay_for_per_evaluator_golden_release.sql";

    @Test
    void persistsOneImmutableExactReplayLinkPerReleaseCandidate()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "CREATE TABLE push_quality_golden_dataset_replay_evidence",
            "UNIQUE (candidate_id)",
            "UNIQUE (comparison_id)",
            "comparison.candidate_version_id\n"
                + "           = candidate.anchor_evaluator_version_id",
            "held_out.dataset_revision_id = candidate.revision_id",
            "production.dataset_revision_id <> held_out.dataset_revision_id",
            "comparison.status = 'READY'",
            "comparison.purpose = 'APPROVAL'",
            "push_evaluator_quality_comparison_release_eligible(",
            "trg_push_quality_golden_ds_replay_immutable_v770",
            "reject_push_quality_golden_ds_mutation_v769()"
        );
    }

    @Test
    void blocksPublicationWithoutSafeReplayRecommendation() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "DROP TRIGGER trg_push_quality_golden_ds_decision_insert_v769",
            "validate_push_quality_golden_ds_decision_v770",
            "JOIN push_quality_golden_dataset_replay_evidence replay",
            "replay.request_fingerprint = NEW.request_fingerprint",
            "replay.idempotency_key_hash = NEW.idempotency_key_hash",
            "replay_recommendation = 'INITIAL_BASELINE_READY'",
            "'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE'",
            "Golden dataset replay recommendation blocks publication"
        );
    }

    @Test
    void projectsCleanStateFromExistingIndependentAttestation() throws Exception {
        assertThat(migration()).contains(
            "Projected from independent per-evaluator CLEAN attestation",
            "push_evaluator_quality_revision_contamination_events",
            "attestation.target_status = 'CLEAN'",
            "golden.contamination_status = 'CLEAN'"
        );
    }

    @Test
    void retiredDecisionContractIsAbsentAndNativePublicationExposesProgress() throws Exception {
        var mapper = new ObjectMapper();
        var retired = mapper.readTree(getClass().getResourceAsStream("/openapi/push-evaluator-quality-v1.json"));
        assertThat(retired.at("/components/schemas/DecidePushQualityGoldenDatasetReleaseRequestV1").isMissingNode()).isTrue();
        assertThat(retired.at("/components/schemas/PushQualityGoldenDatasetReleaseStatusV1").isMissingNode()).isTrue();
        var nativeContract = mapper.readTree(getClass().getResourceAsStream("/openapi/push-quality-dataset-runs-v1.json"));
        var properties = nativeContract.at("/components/schemas/GoldenPublication/properties");
        assertThat(properties.has("publication")).isTrue();
        assertThat(properties.has("control")).isTrue();
        assertThat(properties.has("publishedRevisionId")).isTrue();
        assertThat(properties.has("oracleSnapshot")).isFalse();
    }

    private String migration() throws Exception {
        try (var input = getClass().getResourceAsStream(
            "/db/migration/" + MIGRATION
        )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
