-- V753 made revision contamination an append-only event projection. The base
-- revision row remains immutable UNKNOWN, so all AI control gates must read the
-- authoritative evidence view. Preserve every exact-anchor, scope, receipt,
-- timing, role and metric predicate; only the source of current status changes.
-- CREATE OR REPLACE preserves function ownership, grants and existing triggers.
-- No historical migration or stored revision is rewritten by this correction.

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

CREATE OR REPLACE FUNCTION validate_push_quality_golden_ai_control_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_snapshot JSONB;
    expected_recommendation VARCHAR(24);
BEGIN
    SELECT jsonb_build_object(
               'schemaVersion',
                   'push-quality-golden-ai-independent-control-v1',
               'candidateId', NEW.candidate_id::TEXT,
               'goldenDatasetId', NEW.golden_dataset_id::TEXT,
               'evaluatorCode', NEW.evaluator_code,
               'anchorEvaluatorVersionId',
                   NEW.anchor_evaluator_version_id::TEXT,
               'testRunId', NEW.test_run_id::TEXT,
               'controlDatasetId', NEW.dataset_id::TEXT,
               'controlRevisionId', NEW.revision_id::TEXT,
               'verificationExecutionReceiptId',
                   NEW.execution_receipt_id::TEXT,
               'itemCount', NEW.item_count,
               'completedItemCount', NEW.completed_item_count,
               'failedItemCount', NEW.failed_item_count,
               'matchedOracleCount', NEW.matched_oracle_count,
               'controlRecommendation', NEW.control_recommendation,
               'authorityModel', 'AI_OPERATED',
               'authorityManifestHash',
                   candidate.authority_manifest_hash,
               'assuranceModel', 'INDEPENDENT_CONTROL',
               'attestationStrength', NEW.attestation_strength,
               'verifiedByUserId', NEW.verified_by_user_id::TEXT
           ),
           CASE
               WHEN run.status = 'COMPLETED'
                AND run.completed_item_count = run.item_count
                AND run.failed_item_count = 0
                AND NEW.matched_oracle_count = run.item_count
                   THEN 'CONTROL_READY'
               WHEN run.status = 'COMPLETED'
                AND run.completed_item_count = run.item_count
                AND run.failed_item_count = 0
                   THEN 'CONTROL_FAILED'
               ELSE 'INCONCLUSIVE'
           END
      INTO expected_snapshot, expected_recommendation
      FROM push_quality_golden_dataset_release_candidates candidate
      JOIN push_quality_golden_datasets golden
        ON golden.id = candidate.golden_dataset_id
       AND golden.project_id = candidate.project_id
       AND golden.evaluator_code = candidate.evaluator_code
       AND golden.authority_model = 'AI_OPERATED'
       AND golden.authority_manifest_hash
           = candidate.authority_manifest_hash
      JOIN push_quality_golden_dataset_participants lead
        ON lead.golden_dataset_id = golden.id
       AND lead.project_id = golden.project_id
       AND lead.evaluator_code = golden.evaluator_code
       AND lead.participant_user_id = NEW.verified_by_user_id
       AND lead.participant_role = 'QA_LEAD'
       AND lead.principal_type = 'AI_AGENT'
       AND lead.revoked_at IS NULL
      JOIN push_quality_golden_ai_principal_grants grant_row
        ON grant_row.id = lead.ai_principal_grant_id
       AND grant_row.project_id = lead.project_id
       AND grant_row.principal_user_id = lead.participant_user_id
       AND grant_row.workflow_role = lead.participant_role
       AND grant_row.revoked_at IS NULL
      JOIN push_quality_datasets control_dataset
        ON control_dataset.id = NEW.dataset_id
       AND control_dataset.project_id = NEW.project_id
       AND control_dataset.purpose = 'HELD_OUT'
       AND control_dataset.status = 'ACTIVE'
      JOIN push_evaluator_quality_dataset_revision_evidence control_revision
        ON control_revision.id = NEW.revision_id
       AND control_revision.project_id = NEW.project_id
       AND control_revision.dataset_id = control_dataset.id
       AND control_revision.purpose = 'HELD_OUT'
       AND control_revision.contamination_status = 'CLEAN'
      JOIN push_quality_dataset_test_runs run
        ON run.id = NEW.test_run_id
       AND run.project_id = NEW.project_id
       AND run.dataset_id = control_dataset.id
       AND run.dataset_revision_id = control_revision.id
       AND run.purpose = 'HELD_OUT'
       AND run.status IN ('COMPLETED', 'PARTIAL')
      JOIN push_quality_dataset_test_run_bindings binding
        ON binding.run_id = run.id
       AND binding.project_id = run.project_id
       AND binding.dataset_id = run.dataset_id
       AND binding.dataset_revision_id = run.dataset_revision_id
       AND binding.evaluator_code = NEW.evaluator_code
       AND binding.evaluator_version_id
           = NEW.anchor_evaluator_version_id
      JOIN push_quality_golden_ai_execution_receipts receipt
        ON receipt.id = NEW.execution_receipt_id
       AND receipt.golden_dataset_id = NEW.golden_dataset_id
       AND receipt.project_id = NEW.project_id
       AND receipt.evaluator_code = NEW.evaluator_code
       AND receipt.principal_user_id = NEW.verified_by_user_id
       AND receipt.principal_grant_id = grant_row.id
       AND receipt.workflow_role = 'QA_LEAD'
       AND receipt.operation_type = 'VERIFY_INDEPENDENT_CONTROL'
       AND receipt.subject_id = NEW.id
       AND receipt.output_hash = NEW.control_hash
       AND receipt.input_hash = candidate.release_hash
       AND receipt.attestation_strength = NEW.attestation_strength
       AND receipt.request_fingerprint = NEW.request_fingerprint
       AND receipt.idempotency_key_hash = NEW.idempotency_key_hash
       AND receipt.occurred_at >= run.completed_at
       AND NEW.verified_at >= receipt.occurred_at
     WHERE candidate.id = NEW.candidate_id
       AND candidate.golden_dataset_id = NEW.golden_dataset_id
       AND candidate.project_id = NEW.project_id
       AND candidate.evaluator_code = NEW.evaluator_code
       AND candidate.anchor_evaluator_version_id
           = NEW.anchor_evaluator_version_id
       AND candidate.authority_model = 'AI_OPERATED'
       AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
       AND candidate.dataset_id <> NEW.dataset_id
       AND candidate.revision_id <> NEW.revision_id
       AND run.item_count = NEW.item_count
       AND run.completed_item_count = NEW.completed_item_count
       AND run.failed_item_count = NEW.failed_item_count
       AND run.item_count = control_revision.item_count
       AND run.completed_item_count + run.failed_item_count = run.item_count
       AND NEW.matched_oracle_count = CASE
           WHEN COALESCE(
               run.metrics -> 'evaluators' -> NEW.evaluator_code
                   ->> 'exactDecisionMatches', ''
           ) ~ '^[0-9]+$'
           THEN (run.metrics -> 'evaluators' -> NEW.evaluator_code
               ->> 'exactDecisionMatches')::INTEGER
           ELSE -1
       END
       AND (SELECT count(*)
              FROM push_quality_dataset_test_run_items item
             WHERE item.run_id = run.id
               AND item.project_id = run.project_id
               AND item.dataset_id = run.dataset_id
               AND item.dataset_revision_id = run.dataset_revision_id)
           = run.item_count
       AND (SELECT count(*)
              FROM push_quality_dataset_test_run_bindings exact_binding
             WHERE exact_binding.run_id = run.id) = 1;

    IF expected_snapshot IS NULL
       OR NEW.control_recommendation <> expected_recommendation
       OR NEW.control_snapshot IS DISTINCT FROM expected_snapshot THEN
        RAISE EXCEPTION
            'AI Golden control evidence requires a separate CLEAN HELD_OUT exact-anchor run and sealed QA execution'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE OR REPLACE FUNCTION push_quality_golden_record_ai_control_v771(
    target_control_id UUID,
    target_candidate_id UUID,
    target_test_run_id UUID,
    target_execution_receipt_id UUID,
    target_qa_lead_grant_id UUID,
    target_trace_id TEXT,
    target_attestation_strength TEXT,
    target_initiated_by_user_id UUID,
    target_request_fingerprint TEXT,
    target_idempotency_key_hash TEXT,
    target_correlation_id UUID,
    target_verified_at TIMESTAMPTZ
)
RETURNS UUID
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
DECLARE
    candidate_row public.push_quality_golden_dataset_release_candidates%ROWTYPE;
    run_row public.push_quality_dataset_test_runs%ROWTYPE;
    target_qa_lead_user_id UUID;
    target_control_dataset_id UUID;
    target_control_revision_id UUID;
    target_matched_oracle_count INTEGER;
    target_recommendation TEXT;
    target_snapshot JSONB;
    target_control_hash TEXT;
