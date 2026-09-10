CREATE TABLE push_quality_golden_control_isolation_receipts (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id),
    candidate_id UUID NOT NULL REFERENCES push_quality_golden_dataset_release_candidates(id),
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    control_dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id),
    control_revision_id UUID NOT NULL UNIQUE REFERENCES push_quality_dataset_revisions(id),
    control_content_hash CHAR(64) NOT NULL,
    item_count INTEGER NOT NULL CHECK (item_count >= 120),
    binding_canonical_json TEXT NOT NULL,
    binding_hash CHAR(64) NOT NULL,
    evidence_canonical_json TEXT NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    reference_scope_hash CHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    audited_by VARCHAR(255) NOT NULL,
    audited_at TIMESTAMPTZ NOT NULL,
    UNIQUE (project_id, audited_by, idempotency_key_hash),
    CHECK (binding_hash = encode(digest(convert_to(binding_canonical_json, 'UTF8'), 'sha256'), 'hex')),
    CHECK (evidence_hash = encode(digest(convert_to(evidence_canonical_json, 'UTF8'), 'sha256'), 'hex')),
    CHECK (reference_scope_hash ~ '^[0-9a-f]{64}$' AND request_hash ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$' AND control_content_hash ~ '^[0-9a-f]{64}$')
);

CREATE FUNCTION validate_push_quality_golden_control_isolation_v773()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    evidence JSONB := NEW.evidence_canonical_json::JSONB;
    frozen_binding JSONB;
BEGIN
    SELECT plan.profile_binding_snapshot INTO frozen_binding
      FROM push_quality_golden_datasets golden
      JOIN push_quality_golden_evaluator_plans plan
        ON plan.id = golden.evaluator_plan_id
       AND plan.project_id = golden.project_id AND plan.program_id = golden.program_id
       AND plan.evaluator_code = golden.evaluator_code
       AND plan.evaluator_version_id = golden.anchor_evaluator_version_id
      JOIN push_quality_golden_dataset_release_candidates candidate
        ON candidate.id = NEW.candidate_id AND candidate.golden_dataset_id = golden.id
       AND candidate.project_id = golden.project_id AND candidate.evaluator_code = golden.evaluator_code
       AND candidate.anchor_evaluator_version_id = golden.anchor_evaluator_version_id
      JOIN push_quality_datasets dataset
        ON dataset.id = NEW.control_dataset_id AND dataset.project_id = golden.project_id
       AND dataset.purpose = 'HELD_OUT' AND dataset.status = 'ACTIVE'
      JOIN push_quality_dataset_revisions revision
        ON revision.id = NEW.control_revision_id AND revision.dataset_id = dataset.id
       AND revision.project_id = golden.project_id AND revision.purpose = 'HELD_OUT'
       AND revision.content_sha256 = NEW.control_content_hash
       AND revision.item_count = NEW.item_count AND revision.contamination_status <> 'CONTAMINATED'
       AND revision.created_at <= NEW.audited_at
     WHERE golden.id = NEW.golden_dataset_id AND golden.project_id = NEW.project_id
       AND golden.evaluator_code = NEW.evaluator_code
       AND golden.anchor_evaluator_version_id = NEW.anchor_evaluator_version_id
       AND golden.authority_model = 'AI_OPERATED'
       AND golden.status IN ('READY_TO_PUBLISH', 'PUBLISHED')
       AND golden.source_cutoff_at IS NOT NULL
       AND candidate.dataset_id <> dataset.id AND candidate.revision_id <> revision.id
       AND (SELECT count(*) FROM push_quality_dataset_revision_items item
             WHERE item.revision_id = revision.id AND item.project_id = golden.project_id
               AND item.dataset_id = dataset.id) = NEW.item_count;
    IF frozen_binding IS NULL OR frozen_binding <> NEW.binding_canonical_json::JSONB
       OR evidence ->> 'schemaVersion' IS DISTINCT FROM 'ai-operated-golden-control-isolation-evidence-v1'
       OR evidence ->> 'projectId' IS DISTINCT FROM NEW.project_id::TEXT
       OR evidence ->> 'goldenDatasetId' IS DISTINCT FROM NEW.golden_dataset_id::TEXT
       OR evidence ->> 'controlDatasetId' IS DISTINCT FROM NEW.control_dataset_id::TEXT
       OR evidence ->> 'controlRevisionId' IS DISTINCT FROM NEW.control_revision_id::TEXT
       OR evidence ->> 'bindingHash' IS DISTINCT FROM NEW.binding_hash::TEXT
       OR evidence ->> 'referenceScopeHash' IS DISTINCT FROM NEW.reference_scope_hash::TEXT
       OR evidence ->> 'sourceCount' IS DISTINCT FROM NEW.item_count::TEXT
       OR evidence ->> 'status' IS DISTINCT FROM 'PASSED'
       OR evidence -> 'containsSourceContent' IS DISTINCT FROM 'false'::JSONB
       OR evidence -> 'checks' IS DISTINCT FROM '["EXACT","NORMALIZED","SEMANTIC","TEMPLATE","NEAR"]'::JSONB
       OR evidence ->> 'analysisVersion' IS DISTINCT FROM 'golden-evaluator-consumed-input-isolation-v1'
       OR evidence ->> 'normalizationVersion' IS DISTINCT FROM 'push-golden-overlap-normalization-v1'
       OR evidence ->> 'semanticVersion' IS DISTINCT FROM 'push-golden-semantic-bag-v1'
       OR evidence ->> 'templateVersion' IS DISTINCT FROM 'push-golden-template-family-v1'
       OR evidence -> 'nearMatchThreshold' IS DISTINCT FROM '0.85'::JSONB
       OR COALESCE(evidence ->> 'inputHash', '') !~ '^[0-9a-f]{64}$'
       OR COALESCE(evidence ->> 'referenceCount', '') !~ '^[0-9]+$' THEN
        RAISE EXCEPTION 'Independent control requires server audit bound to exact immutable inputs, anchor and reference scope'
            USING ERRCODE = '23514';
    END IF;
    IF (evidence ->> 'referenceCount')::BIGINT < (
        SELECT count(*) FROM push_quality_golden_dataset_source_items
         WHERE project_id = NEW.project_id
    ) THEN
        RAISE EXCEPTION 'Independent control audit does not cover all Golden source datasets'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_control_isolation_validate_v773
