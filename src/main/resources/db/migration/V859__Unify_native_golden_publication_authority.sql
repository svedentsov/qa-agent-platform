-- Native annotation readiness and working-run readiness feed the same publisher.
-- Native control keeps its exact completed run; this does not dispatch model work.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_quality_golden_working_successors
    ALTER COLUMN readiness_gate_id DROP NOT NULL,
    ADD COLUMN native_control_id UUID UNIQUE REFERENCES push_quality_golden_native_controls(id),
    ADD COLUMN native_readiness_assessment_id UUID REFERENCES push_quality_golden_dataset_readiness_assessments(id),
    ADD COLUMN candidate_dataset_id UUID REFERENCES push_quality_datasets(id);
-- This backfill touches only metadata. Existing working successors are canonical.
ALTER TABLE push_quality_golden_working_successors DISABLE TRIGGER trg_push_quality_golden_working_successor_v856;
UPDATE push_quality_golden_working_successors SET candidate_dataset_id = golden_dataset_id;
ALTER TABLE push_quality_golden_working_successors ENABLE TRIGGER trg_push_quality_golden_working_successor_v856;
ALTER TABLE push_quality_golden_working_successors
    ALTER COLUMN candidate_dataset_id SET NOT NULL,
    ADD CONSTRAINT ck_golden_successor_readiness_authority CHECK (
        (readiness_gate_id IS NOT NULL AND native_control_id IS NULL AND native_readiness_assessment_id IS NULL)
        OR (readiness_gate_id IS NULL AND native_control_id IS NOT NULL AND native_readiness_assessment_id IS NOT NULL)
    );