BEGIN
    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(
        pg_catalog.jsonb_build_array(
            target_candidate_id, target_test_run_id,
            'RECORD_AI_CONTROL'
        )::TEXT,
        771
    ));
    SELECT candidate.*
      INTO candidate_row
      FROM public.push_quality_golden_dataset_release_candidates candidate
     WHERE candidate.id = target_candidate_id
       AND candidate.authority_model = 'AI_OPERATED'
       AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
     FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI control requires an exact AI_OPERATED release candidate'
            USING ERRCODE = '23514';
    END IF;

    SELECT run.*
      INTO run_row
      FROM public.push_quality_dataset_test_runs run
      JOIN public.push_quality_datasets dataset
        ON dataset.id = run.dataset_id
       AND dataset.project_id = run.project_id
       AND dataset.purpose = 'HELD_OUT'
       AND dataset.status = 'ACTIVE'
      JOIN public.push_evaluator_quality_dataset_revision_evidence revision
        ON revision.id = run.dataset_revision_id
       AND revision.project_id = run.project_id
       AND revision.dataset_id = run.dataset_id
       AND revision.purpose = 'HELD_OUT'
       AND revision.contamination_status = 'CLEAN'
       AND revision.item_count = run.item_count
      JOIN public.push_quality_dataset_test_run_bindings binding
        ON binding.run_id = run.id
       AND binding.project_id = run.project_id
       AND binding.dataset_id = run.dataset_id
       AND binding.dataset_revision_id = run.dataset_revision_id
       AND binding.evaluator_code = candidate_row.evaluator_code
       AND binding.evaluator_version_id
           = candidate_row.anchor_evaluator_version_id
     WHERE run.id = target_test_run_id
       AND run.project_id = candidate_row.project_id
       AND run.purpose = 'HELD_OUT'
       AND run.status IN ('COMPLETED', 'PARTIAL')
       AND run.dataset_id <> candidate_row.dataset_id
       AND run.dataset_revision_id <> candidate_row.revision_id
       AND run.completed_item_count + run.failed_item_count = run.item_count
       AND run.completed_at <= target_verified_at
       AND (SELECT count(*)
              FROM public.push_quality_dataset_test_run_bindings exact_value
             WHERE exact_value.run_id = run.id) = 1
       AND (SELECT count(*)
              FROM public.push_quality_dataset_test_run_items item
             WHERE item.run_id = run.id
               AND item.project_id = run.project_id
               AND item.dataset_id = run.dataset_id
               AND item.dataset_revision_id = run.dataset_revision_id)
           = run.item_count;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI control requires one terminal CLEAN HELD_OUT exact-anchor run with complete metrics'
            USING ERRCODE = '23514';
    END IF;
    target_control_dataset_id := run_row.dataset_id;
    target_control_revision_id := run_row.dataset_revision_id;
    target_matched_oracle_count := CASE
        WHEN COALESCE(
            run_row.metrics -> 'evaluators'
                -> candidate_row.evaluator_code
                ->> 'exactDecisionMatches', ''
        ) ~ '^[0-9]+$'
        THEN (run_row.metrics -> 'evaluators'
            -> candidate_row.evaluator_code
            ->> 'exactDecisionMatches')::INTEGER
        ELSE -1
    END;
    IF target_matched_oracle_count < 0 THEN
        RAISE EXCEPTION
            'AI control exact-decision metric is absent or malformed'
            USING ERRCODE = '23514';
    END IF;

    SELECT grant_row.principal_user_id
      INTO target_qa_lead_user_id
      FROM public.push_quality_golden_ai_principal_grants grant_row
      JOIN public.push_quality_golden_dataset_participants lead
        ON lead.ai_principal_grant_id = grant_row.id
       AND lead.golden_dataset_id = candidate_row.golden_dataset_id
       AND lead.project_id = candidate_row.project_id
       AND lead.evaluator_code = candidate_row.evaluator_code
       AND lead.participant_user_id = grant_row.principal_user_id
       AND lead.participant_role = 'QA_LEAD'
       AND lead.principal_type = 'AI_AGENT'
       AND lead.revoked_at IS NULL
     WHERE grant_row.id = target_qa_lead_grant_id
       AND grant_row.project_id = candidate_row.project_id
       AND grant_row.workflow_role = 'QA_LEAD'
       AND grant_row.revoked_at IS NULL;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'AI control requires its exact active QA_LEAD grant'
            USING ERRCODE = '23514';
    END IF;

    target_recommendation := CASE
        WHEN run_row.status = 'COMPLETED'
         AND run_row.completed_item_count = run_row.item_count
         AND run_row.failed_item_count = 0
         AND target_matched_oracle_count = run_row.item_count
            THEN 'CONTROL_READY'
        WHEN run_row.status = 'COMPLETED'
         AND run_row.completed_item_count = run_row.item_count
         AND run_row.failed_item_count = 0
            THEN 'CONTROL_FAILED'
        ELSE 'INCONCLUSIVE'
    END;
    target_snapshot := pg_catalog.jsonb_build_object(
        'schemaVersion',
            'push-quality-golden-ai-independent-control-v1',
        'candidateId', candidate_row.id::TEXT,
        'goldenDatasetId', candidate_row.golden_dataset_id::TEXT,
        'evaluatorCode', candidate_row.evaluator_code,
        'anchorEvaluatorVersionId',
            candidate_row.anchor_evaluator_version_id::TEXT,
        'testRunId', run_row.id::TEXT,
        'controlDatasetId', target_control_dataset_id::TEXT,
        'controlRevisionId', target_control_revision_id::TEXT,
        'verificationExecutionReceiptId',
            target_execution_receipt_id::TEXT,
        'itemCount', run_row.item_count,
        'completedItemCount', run_row.completed_item_count,
        'failedItemCount', run_row.failed_item_count,
        'matchedOracleCount', target_matched_oracle_count,
        'controlRecommendation', target_recommendation,
        'authorityModel', 'AI_OPERATED',
        'authorityManifestHash', candidate_row.authority_manifest_hash,
        'assuranceModel', 'INDEPENDENT_CONTROL',
        'attestationStrength', target_attestation_strength,
        'verifiedByUserId', target_qa_lead_user_id::TEXT
    );
    target_control_hash := pg_catalog.encode(digest(
        pg_catalog.convert_to(target_snapshot::TEXT, 'UTF8'), 'sha256'
    ), 'hex');
    PERFORM public.push_quality_golden_record_ai_execution_v771(
        target_execution_receipt_id, candidate_row.golden_dataset_id,
        candidate_row.project_id, candidate_row.evaluator_code,
        target_qa_lead_grant_id, 'VERIFY_INDEPENDENT_CONTROL',
        target_control_id, candidate_row.release_hash,
        target_control_hash, target_trace_id,
        target_attestation_strength, target_initiated_by_user_id,
        target_request_fingerprint, target_idempotency_key_hash,
        target_verified_at
    );
    INSERT INTO public.push_quality_golden_dataset_ai_control_evidence (
        id, candidate_id, golden_dataset_id, project_id, evaluator_code,
        anchor_evaluator_version_id, test_run_id, dataset_id, revision_id,
        execution_receipt_id, item_count, completed_item_count,
        failed_item_count, matched_oracle_count, control_recommendation,
        assurance_model, attestation_strength, control_snapshot,
        control_hash, verified_by_user_id, request_fingerprint,
        idempotency_key_hash, correlation_id, verified_at
    ) VALUES (
        target_control_id, candidate_row.id,
        candidate_row.golden_dataset_id, candidate_row.project_id,
        candidate_row.evaluator_code,
        candidate_row.anchor_evaluator_version_id, run_row.id,
        target_control_dataset_id, target_control_revision_id,
        target_execution_receipt_id, run_row.item_count,
        run_row.completed_item_count, run_row.failed_item_count,
        target_matched_oracle_count, target_recommendation,
        'INDEPENDENT_CONTROL', target_attestation_strength,
        target_snapshot, target_control_hash, target_qa_lead_user_id,
        target_request_fingerprint, target_idempotency_key_hash,
        target_correlation_id, target_verified_at
    );
    RETURN target_control_id;
END;
$$;

CREATE OR REPLACE FUNCTION validate_push_quality_golden_control_isolation_v773()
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
      JOIN push_evaluator_quality_dataset_revision_evidence revision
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

CREATE OR REPLACE FUNCTION require_push_quality_golden_ai_control_isolation_v773()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM push_quality_golden_control_isolation_receipts proof
        JOIN push_evaluator_quality_dataset_revision_evidence revision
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
