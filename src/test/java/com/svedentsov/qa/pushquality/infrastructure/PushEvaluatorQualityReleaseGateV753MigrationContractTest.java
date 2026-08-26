package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorQualityReleaseGateV753MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V753__Harden_evaluator_quality_lineage_and_release_gates.sql"
    );

    @Test
    void goldenEvidenceIsExplicitlyAndImmutablyContaminationClassified()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("contamination_status VARCHAR(24) NOT NULL")
            .contains("'UNKNOWN', 'CLEAN', 'CONTAMINATED'")
            .contains("contamination_reason_code")
            .contains("ck_push_quality_dataset_revision_contamination")
            .contains("Only CLEAN HELD_OUT revisions")
            .contains("push_evaluator_quality_revision_contamination_events")
            .contains("push_evaluator_quality_dataset_revision_evidence")
            .contains("Dataset revision contamination starts UNKNOWN")
            .contains("Only HELD_OUT revisions accept contamination attestations")
            .contains("CONTAMINATED is terminal")
            .contains("contamination attestations are append-only");
    }

    @Test
    void publishedAnnotationRevisionMustUseTheExactFrozenUnitIdentity()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("OLD.status = 'READY_TO_PUBLISH'")
            .contains("NEW.status = 'PUBLISHED'")
            .contains("NEW.adjudicated_size IS DISTINCT FROM NEW.selected_size")
            .contains("unit.assignment_state <> 'ADJUDICATED'")
            .contains("unit.id = revision_item.item_id")
            .contains("unit.batch_id = NEW.id")
            .contains("Published annotation revision lineage is incomplete or mismatched");
    }

    @Test
    void revokeIsUniqueActiveHeadBoundAndAtomic() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("uq_push_evaluator_quality_decision_single_revoke")
            .contains("WHERE verdict = 'REVOKED'")
            .contains("active_approved_decision IS DISTINCT FROM approved_decision")
            .contains("Only the active approved evaluator baseline can be revoked")
            .contains("check_push_evaluator_quality_revoke_atomicity")
            .contains("Revoke and active baseline transition must commit atomically");
    }

    @Test
    void authoritativeEvidenceAndRateCardLookupsCannotBeAmbiguous()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("uq_push_quality_annotation_published_revision")
            .contains("WHERE published_revision_id IS NOT NULL")
            .contains("ix_push_quality_dataset_test_runs_operational_identity")
            .contains("guard_push_evaluator_quality_rate_card_interval")
            .contains("rotate_push_evaluator_quality_rate_card")
            .contains("outside fenced rotation")
            .contains("Rate-card rotation would invalidate attributed history")
            .contains("push_evaluator_quality_usage_facts")
            .contains("would rewrite NOT_CONFIGURED history")
            .contains("COALESCE(attempt.started_at, fact.created_at)")
            .contains("pg_advisory_xact_lock")
            .contains("rate-card intervals overlap");
    }

    @Test
    void approvalRequiresCleanGoldenAndReadyProductionMonitoringPilot()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_evaluator_quality_comparison_release_eligible")
            .contains("push_evaluator_quality_eligible_approvals")
            .contains("comparison.purpose = 'APPROVAL'")
            .contains("Exploratory comparison cannot be approved")
            .contains("revision.purpose = 'HELD_OUT'")
            .contains("revision.contamination_status = 'CLEAN'")
            .contains("batch.source_type = 'PRODUCTION_MONITORING'")
            .contains("production.source_type = 'PRODUCTION'")
            .contains("production_revision.purpose = 'PRODUCTION_MONITORING'")
            .contains("production_dataset.purpose = 'PRODUCTION_MONITORING'")
            .contains("pilot.status = 'READY'")
            .contains("pilot.snapshot_hash = batch.pilot_hash")
            .doesNotContain("batch.source_type = 'PRODUCTION'");
    }

    @Test
    void comparisonReplaySeparatesTemplateAndRuntimeBindingDigests()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("guard_push_evaluator_quality_slot_update")
            .contains("validate_push_evaluator_quality_ready")
            .contains("evaluator_version.content_digest = NEW.artifact_digest")
            .contains("evaluator_version.content_digest = slot.artifact_digest")
            .contains("actual_binding ->> 'definitionDigest'")
            .contains("= run_binding.artifact_digest")
            .contains("base_publication.evaluator_bindings_json")
            .doesNotContain("run_binding.artifact_digest = NEW.artifact_digest")
            .doesNotContain("run_binding.artifact_digest = slot.artifact_digest");
    }

    @Test
    void comparisonSlotsAreFailClosedAgainstTheirImmutableParent() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("validate_push_evaluator_quality_slot_insert")
            .contains("Evaluator quality slot must start RESERVED and unbound")
            .contains("source.status = 'RUN_SLOTS_RESERVED'")
            .contains("evidence.dataset_id = NEW.dataset_id")
            .contains("evidence.dataset_revision_id = NEW.dataset_revision_id")
            .contains("sibling.profile_publication_id")
            .contains("IS DISTINCT FROM NEW.profile_publication_id")
            .contains("NEW.side = 'CANDIDATE'")
            .contains("parent_comparison.candidate_version_id")
            .contains("parent_comparison.candidate_artifact_digest")
            .contains("NEW.side = 'BASELINE'")
            .contains("parent_comparison.comparison_type IS DISTINCT FROM 'PAIR'")
            .contains("parent_comparison.baseline_version_id")
            .contains("parent_comparison.baseline_artifact_digest")
            .contains("slot.evaluator_version_id = NEW.candidate_version_id")
            .contains("slot.artifact_digest = NEW.candidate_artifact_digest")
            .contains("NEW.comparison_type = 'PAIR'")
            .contains("slot.evaluator_version_id = NEW.baseline_version_id")
            .contains("slot.artifact_digest = NEW.baseline_artifact_digest");
    }

    @Test
    void attemptUsageIsBoundToReservedMembershipExchangeAndRateCardAuthority()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("evaluator_version_id UUID")
            .contains("Configurable semantic attempt requires exact evaluator identity")
            .contains("trg_z_push_semantic_attempt_evaluator_identity_v753")
            .contains("push_evaluator_quality_attempt_members")
            .contains("EQUAL_BY_BOUND_EVALUATOR_V1")
            .contains("Equal evaluator membership fractions are not deterministic")
            .contains("reserve_push_evaluator_quality_configurable_member")
            .contains("validate_push_semantic_exchange_membership_v753")
            .contains("complete pre-call evaluator membership")
            .contains("push_evaluator_quality_attempt_attributions")
            .contains("project_id, run_id, attempt_id, evaluator_version_id")
            .doesNotContain("uq_push_evaluator_quality_attribution_attempt")
            .contains("token_usage_confirmed BOOLEAN NOT NULL DEFAULT FALSE")
            .contains("input_tokens INTEGER")
            .contains("output_tokens INTEGER")
            .contains("ck_push_semantic_llm_exchange_tokens_v753")
            .contains("exchange.provider_name = NEW.provider")
            .contains("exchange.model_name = NEW.model")
            .contains("token_usage_confirmed")
            .contains("expected_status := 'UNAVAILABLE'")
            .contains("expected_status := 'NOT_CONFIGURED'")
            .contains("expected_status := 'EXACT'")
            .contains("expected_status := 'ALLOCATED'")
            .contains("fk_push_evaluator_quality_attribution_member")
            .contains("publication.evaluator_bindings_json")
            .contains("card.effective_from <= attempt_started_at")
            .contains("cover every reserved member atomically")
            .contains("single authority for causal allocation method and fraction");
    }

    @Test
    void sharedCostFunctionsOwnIdentityFractionsAtomicWriteAndRuntimeAcl()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("reserve_push_evaluator_quality_shared_call_v753(")
            .contains("record_push_evaluator_quality_shared_call_v753(")
            .contains("SECURITY DEFINER")
            .contains("SET search_path = pg_catalog, public")
            .contains("unnest(p_evaluator_codes)")
            .contains("publication.evaluator_bindings_json")
            .contains("Shared evaluator reservation lacks one exact immutable run-publication binding per code")
            .contains("trunc(1::NUMERIC / count(*) OVER (), 16)")
            .contains("Shared evaluator reservation replay does not match immutable membership")
            .contains("Shared evaluator attribution replay does not match immutable exchange lineage")
            .contains("expected_status := 'ALLOCATED'")
            .contains("expected_status := 'NOT_CONFIGURED'")
            .contains("expected_status := 'UNAVAILABLE'")
            .contains("REVOKE ALL ON FUNCTION reserve_push_evaluator_quality_shared_call_v753(")
            .contains("GRANT EXECUTE ON FUNCTION reserve_push_evaluator_quality_shared_call_v753(")
            .contains("REVOKE ALL ON FUNCTION record_push_evaluator_quality_shared_call_v753(")
            .contains("GRANT EXECUTE ON FUNCTION record_push_evaluator_quality_shared_call_v753(")
            .doesNotContain("p_evaluator_version_ids")
            .doesNotContain("p_allocation_fractions");
    }
}
