-- Release candidates are append-only and protected by immutable triggers.
-- FOR SHARE unnecessarily required UPDATE permission on that evidence table.
-- Reading the immutable candidate needs no row lock; retain the existing
-- candidate/run advisory transaction lock and every control/authority check.
-- No table grants or SECURITY DEFINER authority are added.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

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
       AND candidate.assurance_model = 'INDEPENDENT_CONTROL';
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