CREATE OR REPLACE FUNCTION guard_push_quality_golden_working_successor_v856()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'UPDATE' AND (
        (NEW.id, NEW.readiness_gate_id, NEW.native_control_id, NEW.native_readiness_assessment_id, NEW.candidate_dataset_id, NEW.project_id, NEW.program_id,
         NEW.golden_dataset_id, NEW.dataset_revision_id, NEW.evaluator_code,
         NEW.evaluator_version_id, NEW.profile_publication_id,
         NEW.candidate_hash, NEW.created_at)
        IS DISTINCT FROM
        (OLD.id, OLD.readiness_gate_id, OLD.native_control_id, OLD.native_readiness_assessment_id, OLD.candidate_dataset_id, OLD.project_id, OLD.program_id,
         OLD.golden_dataset_id, OLD.dataset_revision_id, OLD.evaluator_code,
         OLD.evaluator_version_id, OLD.profile_publication_id,
         OLD.candidate_hash, OLD.created_at)
        OR OLD.state IN ('CONTROL_FAILED', 'RELEASED', 'FAILED')
        OR NEW.revision <> OLD.revision + 1
        OR NEW.fence_generation < OLD.fence_generation
        OR (OLD.control_dataset_id IS NOT NULL
            AND NEW.control_dataset_id IS DISTINCT FROM OLD.control_dataset_id)
        OR (OLD.control_revision_id IS NOT NULL
            AND NEW.control_revision_id IS DISTINCT FROM OLD.control_revision_id)
        OR (OLD.control_run_id IS NOT NULL
            AND NEW.control_run_id IS DISTINCT FROM OLD.control_run_id)
        OR (OLD.isolation_evidence_hash IS NOT NULL
            AND NEW.isolation_evidence_hash IS DISTINCT FROM OLD.isolation_evidence_hash)
    ) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF NOT (EXISTS (
        SELECT 1
          FROM push_quality_golden_working_revision_gates gate
         WHERE gate.id = NEW.readiness_gate_id
           AND gate.state = 'READINESS_PASSED'
           AND gate.project_id = NEW.project_id
           AND gate.program_id = NEW.program_id
           AND gate.golden_dataset_id = NEW.golden_dataset_id
           AND gate.dataset_revision_id = NEW.dataset_revision_id
           AND gate.evaluator_code = NEW.evaluator_code
           AND gate.evaluator_version_id = NEW.evaluator_version_id
           AND gate.profile_publication_id = NEW.profile_publication_id
           AND NEW.native_control_id IS NULL
           AND NEW.candidate_dataset_id = NEW.golden_dataset_id
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_golden_native_controls control
          JOIN push_quality_golden_dataset_release_candidates candidate
            ON candidate.id = control.candidate_id
          JOIN push_quality_golden_datasets golden
            ON golden.id = candidate.golden_dataset_id
           AND golden.project_id = candidate.project_id
          JOIN push_quality_golden_programs program
            ON program.id = golden.program_id AND program.project_id = golden.project_id
          JOIN push_quality_golden_evaluator_plans plan
            ON plan.id = golden.evaluator_plan_id AND plan.project_id = golden.project_id
          JOIN push_quality_dataset_test_runs native_run
            ON native_run.id = control.test_run_id AND native_run.project_id = golden.project_id
           AND native_run.dataset_id = control.dataset_id AND native_run.dataset_revision_id = control.revision_id
           AND native_run.run_plan -> 'request' ->> 'profilePublicationId' = program.profile_publication_id::text
           AND native_run.run_plan ->> 'launchPurpose' = 'INDEPENDENT_CONTROL'
          JOIN push_evaluator_profile_publications publication
            ON publication.id = native_run.profile_publication_id AND publication.project_id = golden.project_id
           AND publication.evaluator_bindings_json = jsonb_build_array(plan.profile_binding_snapshot)
          JOIN push_quality_golden_dataset_readiness_assessments assessment
            ON assessment.id = NEW.native_readiness_assessment_id
           AND assessment.golden_dataset_id = golden.id
           AND assessment.project_id = golden.project_id
           AND assessment.evaluator_code = golden.evaluator_code
           AND assessment.status = 'READY'
           AND assessment.assessment_hash = golden.readiness_hash
          JOIN push_quality_dataset_revisions revision
            ON revision.id = candidate.revision_id
           AND revision.dataset_id = candidate.dataset_id
           AND revision.project_id = candidate.project_id
           AND revision.content_sha256 = candidate.revision_content_hash
           AND revision.item_count = candidate.item_count
         WHERE control.id = NEW.native_control_id AND NEW.readiness_gate_id IS NULL
           AND control.golden_dataset_id = golden.id
           AND control.state IN ('RUNNING', 'COMPLETED')
           AND control.test_run_id IS NOT NULL
           AND golden.authority_model = 'AI_OPERATED'
           AND golden.id = NEW.golden_dataset_id AND golden.project_id = NEW.project_id
           AND golden.program_id = NEW.program_id
           AND candidate.evaluator_code = NEW.evaluator_code
           AND candidate.anchor_evaluator_version_id = NEW.evaluator_version_id
           AND candidate.dataset_id = NEW.candidate_dataset_id
           AND candidate.revision_id = NEW.dataset_revision_id
           AND candidate.release_hash = NEW.candidate_hash
           AND candidate.release_snapshot ->> 'readinessHash' = assessment.assessment_hash
           AND native_run.profile_publication_id = NEW.profile_publication_id
    )) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_READINESS_REQUIRED'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION validate_push_quality_golden_working_control_v856()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    evidence JSONB := NEW.evidence_canonical_json::JSONB;
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_working_successors successor
          JOIN push_quality_dataset_revisions revision
            ON revision.id = NEW.control_revision_id
           AND revision.project_id = successor.project_id
           AND revision.dataset_id = NEW.control_dataset_id
           AND revision.purpose = 'HELD_OUT'
           AND EXISTS (SELECT 1 FROM push_evaluator_quality_dataset_revision_evidence evidence
                       WHERE evidence.id = revision.id AND evidence.project_id = revision.project_id
                         AND evidence.contamination_status = 'CLEAN')
           AND revision.content_sha256 = NEW.control_content_sha256
           AND revision.item_count = NEW.item_count
          JOIN push_quality_datasets dataset
            ON dataset.id = revision.dataset_id
           AND dataset.project_id = revision.project_id
           AND dataset.status = 'ACTIVE'
         WHERE successor.id = NEW.successor_id
           AND successor.state = 'CONTROL_PREPARING'
           AND successor.project_id = NEW.project_id
           AND successor.golden_dataset_id = NEW.golden_dataset_id
           AND successor.evaluator_code = NEW.evaluator_code
           AND successor.evaluator_version_id = NEW.evaluator_version_id
           AND successor.profile_publication_id = NEW.profile_publication_id
           AND successor.dataset_revision_id <> NEW.control_revision_id
           AND successor.golden_dataset_id <> NEW.control_dataset_id
    ) OR evidence ->> 'schemaVersion'
            IS DISTINCT FROM 'ai-operated-golden-control-isolation-evidence-v1'
       OR evidence ->> 'projectId' IS DISTINCT FROM NEW.project_id::text
       OR evidence ->> 'goldenDatasetId' IS DISTINCT FROM NEW.golden_dataset_id::text
       OR evidence ->> 'controlDatasetId' IS DISTINCT FROM NEW.control_dataset_id::text
       OR evidence ->> 'controlRevisionId' IS DISTINCT FROM NEW.control_revision_id::text
       OR evidence ->> 'bindingHash' IS DISTINCT FROM NEW.binding_hash
       OR evidence ->> 'referenceScopeHash' IS DISTINCT FROM NEW.reference_scope_hash
       OR evidence ->> 'sourceCount' IS DISTINCT FROM NEW.item_count::text
       OR evidence ->> 'status' IS DISTINCT FROM 'PASSED'
       OR evidence -> 'containsSourceContent' IS DISTINCT FROM 'false'::jsonb
       OR evidence -> 'checks' IS DISTINCT FROM
            '["EXACT","NORMALIZED","SEMANTIC","TEMPLATE","NEAR"]'::jsonb
    THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_CONTROL_ISOLATION_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION validate_push_quality_golden_working_release_v857()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    facts JSONB := NEW.release_canonical_json::JSONB;
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_working_successors successor
          JOIN push_quality_dataset_revisions candidate
            ON candidate.id = successor.dataset_revision_id
           AND candidate.project_id = successor.project_id
           AND candidate.dataset_id = successor.candidate_dataset_id
           AND candidate.content_sha256 = NEW.content_sha256
          JOIN push_quality_golden_working_control_isolation_receipts isolation
            ON isolation.successor_id = successor.id
           AND isolation.project_id = successor.project_id
           AND isolation.golden_dataset_id = successor.golden_dataset_id
           AND isolation.control_dataset_id = successor.control_dataset_id
           AND isolation.control_revision_id = successor.control_revision_id
           AND isolation.evidence_hash = successor.isolation_evidence_hash
          JOIN push_quality_dataset_test_runs control_run
            ON control_run.id = successor.control_run_id
           AND control_run.project_id = successor.project_id
           AND control_run.dataset_id = successor.control_dataset_id
           AND control_run.dataset_revision_id = successor.control_revision_id
           AND control_run.profile_publication_id = successor.profile_publication_id
           AND control_run.status = 'COMPLETED'
           AND control_run.item_count = isolation.item_count
           AND control_run.completed_item_count = isolation.item_count
           AND control_run.failed_item_count = 0
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'evaluated')::INTEGER
               = isolation.item_count
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'exactDecisionMatches')::INTEGER
               = isolation.item_count
           AND (control_run.metrics -> 'evaluators'
                -> successor.evaluator_code ->> 'exactDecisionAccuracy')::NUMERIC
               = 1.0
         WHERE successor.id = NEW.successor_id
           AND successor.state = 'CONTROL_PASSED'
           AND successor.project_id = NEW.project_id
           AND successor.golden_dataset_id = NEW.golden_dataset_id
           AND successor.dataset_revision_id = NEW.dataset_revision_id
           AND successor.candidate_hash = NEW.candidate_hash
           AND successor.evaluator_code = NEW.evaluator_code
           AND successor.evaluator_version_id = NEW.evaluator_version_id
           AND successor.profile_publication_id = NEW.profile_publication_id
           AND successor.control_dataset_id = NEW.control_dataset_id
           AND successor.control_revision_id = NEW.control_revision_id
           AND successor.control_run_id = NEW.control_run_id
           AND successor.isolation_evidence_hash = NEW.isolation_evidence_hash
           AND successor.owner_id = NEW.released_by
           AND successor.fence_generation = NEW.fence_generation
           AND successor.lease_until > clock_timestamp()
    ) OR facts ->> 'schemaVersion' IS DISTINCT FROM 'golden-working-release-v1'
       OR facts ->> 'successorId' IS DISTINCT FROM NEW.successor_id::TEXT
       OR facts ->> 'projectId' IS DISTINCT FROM NEW.project_id::TEXT
       OR facts ->> 'goldenDatasetId' IS DISTINCT FROM NEW.golden_dataset_id::TEXT
       OR facts ->> 'datasetRevisionId' IS DISTINCT FROM NEW.dataset_revision_id::TEXT
       OR facts ->> 'contentSha256' IS DISTINCT FROM NEW.content_sha256
       OR facts ->> 'candidateHash' IS DISTINCT FROM NEW.candidate_hash
       OR facts ->> 'evaluatorCode' IS DISTINCT FROM NEW.evaluator_code
       OR facts ->> 'evaluatorVersionId' IS DISTINCT FROM NEW.evaluator_version_id::TEXT
       OR facts ->> 'profilePublicationId' IS DISTINCT FROM NEW.profile_publication_id::TEXT
       OR facts ->> 'controlDatasetId' IS DISTINCT FROM NEW.control_dataset_id::TEXT
       OR facts ->> 'controlRevisionId' IS DISTINCT FROM NEW.control_revision_id::TEXT
       OR facts ->> 'controlRunId' IS DISTINCT FROM NEW.control_run_id::TEXT
       OR facts ->> 'isolationEvidenceHash' IS DISTINCT FROM NEW.isolation_evidence_hash
    THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_EVIDENCE_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION guard_push_quality_golden_dataset_update_v769()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    -- A successor release may publish any current non-retired working aggregate
    -- and may replace a previous published revision. No legacy candidate is read.
    IF NEW.status = 'PUBLISHED' AND EXISTS (
        SELECT 1
          FROM push_quality_golden_working_release_receipts receipt
          JOIN push_quality_golden_working_successors successor
            ON successor.id = receipt.successor_id
           AND successor.state = 'CONTROL_PASSED'
         WHERE receipt.golden_dataset_id = NEW.id
           AND receipt.project_id = NEW.project_id
           AND receipt.dataset_revision_id = NEW.published_revision_id
           AND receipt.release_hash = NEW.published_release_hash
           AND successor.golden_dataset_id = NEW.id
           AND successor.dataset_revision_id = NEW.published_revision_id
    ) THEN
        IF OLD.status IN ('CANCELLED', 'SUPERSEDED')
           OR NEW.published_dataset_id IS DISTINCT FROM (SELECT dataset_id FROM push_quality_dataset_revisions WHERE id = NEW.published_revision_id AND project_id = NEW.project_id)
           OR NEW.contamination_status <> 'CLEAN'
           OR NEW.published_at IS NULL
           OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
           OR (to_jsonb(NEW) - ARRAY[
                'status','contamination_status','published_dataset_id',
                'published_revision_id','published_release_hash',
                'aggregate_revision','updated_by','updated_at','published_at'
              ]::TEXT[]) IS DISTINCT FROM
              (to_jsonb(OLD) - ARRAY[
                'status','contamination_status','published_dataset_id',
                'published_revision_id','published_release_hash',
                'aggregate_revision','updated_by','updated_at','published_at'
              ]::TEXT[])
        THEN
            RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_MUTATION_INVALID'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF OLD.status IN ('PUBLISHED', 'CANCELLED', 'SUPERSEDED') THEN
        RAISE EXCEPTION 'Terminal Golden dataset is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.evaluator_plan_id IS DISTINCT FROM OLD.evaluator_plan_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.anchor_evaluator_version_id IS DISTINCT FROM OLD.anchor_evaluator_version_id
       OR NEW.anchor_evaluator_version_number IS DISTINCT FROM OLD.anchor_evaluator_version_number
       OR NEW.oracle_contract IS DISTINCT FROM OLD.oracle_contract
       OR NEW.oracle_contract_hash IS DISTINCT FROM OLD.oracle_contract_hash
       OR NEW.compatibility_policy IS DISTINCT FROM OLD.compatibility_policy
       OR NEW.compatibility_policy_hash IS DISTINCT FROM OLD.compatibility_policy_hash
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden dataset identity and contracts are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden dataset revision must advance exactly once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'DRAFT' AND NEW.status IN ('REGISTRY_FROZEN','BLOCKED','CANCELLED')
        OR OLD.status = 'REGISTRY_FROZEN' AND NEW.status IN ('CORPUS_IMPORTED','BLOCKED','CANCELLED')
        OR OLD.status = 'CORPUS_IMPORTED' AND NEW.status IN ('CORPUS_FROZEN','BLOCKED','CANCELLED')
        OR OLD.status = 'CORPUS_FROZEN' AND NEW.status IN ('LABELING','BLOCKED','CANCELLED')
        OR OLD.status = 'LABELING' AND NEW.status IN ('INSUFFICIENT_EVIDENCE','READY_TO_PUBLISH','BLOCKED','CANCELLED')
        OR OLD.status = 'INSUFFICIENT_EVIDENCE' AND NEW.status IN ('CORPUS_IMPORTED','LABELING','BLOCKED','CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH' AND NEW.status IN ('BLOCKED','CANCELLED')
        OR OLD.status = 'BLOCKED' AND NEW.status IN ('DRAFT','REGISTRY_FROZEN','CORPUS_IMPORTED','CORPUS_FROZEN','LABELING','CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid independent Golden dataset transition'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN' AND (
        NEW.source_cutoff_at IS NULL OR NEW.registry_hash IS NULL
        OR (SELECT count(*) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
        OR (SELECT count(DISTINCT participant_role) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
        OR (SELECT count(DISTINCT participant_user_id) FROM push_quality_golden_dataset_participants participant
             WHERE participant.golden_dataset_id=NEW.id AND participant.project_id=NEW.project_id
               AND participant.revoked_at IS NULL) <> 5
    ) THEN
        RAISE EXCEPTION 'Golden dataset registry requires five distinct active roles'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'CORPUS_FROZEN' AND (
        OLD.status <> 'CORPUS_IMPORTED' OR NEW.source_item_count < NEW.required_target
        OR NEW.source_manifest_hash IS NULL OR NEW.overlap_status <> 'PASS'
        OR NEW.pending_overlap_count <> 0 OR NEW.exact_overlap_count <> 0
        OR NEW.normalized_overlap_count <> 0 OR NEW.semantic_overlap_count <> 0
        OR NEW.template_overlap_count <> 0 OR NEW.contamination_status <> 'CLEAN'
        OR NEW.latest_attestation_id IS NULL
        OR (SELECT count(*) FROM push_quality_golden_dataset_source_items source
             WHERE source.golden_dataset_id=NEW.id AND source.project_id=NEW.project_id
               AND source.eligibility_status='ELIGIBLE') <> NEW.source_item_count
    ) THEN
        RAISE EXCEPTION 'Golden dataset corpus is not independently clean and complete'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'READY_TO_PUBLISH' AND (
        NEW.readiness_hash IS NULL OR NEW.labeled_count < NEW.required_target
        OR NEW.oracle_positive_count < 60 OR NEW.oracle_negative_count < 60
        OR NEW.minimum_slice_count < 20 OR NEW.agreement_alpha_lower IS NULL
        OR NEW.agreement_alpha_lower < 0.800000 OR NEW.agreement_ci_half_width IS NULL
        OR NEW.agreement_ci_half_width > 0.050000
        OR NOT EXISTS (SELECT 1 FROM push_quality_golden_dataset_readiness_assessments value
             WHERE value.golden_dataset_id=NEW.id AND value.project_id=NEW.project_id
               AND value.evaluator_code=NEW.evaluator_code AND value.status='READY'
               AND value.assessment_hash=NEW.readiness_hash)
    ) THEN
        RAISE EXCEPTION 'Golden dataset release requires its own READY evidence'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'PUBLISHED' THEN
        RAISE EXCEPTION 'Golden publication requires a versioned successor receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION validate_push_quality_golden_release_scope_v858()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    -- Share the attestation writer's locks before reading its latest status.
    PERFORM pg_advisory_xact_lock(hashtextextended(
        jsonb_build_array(NEW.project_id, ids.revision_id)::text, 753))
      FROM unnest(ARRAY[NEW.dataset_revision_id, NEW.control_revision_id]) AS ids(revision_id)
     ORDER BY ids.revision_id;
    -- Hold the same rows through publication so a concurrent contamination or
    -- retirement update cannot slip between validation and the aggregate write.
    PERFORM golden.id
      FROM push_quality_golden_datasets golden
      JOIN push_quality_dataset_revisions candidate
        ON candidate.id = NEW.dataset_revision_id
       AND candidate.project_id = golden.project_id
       AND candidate.dataset_id = (SELECT candidate_dataset_id FROM push_quality_golden_working_successors WHERE id = NEW.successor_id)
      JOIN push_quality_datasets dataset
        ON dataset.id = candidate.dataset_id AND dataset.project_id = golden.project_id
      JOIN push_quality_dataset_revisions control
        ON control.id = NEW.control_revision_id
       AND control.project_id = golden.project_id
       AND control.dataset_id = NEW.control_dataset_id
      JOIN push_quality_datasets control_dataset
        ON control_dataset.id = control.dataset_id
       AND control_dataset.project_id = golden.project_id
     WHERE golden.id = NEW.golden_dataset_id
       AND golden.project_id = NEW.project_id
       AND golden.status NOT IN ('CANCELLED', 'SUPERSEDED')
       AND golden.contamination_status = 'CLEAN'
       AND dataset.status = 'ACTIVE'
       AND EXISTS (SELECT 1 FROM push_evaluator_quality_dataset_revision_evidence evidence
                   WHERE evidence.id = candidate.id AND evidence.project_id = candidate.project_id
                     AND evidence.contamination_status = 'CLEAN')
       AND candidate.content_sha256 = NEW.content_sha256
       AND control_dataset.status = 'ACTIVE'
       AND control.purpose = 'HELD_OUT'
       AND EXISTS (SELECT 1 FROM push_evaluator_quality_dataset_revision_evidence evidence
                   WHERE evidence.id = control.id AND evidence.project_id = control.project_id
                     AND evidence.contamination_status = 'CLEAN')
       AND control.dataset_id <> candidate.dataset_id
     -- Revisions are immutable and runtime deliberately has no UPDATE grant.
     -- Mutable attestation state is fenced by the shared advisory locks above.
     FOR UPDATE OF golden, dataset, control_dataset;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_SCOPE_INVALID' USING ERRCODE = '23514';
    END IF;

    IF (SELECT count(*) FROM push_quality_dataset_test_run_bindings binding
         WHERE binding.run_id = NEW.control_run_id) <> 1
       OR NOT EXISTS (
           SELECT 1 FROM push_quality_dataset_test_run_bindings binding
            WHERE binding.run_id = NEW.control_run_id
              AND binding.project_id = NEW.project_id
              AND binding.dataset_id = NEW.control_dataset_id
              AND binding.dataset_revision_id = NEW.control_revision_id
              AND binding.evaluator_code = NEW.evaluator_code
              AND binding.evaluator_version_id = NEW.evaluator_version_id
       ) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_BINDING_INVALID' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
