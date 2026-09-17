package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenRuntimeDatasetContractV772MigrationContractTest {

    private static final String MIGRATION =
        "V772__Use_runtime_dataset_contract_for_per_evaluator_golden_release.sql";

    @Test
    void replacesReleaseGuardWithTheStandardRuntimeSnapshotContract()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "CREATE OR REPLACE FUNCTION "
                + "validate_push_quality_golden_ds_release_v769()",
            "jsonb_object_keys(item.input_snapshot)) <> 11",
            "item.input_snapshot ->> 'title'",
            "item.input_snapshot ->> 'body'",
            "item.input_snapshot ->> 'locale'",
            "item.input_snapshot ->> 'platform'",
            "item.input_snapshot ->> 'campaignType'",
            "item.input_snapshot ->> 'id'",
            "item.input_snapshot ->> 'insightTitle'",
            "item.input_snapshot ->> 'insightDescription'",
            "item.input_snapshot ->> 'subjectGroupKey'",
            "item.input_snapshot ? 'sourceRunId'",
            "item.input_snapshot ? 'encryptedArtifactLocator'",
            "jsonb_object_keys(item.oracle_snapshot)) <> 2",
            "item.oracle_snapshot ->> 'overallVerdict'",
            "item.oracle_snapshot -> 'evaluatorExpectations'",
            "-> NEW.evaluator_code ->> 'decision'",
            "-> NEW.evaluator_code -> 'minimumScore'",
            "-> NEW.evaluator_code -> 'maximumScore'",
            "-> NEW.evaluator_code -> 'findingCodes'"
        );
    }

    @Test
    void bindsRuntimePassBlockDecisionsToTheImmutableGoldenLabel()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "CASE oracle.final_label",
            "WHEN 'PASS' THEN 'PASS'",
            "WHEN 'FAIL' THEN 'BLOCK'",
            "ELSE 'ABSTAIN'",
            "push_quality_golden_ds_oracle_manifest_v769(",
            "NEW.oracle_manifest_hash = expected_oracle_manifest_hash"
        );
        assertThat(occurrences(sql, "WHEN 'PASS' THEN 'PASS'"))
            .isEqualTo(2);
        assertThat(occurrences(sql, "WHEN 'FAIL' THEN 'BLOCK'"))
            .isEqualTo(2);
    }

    @Test
    void preservesItemUnitOracleLineageWithoutEmbeddingTheRawOracle()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "LEFT JOIN push_quality_dataset_items runtime_item",
            "runtime_item.id = item.item_id",
            "runtime_item.project_id = item.project_id",
            "runtime_item.dataset_id = item.dataset_id",
            "LEFT JOIN push_quality_golden_dataset_annotation_units unit",
            "unit.source_item_id = item.item_id",
            "unit.golden_dataset_id = NEW.golden_dataset_id",
            "unit.project_id = NEW.project_id",
            "unit.evaluator_code = NEW.evaluator_code",
            "LEFT JOIN push_quality_golden_dataset_source_items source",
            "source.id = unit.source_item_id",
            "source.golden_dataset_id = unit.golden_dataset_id",
            "source.project_id = unit.project_id",
            "source.evaluator_code = unit.evaluator_code",
            "LEFT JOIN push_quality_golden_dataset_oracles oracle",
            "oracle.unit_id = unit.id",
            "oracle.wave_id = unit.wave_id",
            "oracle.golden_dataset_id = unit.golden_dataset_id",
            "source.eligibility_status <> 'ELIGIBLE'",
            "unit.ordinal <> item.ordinal",
            "unit.frozen_input_hash IS DISTINCT FROM source.content_sha256",
            "unit.slice_codes IS DISTINCT FROM source.slice_codes",
            "unit.assignment_state <> 'ADJUDICATED'"
        );
        assertThat(sql).doesNotContain(
            "OR NOT item.oracle_snapshot ? NEW.evaluator_code",
            "item.oracle_snapshot -> NEW.evaluator_code",
            "IS DISTINCT FROM oracle.oracle_snapshot"
        );
    }

    private static int occurrences(String value, String fragment) {
        return (value.length() - value.replace(fragment, "").length())
            / fragment.length();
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
