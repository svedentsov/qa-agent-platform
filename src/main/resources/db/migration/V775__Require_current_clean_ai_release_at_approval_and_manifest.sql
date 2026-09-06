-- Control evidence alone cannot approve a contaminated release revision.
-- Use V753's current event projection for the exact immutable candidate too.
-- Existing control, authority, scope and timing predicates remain unchanged.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

CREATE OR REPLACE FUNCTION push_quality_golden_ai_control_release_eligible_v771(
    target_candidate_id UUID, target_qa_lead_user_id UUID
)
RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
    SELECT EXISTS (
        SELECT 1 FROM push_quality_golden_dataset_ai_control_evidence control
        JOIN push_quality_golden_dataset_release_candidates candidate
          ON candidate.id = control.candidate_id AND candidate.golden_dataset_id = control.golden_dataset_id
         AND candidate.project_id = control.project_id AND candidate.evaluator_code = control.evaluator_code
         AND candidate.authority_model = 'AI_OPERATED' AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
        JOIN push_evaluator_quality_dataset_revision_evidence release_revision
          ON release_revision.id = candidate.revision_id AND release_revision.project_id = candidate.project_id
         AND release_revision.dataset_id = candidate.dataset_id
         AND release_revision.content_sha256 = candidate.revision_content_hash
         AND release_revision.purpose = 'HELD_OUT' AND release_revision.contamination_status = 'CLEAN'
        JOIN push_quality_golden_dataset_participants lead
          ON lead.golden_dataset_id = control.golden_dataset_id AND lead.project_id = control.project_id
         AND lead.evaluator_code = control.evaluator_code AND lead.participant_user_id = control.verified_by_user_id
         AND lead.participant_role = 'QA_LEAD' AND lead.principal_type = 'AI_AGENT' AND lead.revoked_at IS NULL
        JOIN push_quality_golden_ai_principal_grants grant_row
          ON grant_row.id = lead.ai_principal_grant_id AND grant_row.project_id = lead.project_id
         AND grant_row.principal_user_id = lead.participant_user_id AND grant_row.workflow_role = lead.participant_role
         AND grant_row.revoked_at IS NULL
        JOIN push_quality_golden_control_isolation_receipts proof
          ON proof.candidate_id = candidate.id AND proof.golden_dataset_id = control.golden_dataset_id
         AND proof.project_id = control.project_id AND proof.evaluator_code = control.evaluator_code
         AND proof.anchor_evaluator_version_id = control.anchor_evaluator_version_id
         AND proof.control_dataset_id = control.dataset_id AND proof.control_revision_id = control.revision_id
        JOIN push_evaluator_quality_dataset_revision_evidence revision
          ON revision.id = proof.control_revision_id AND revision.project_id = proof.project_id
         AND revision.dataset_id = proof.control_dataset_id AND revision.content_sha256 = proof.control_content_hash
         AND revision.contamination_status = 'CLEAN'
        JOIN push_quality_dataset_test_runs run
          ON run.id = control.test_run_id AND run.created_at >= proof.audited_at
        JOIN push_evaluator_profile_publications publication
          ON publication.id = run.profile_publication_id AND publication.project_id = proof.project_id
         AND publication.evaluator_bindings_json = jsonb_build_array(proof.binding_canonical_json::JSONB)
        WHERE control.candidate_id = target_candidate_id AND control.verified_by_user_id = target_qa_lead_user_id
          AND control.control_recommendation = 'CONTROL_READY' AND control.assurance_model = 'INDEPENDENT_CONTROL'
          AND control.completed_item_count = control.item_count AND control.failed_item_count = 0
          AND control.matched_oracle_count = control.item_count
    );
$$;

-- Approval and manifest publication are separate transactions. Re-evaluate
-- current AI evidence at the final manifest transaction boundary, after all
-- relational entries exist. Historical human-review rules remain untouched.
CREATE FUNCTION validate_push_quality_golden_manifest_current_ai_evidence_v775()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM push_quality_golden_manifest_entries entry
        WHERE entry.manifest_id = NEW.id AND entry.project_id = NEW.project_id
          AND entry.program_id = NEW.program_id AND entry.authority_model = 'AI_OPERATED'
          AND NOT EXISTS (
              SELECT 1 FROM push_quality_golden_dataset_release_candidates candidate
              JOIN push_quality_golden_dataset_release_decisions decision
                ON decision.candidate_id = candidate.id AND decision.golden_dataset_id = candidate.golden_dataset_id
               AND decision.project_id = candidate.project_id AND decision.evaluator_code = candidate.evaluator_code
               AND decision.authority_model = 'AI_OPERATED' AND decision.assurance_model = 'INDEPENDENT_CONTROL'
               AND decision.verdict = 'APPROVED' AND decision.release_hash = entry.release_hash
              JOIN push_quality_golden_dataset_ai_control_evidence control
                ON control.id = decision.control_evidence_id AND control.candidate_id = candidate.id
               AND control.golden_dataset_id = candidate.golden_dataset_id AND control.project_id = candidate.project_id
               AND control.evaluator_code = candidate.evaluator_code AND control.control_hash = entry.control_evidence_hash
              WHERE candidate.golden_dataset_id = entry.golden_dataset_id AND candidate.project_id = entry.project_id
                AND candidate.evaluator_code = entry.evaluator_code AND candidate.anchor_evaluator_version_id = entry.anchor_evaluator_version_id
                AND candidate.dataset_id = entry.dataset_id AND candidate.revision_id = entry.revision_id
                AND candidate.release_hash = entry.release_hash
                AND push_quality_golden_ai_control_release_eligible_v771(candidate.id, decision.qa_lead_user_id)
          )
    ) THEN
        RAISE EXCEPTION 'Golden manifest requires current CLEAN AI release and control evidence'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_push_quality_golden_manifest_current_ai_evidence_v775
    AFTER INSERT ON push_quality_golden_manifests
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_manifest_current_ai_evidence_v775();

REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_manifest_current_ai_evidence_v775() FROM PUBLIC;