BEFORE INSERT ON push_quality_golden_control_isolation_receipts
FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_control_isolation_v773();

CREATE FUNCTION reject_push_quality_golden_control_isolation_mutation_v773()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Control isolation receipts are immutable' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER trg_push_quality_golden_control_isolation_immutable_v773
BEFORE UPDATE OR DELETE ON push_quality_golden_control_isolation_receipts
FOR EACH ROW EXECUTE FUNCTION reject_push_quality_golden_control_isolation_mutation_v773();

CREATE FUNCTION require_push_quality_golden_ai_control_isolation_v773()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM push_quality_golden_control_isolation_receipts proof
        JOIN push_quality_dataset_revisions revision
          ON revision.id = proof.control_revision_id
         AND revision.project_id = proof.project_id AND revision.dataset_id = proof.control_dataset_id
         AND revision.content_sha256 = proof.control_content_hash AND revision.contamination_status = 'CLEAN'
        JOIN push_quality_dataset_test_runs run
          ON run.id = NEW.test_run_id AND run.project_id = proof.project_id
         AND run.dataset_id = proof.control_dataset_id AND run.dataset_revision_id = proof.control_revision_id
         AND run.created_at >= proof.audited_at
        JOIN push_evaluator_profile_publications publication
          ON publication.id = run.profile_publication_id AND publication.project_id = run.project_id
         AND publication.evaluator_bindings_json = jsonb_build_array(proof.binding_canonical_json::JSONB)
        JOIN push_quality_golden_datasets golden
          ON golden.id = proof.golden_dataset_id AND golden.project_id = proof.project_id
        JOIN push_quality_golden_evaluator_plans plan
          ON plan.id = golden.evaluator_plan_id AND plan.project_id = golden.project_id
         AND plan.program_id = golden.program_id AND plan.evaluator_code = proof.evaluator_code
         AND plan.evaluator_version_id = proof.anchor_evaluator_version_id
         AND plan.profile_binding_snapshot = proof.binding_canonical_json::JSONB
        WHERE proof.project_id = NEW.project_id AND proof.golden_dataset_id = NEW.golden_dataset_id
          AND proof.candidate_id = NEW.candidate_id AND proof.evaluator_code = NEW.evaluator_code
          AND proof.anchor_evaluator_version_id = NEW.anchor_evaluator_version_id
          AND proof.control_dataset_id = NEW.dataset_id AND proof.control_revision_id = NEW.revision_id
    ) THEN
        RAISE EXCEPTION 'Independent control evidence requires a pre-run server isolation receipt for the exact revision'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_quality_golden_ai_control_isolation_v773
BEFORE INSERT ON push_quality_golden_dataset_ai_control_evidence
FOR EACH ROW EXECUTE FUNCTION require_push_quality_golden_ai_control_isolation_v773();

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
        JOIN push_quality_dataset_revisions revision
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

COMMENT ON TABLE push_quality_golden_control_isolation_receipts IS
    'Immutable server audit of raw and evaluator-consumed control inputs against all Golden sources, controls and historical references. Required before independent-control execution and approval evidence.';

REVOKE ALL ON TABLE push_quality_golden_control_isolation_receipts FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_control_isolation_v773(),
    reject_push_quality_golden_control_isolation_mutation_v773(),
    require_push_quality_golden_ai_control_isolation_v773() FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_quality_golden_control_isolation_receipts TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE push_quality_golden_control_isolation_receipts FROM qa_runtime;
    END IF;
END;
$$;
