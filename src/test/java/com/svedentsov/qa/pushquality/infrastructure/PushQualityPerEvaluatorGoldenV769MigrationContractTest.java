package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityPerEvaluatorGoldenV769MigrationContractTest {

    private static final String MIGRATION =
        "V769__Create_per_evaluator_golden_datasets.sql";
    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );

    @Test
    void createsOneCompleteIsolatedLifecyclePerEvaluatorTarget()
        throws Exception {
        String sql = migration();

        assertThat(sql)
            .contains(
                "workflow_model VARCHAR(32) NOT NULL DEFAULT "
                    + "'LEGACY_COMMON'",
                "'PER_EVALUATOR_V1'",
                "CREATE TABLE push_quality_golden_datasets",
                "UNIQUE (evaluator_plan_id)",
                "anchor_evaluator_version_id UUID NOT NULL",
                "push-quality-golden-oracle-contract-v1",
                "push-quality-golden-compatibility-policy-v1",
                "CREATE TABLE push_quality_golden_dataset_participants",
                "'CURATOR'",
                "CREATE TABLE push_quality_golden_dataset_imports",
                "CREATE TABLE push_quality_golden_dataset_source_items",
                "CREATE TABLE push_quality_golden_dataset_waves",
                "CREATE TABLE push_quality_golden_dataset_assignments",
                "CREATE TABLE push_quality_golden_dataset_votes",
                "CREATE TABLE push_quality_golden_dataset_oracles",
                "CREATE TABLE "
                    + "push_quality_golden_dataset_readiness_assessments",
                "CREATE TABLE push_quality_golden_dataset_attestations",
                "CREATE TABLE "
                    + "push_quality_golden_dataset_release_candidates",
                "CREATE TABLE "
                    + "push_quality_golden_dataset_release_decisions",
                "CREATE TABLE push_quality_golden_dataset_events"
            );
    }

    @Test
    void rejectsHistoricalAndCrossDatasetInputReuse() throws Exception {
        String sql = migration();

        assertThat(sql)
            .contains(
                "uq_push_quality_golden_ds_source_exact_v769",
                "project_id, content_sha256",
                "uq_push_quality_golden_ds_source_normalized_v769",
                "project_id, normalized_sha256",
                "uq_push_quality_golden_ds_source_semantic_v769",
                "project_id, semantic_fingerprint",
                "uq_push_quality_golden_ds_source_template_v769",
                "project_id, template_family_fingerprint",
                "push_quality_golden_source_items legacy",
                "push_quality_dataset_items item",
                "push_content_revisions revision",
                "Golden dataset source overlaps historical work or "
                    + "dataset content"
            );
    }

    @Test
    void publishesOnlyEvaluatorSpecificRevisionsAndLinkOnlyManifest()
        throws Exception {
        String sql = migration();

        assertThat(sql)
            .contains(
                "jsonb_object_keys(item.oracle_snapshot)",
                "NOT item.oracle_snapshot ? NEW.evaluator_code",
                "Golden release must contain one oracle for its exact "
                    + "evaluator only",
                "CREATE TABLE push_quality_golden_manifests",
                "entry_count > 0",
                "CREATE TABLE push_quality_golden_manifest_entries",
                "expected_entry_count INTEGER",
                "push_quality_golden_evaluator_plans plan",
                "NEW.entry_count <> expected_entry_count",
                "Golden summary manifest requires every exact program "
                    + "dataset",
                "push_quality_golden_dataset_progress_v1",
                "AS published",
                "AS ready",
                "AS blocked"
            )
            .doesNotContain("entry_count = 56")
            .doesNotContain(
                "UPDATE push_quality_golden_programs SET workflow_model",
                "INSERT INTO push_quality_golden_datasets SELECT"
            );
    }

    @Test
    void derivesTransportCardinalityFromTheFrozenRegistryWithoutLegacyManifest()
        throws Exception {
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode files = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1dataset-import-envelope"
                + "/post/requestBody/content/multipart~1form-data/schema"
                + "/properties/files"
        );
        JsonNode transportEntries = specification.at(
            "/components/schemas/PushQualityGoldenDatasetTransportManifestV1"
                + "/properties/entries"
        );
        JsonNode transportResult = specification.at(
            "/components/schemas/PushQualityGoldenDatasetTransportResultV1"
                + "/properties"
        );
        JsonNode manifest = specification.at(
            "/components/schemas/PushQualityGoldenManifestV1/properties"
        );
        JsonNode dataset = specification.at(
            "/components/schemas/PushQualityGoldenDatasetV1"
        );

        assertThat(files.path("minItems").asInt()).isEqualTo(1);
        assertThat(files.has("maxItems")).isFalse();
        assertThat(transportEntries.path("minItems").asInt()).isEqualTo(1);
        assertThat(transportEntries.has("maxItems")).isFalse();
        assertThat(transportResult.path("entryCount")
            .path("minimum").asInt()).isEqualTo(1);
        assertThat(transportResult.path("entryCount")
            .has("maximum")).isFalse();
        assertThat(transportResult.path("entries")
            .has("maxItems")).isFalse();
        assertThat(manifest.isMissingNode()).isTrue();
        assertThat(dataset.path("required")).anySatisfy(value ->
            assertThat(value.asText()).isEqualTo("sourceCutoffAt")
        );
        assertThat(dataset.path("properties").path("sourceCutoffAt")
            .path("format").asText()).isEqualTo("date-time");
        assertThat(dataset.path("properties").path("sourceCutoffAt")
            .path("nullable").asBoolean()).isTrue();
        assertThat(specification.toString())
            .doesNotContain("all 56", "exactly 56");
    }

    @Test
    void legacyCommonCommandsCannotPromoteNewPrograms() throws Exception {
        String sql = migration();

        assertThat(sql)
            .contains(
                "legacy_writes_locked_at TIMESTAMPTZ",
                "SET legacy_writes_locked_at = clock_timestamp()",
                "reject_common_golden_for_per_evaluator_v769",
                "BEFORE INSERT ON push_quality_golden_corpus_imports",
                "BEFORE INSERT ON push_quality_golden_release_candidates",
                "reject_locked_legacy_golden_program_v769",
                "BEFORE UPDATE OR DELETE ON push_quality_golden_programs",
                "Historical LEGACY_COMMON Golden programs are immutable"
            );
    }

    @Test
    void reconcilesReleaseGuardsWhenLateV761LegacyTablesAreAbsent()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "to_regclass(\n        "
                + "'public.push_quality_golden_release_candidates'",
            "EXECUTE format(",
            "DROP TRIGGER IF EXISTS "
                + "trg_push_quality_golden_release_dataset_v761",
            "DROP TRIGGER IF EXISTS "
                + "trg_push_quality_golden_release_dataset_item_v761",
            "DROP TRIGGER IF EXISTS "
                + "trg_push_quality_golden_release_revision_v761",
            "DROP TRIGGER IF EXISTS "
                + "trg_push_quality_golden_release_revision_item_v761",
            "DO $legacy_release_trigger_v769$",
            "CREATE TRIGGER trg_push_quality_golden_legacy_release_v769"
        );
    }

    @Test
    void protectsEveryIndependentEvidenceBoundaryInTheDatabase()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "guard_push_quality_golden_ds_participant_v769",
            "Anchor evaluator author cannot participate in its Golden dataset",
            "push_quality_golden_role_allowed_v758",
            "Golden dataset workflow role permission is missing",
            "push_quality_golden_curator_allowed_v761",
            "Golden dataset curator permission is missing",
            "guard_push_quality_golden_ds_source_v769",
            "validate_push_quality_golden_ds_overlap_v769",
            "guard_push_quality_golden_ds_overlap_v769",
            "validate_push_quality_golden_ds_wave_v769",
            "guard_push_quality_golden_ds_wave_v769",
            "validate_push_quality_golden_ds_unit_v769",
            "guard_push_quality_golden_ds_assignment_v769",
            "validate_push_quality_golden_ds_readiness_v769",
            "validate_push_quality_golden_ds_attestation_v769",
            "push_quality_golden_ds_oracle_manifest_v769",
            "candidate.oracle_manifest_hash",
            "attestation.evidence_hash = entry.attestation_hash",
            "CREATE OR REPLACE FUNCTION "
                + "guard_push_quality_golden_release_dataset_v761",
            "push_quality_golden_dataset_release_candidates candidate"
        );
    }

    @Test
    void enforcesInitial120AndExact60RowExpansionWaves() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "AND target_size >= 60",
            "CASE WHEN dataset.current_wave_number = 0",
            "THEN dataset.required_target ELSE 60 END",
            "OR NEW.target_size <> expected_target",
            "OR labeled_total + NEW.target_size > maximum_total"
        );
    }

    @Test
    void reconcilesRuntimeAclToTheSameFailClosedHeadState() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "REVOKE ALL PRIVILEGES ON TABLE",
            "push_quality_golden_dataset_release_decisions",
            "push_quality_golden_manifest_entries",
            "FROM qa_runtime",
            "GRANT SELECT, INSERT ON TABLE",
            "GRANT SELECT, INSERT, UPDATE ON TABLE",
            "push_semantic_llm_exchanges",
            "push_semantic_stage_attempts"
        );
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
