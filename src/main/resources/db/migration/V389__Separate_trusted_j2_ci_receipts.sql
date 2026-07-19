ALTER TABLE agent_workspace_regression_ci_receipts
    ADD COLUMN trust_state VARCHAR(32) NOT NULL DEFAULT 'LEGACY_UNVERIFIED';

ALTER TABLE agent_workspace_regression_ci_receipts
    DROP CONSTRAINT IF EXISTS chk_workspace_regression_ci_approval_hashes,
    DROP CONSTRAINT IF EXISTS fk_workspace_regression_ci_receipt_approved_target,
    DROP CONSTRAINT IF EXISTS chk_workspace_regression_ci_document_binding;

ALTER TABLE agent_workspace_regression_ci_receipts
    ALTER COLUMN assessment_hash DROP NOT NULL,
    ALTER COLUMN approval_target_hash DROP NOT NULL,
    ALTER COLUMN approval_hash DROP NOT NULL;

-- There is no durable proof that a pre-V389 row passed through the trusted append
-- boundary: V385 still allowed direct table INSERTs.  Therefore every existing row
-- remains legacy evidence, even if its nullable approval columns look plausible.
ALTER TABLE agent_workspace_regression_ci_receipts
    DISABLE TRIGGER trg_workspace_regression_ci_update;

UPDATE agent_workspace_regression_ci_receipts
SET trust_state = 'LEGACY_UNVERIFIED',
    assessment_hash = NULL,
    approval_target_hash = NULL,
    approval_hash = NULL;

ALTER TABLE agent_workspace_regression_ci_receipts
    ENABLE TRIGGER trg_workspace_regression_ci_update;

ALTER TABLE agent_workspace_regression_ci_receipts
    ALTER COLUMN trust_state DROP DEFAULT,
    ADD CONSTRAINT chk_workspace_regression_ci_trust_state CHECK (
        trust_state IN ('LEGACY_UNVERIFIED', 'VERIFIED')
    ),
    ADD CONSTRAINT chk_workspace_regression_ci_trust_binding CHECK ((
        (trust_state = 'LEGACY_UNVERIFIED'
            AND assessment_hash IS NULL
            AND approval_target_hash IS NULL
            AND approval_hash IS NULL)
        OR
        (trust_state = 'VERIFIED'
            AND assessment_hash ~ '^[0-9a-f]{64}$'
            AND approval_target_hash ~ '^[0-9a-f]{64}$'
            AND approval_hash ~ '^[0-9a-f]{64}$')
    ) IS TRUE),
    ADD CONSTRAINT fk_workspace_regression_ci_receipt_approved_target
        FOREIGN KEY (approval_hash, approval_target_hash, assessment_hash)
        REFERENCES agent_workspace_regression_ci_approval_decisions(
            approval_hash, target_hash, assessment_hash
        ) ON DELETE RESTRICT;

ALTER TABLE agent_workspace_regression_ci_receipts
    ADD CONSTRAINT chk_workspace_regression_ci_document_binding CHECK ((
        trust_state = 'LEGACY_UNVERIFIED'
        OR
        (trust_state = 'VERIFIED'
            AND jsonb_typeof(receipt_json::JSONB) = 'object'
            AND receipt_json::JSONB ->> 'receiptId' = receipt_id::TEXT
            AND receipt_json::JSONB ->> 'journeyId' = journey_id::TEXT
            AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
            AND receipt_json::JSONB ->> 'verifierId' = verifier_id
            AND receipt_json::JSONB ->> 'outcome' = outcome
            AND (receipt_json::JSONB ->> 'exitCode')::INTEGER = exit_code
            AND receipt_json::JSONB ->> 'resultDigest' = result_digest
            AND receipt_json::JSONB #>> '{binding,workspaceId}' = workspace_id::TEXT
            AND receipt_json::JSONB #>> '{binding,bindingHash}' = request_binding_hash
            AND receipt_json::JSONB #>> '{binding,diffSnapshotHash}' = diff_snapshot_hash
            AND receipt_json::JSONB #>> '{binding,baseCommit}' = base_commit
            AND receipt_json::JSONB #>> '{binding,headCommit}' = head_commit
            AND receipt_json::JSONB #>> '{binding,assessmentHash}' = assessment_hash
            AND receipt_json::JSONB #>> '{binding,regressionPlanHash}' = plan_hash
            AND receipt_json::JSONB #>> '{binding,selectedTestSetHash}' = selected_test_set_hash
            AND receipt_json::JSONB #>> '{binding,approvalTargetHash}' = approval_target_hash
            AND receipt_json::JSONB #>> '{binding,approvalHash}' = approval_hash
            AND receipt_json::JSONB #>> '{binding,ciConfigurationHash}' = ci_configuration_hash
            AND receipt_json::JSONB #>> '{handle,provider}' = provider
            AND receipt_json::JSONB #>> '{handle,project}' = ci_project
            AND receipt_json::JSONB #>> '{handle,pipeline}' = pipeline
            AND receipt_json::JSONB #>> '{handle,externalRunId}' = external_run_id
            AND (receipt_json::JSONB #>> '{handle,attempt}')::INTEGER = attempt
            AND receipt_json::JSONB #>> '{handle,requestBindingHash}' = request_binding_hash
            AND CASE jsonb_typeof(receipt_json::JSONB #> '{handle,acceptedAt}')
                WHEN 'number' THEN to_timestamp(
                    (receipt_json::JSONB #>> '{handle,acceptedAt}')::DOUBLE PRECISION)
                WHEN 'string' THEN
                    (receipt_json::JSONB #>> '{handle,acceptedAt}')::TIMESTAMPTZ
                ELSE NULL END <= started_at
            AND CASE jsonb_typeof(receipt_json::JSONB -> 'startedAt')
                WHEN 'number' THEN to_timestamp(
                    (receipt_json::JSONB ->> 'startedAt')::DOUBLE PRECISION)
                WHEN 'string' THEN (receipt_json::JSONB ->> 'startedAt')::TIMESTAMPTZ
                ELSE NULL END = started_at
            AND CASE jsonb_typeof(receipt_json::JSONB -> 'finishedAt')
                WHEN 'number' THEN to_timestamp(
                    (receipt_json::JSONB ->> 'finishedAt')::DOUBLE PRECISION)
                WHEN 'string' THEN (receipt_json::JSONB ->> 'finishedAt')::TIMESTAMPTZ
                ELSE NULL END = finished_at
            AND CASE jsonb_typeof(receipt_json::JSONB -> 'verifiedAt')
                WHEN 'number' THEN to_timestamp(
                    (receipt_json::JSONB ->> 'verifiedAt')::DOUBLE PRECISION)
                WHEN 'string' THEN (receipt_json::JSONB ->> 'verifiedAt')::TIMESTAMPTZ
                ELSE NULL END = verified_at
            AND jsonb_typeof(receipt_json::JSONB -> 'executedTestIds') = 'array'
            AND jsonb_array_length(receipt_json::JSONB -> 'executedTestIds') > 0
            AND jsonb_typeof(receipt_json::JSONB -> 'evidence') = 'array'
            AND jsonb_array_length(receipt_json::JSONB -> 'evidence') > 0
            AND jsonb_path_exists(
                receipt_json::JSONB,
                '$.evidence[*] ? (@.kind == "CI_RUN" && @.integrity == "VERIFIED" && @.contentHash == $digest)',
                jsonb_build_object('digest', result_digest)
            ))
    ) IS TRUE);

CREATE OR REPLACE FUNCTION guard_workspace_regression_ci_receipt_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    call_context TEXT;
    trusted_receipt_id TEXT;
BEGIN
    GET DIAGNOSTICS call_context = PG_CONTEXT;
    trusted_receipt_id := NULLIF(
        current_setting('app.j2_ci_receipt_append_id', TRUE),
        ''
    );
    IF NEW.trust_state IS DISTINCT FROM 'VERIFIED'
       OR trusted_receipt_id IS DISTINCT FROM NEW.receipt_id::TEXT
       OR NOT EXISTS (
           SELECT 1
           FROM regexp_split_to_table(call_context, E'\n') AS context_line
           WHERE context_line ~
               '^PL/pgSQL function (public[.])?append_workspace_regression_ci_receipt[(][^)]*[)] line [0-9]+ at SQL statement$'
       ) THEN
        RAISE EXCEPTION 'J2 CI receipts may be inserted only through the verified append boundary'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_regression_ci_guard_insert
    ON agent_workspace_regression_ci_receipts;
CREATE TRIGGER trg_workspace_regression_ci_guard_insert
    BEFORE INSERT ON agent_workspace_regression_ci_receipts
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_regression_ci_receipt_insert();

DROP TRIGGER IF EXISTS trg_workspace_regression_ci_truncate
    ON agent_workspace_regression_ci_receipts;
CREATE TRIGGER trg_workspace_regression_ci_truncate
    BEFORE TRUNCATE ON agent_workspace_regression_ci_receipts
    FOR EACH STATEMENT EXECUTE FUNCTION reject_workspace_regression_mutation();

CREATE OR REPLACE FUNCTION append_workspace_regression_ci_receipt(
    p_receipt_id UUID, p_journey_id UUID, p_workspace_id UUID, p_idempotency_key VARCHAR,
    p_provider VARCHAR, p_project VARCHAR, p_pipeline VARCHAR, p_external_run_id VARCHAR,
    p_attempt INTEGER, p_binding_hash CHAR(64), p_diff_snapshot_hash CHAR(64),
    p_base_commit VARCHAR, p_head_commit VARCHAR, p_plan_hash CHAR(64),
    p_selected_hash CHAR(64), p_config_hash CHAR(64), p_assessment_hash CHAR(64),
    p_approval_target_hash CHAR(64), p_approval_hash CHAR(64), p_outcome VARCHAR,
    p_exit_code INTEGER, p_result_digest CHAR(64), p_verifier_id VARCHAR,
    p_started_at TIMESTAMP WITH TIME ZONE, p_finished_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE, p_receipt_hash CHAR(64),
    p_document_hash CHAR(64), p_document_json TEXT
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    assessment agent_workspace_regression_assessments%ROWTYPE;
    approval agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    approval_request agent_workspace_regression_ci_approval_requests%ROWTYPE;
    resume_event agent_workspace_regression_ci_resume_events%ROWTYPE;
    existing agent_workspace_regression_ci_receipts%ROWTYPE;
    accepted_at TIMESTAMP WITH TIME ZONE;
BEGIN
    IF p_receipt_id IS NULL OR p_journey_id IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL OR NULLIF(BTRIM(p_idempotency_key),'') IS NULL
       OR encode(digest(convert_to(p_document_json,'UTF8'),'sha256'),'hex') <> p_document_hash
       OR p_assessment_hash !~ '^[0-9a-f]{64}$'
       OR p_approval_target_hash !~ '^[0-9a-f]{64}$'
       OR p_approval_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Regression CI receipt command is incomplete or corrupt'
            USING ERRCODE = '22023';
    END IF;
    BEGIN
        accepted_at := CASE jsonb_typeof(p_document_json::JSONB #> '{handle,acceptedAt}')
            WHEN 'number' THEN to_timestamp(
                (p_document_json::JSONB #>> '{handle,acceptedAt}')::DOUBLE PRECISION)
            WHEN 'string' THEN
                (p_document_json::JSONB #>> '{handle,acceptedAt}')::TIMESTAMPTZ
            ELSE NULL END;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Regression CI receipt acceptedAt is invalid' USING ERRCODE = '22023';
    END;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_journey_id::TEXT || ':' || BTRIM(p_idempotency_key),385));
    SELECT * INTO existing
    FROM agent_workspace_regression_ci_receipts item
    WHERE item.journey_id=p_journey_id
      AND item.idempotency_key=BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.receipt_id IS NOT NULL THEN
        IF existing.trust_state IS DISTINCT FROM 'VERIFIED'
           OR existing.receipt_id IS DISTINCT FROM p_receipt_id
           OR existing.receipt_hash IS DISTINCT FROM p_receipt_hash
           OR existing.document_hash IS DISTINCT FROM p_document_hash
           OR existing.assessment_hash IS DISTINCT FROM p_assessment_hash
           OR existing.approval_target_hash IS DISTINCT FROM p_approval_target_hash
           OR existing.approval_hash IS DISTINCT FROM p_approval_hash THEN
            RAISE EXCEPTION 'Regression CI receipt idempotency payload mismatch'
                USING ERRCODE = '23505';
        END IF;
    END IF;
    SELECT * INTO assessment
    FROM agent_workspace_regression_assessments item
    WHERE item.journey_id=p_journey_id
    FOR SHARE;
    SELECT * INTO approval
    FROM agent_workspace_regression_ci_approval_decisions item
    WHERE item.approval_hash=p_approval_hash
      AND item.target_hash=p_approval_target_hash
      AND item.assessment_hash=p_assessment_hash;
    SELECT * INTO approval_request
    FROM agent_workspace_regression_ci_approval_requests request
    WHERE request.approval_id=approval.approval_id;
    SELECT * INTO resume_event
    FROM agent_workspace_regression_ci_resume_events resume
    WHERE resume.approval_id=approval.approval_id;
    IF assessment.journey_id IS NULL OR assessment.workspace_id <> p_workspace_id
       OR assessment.plan_status <> 'READY' OR assessment.assessment_hash <> p_assessment_hash
       OR assessment.diff_snapshot_hash <> p_diff_snapshot_hash
       OR assessment.base_commit <> p_base_commit OR assessment.head_commit <> p_head_commit
       OR assessment.plan_hash <> p_plan_hash
       OR assessment.selected_test_set_hash <> p_selected_hash
       OR approval.decision IS DISTINCT FROM 'APPROVED'
       OR approval.target_hash IS DISTINCT FROM approval_request.target_hash
       OR approval.assessment_hash IS DISTINCT FROM p_assessment_hash
       OR approval.approval_hash IS DISTINCT FROM workspace_regression_ci_claim_approval_hash(
           approval.approval_id,approval.target_hash,approval.authority_id,
           approval.decided_by,approval.approval_token_hash,approval.decided_at,
           approval_request.expires_at,approval.evidence_id,
           approval.evidence_content_hash,approval.evidence_source)
       OR approval_request.journey_id <> p_journey_id
       OR approval_request.workspace_id <> p_workspace_id
       OR approval_request.target_hash IS DISTINCT FROM p_approval_target_hash
       OR approval_request.assessment_hash IS DISTINCT FROM p_assessment_hash
       OR approval_request.ci_idempotency_key <> BTRIM(p_idempotency_key)
       OR approval_request.plan_hash <> p_plan_hash
       OR approval_request.selected_test_set_hash <> p_selected_hash
       OR approval_request.ci_configuration_hash <> p_config_hash
       OR NOT EXISTS (
           SELECT 1
           FROM agent_workspace_regression_ci_pause_approval_links link
           WHERE link.pause_id=approval_request.pause_id
             AND link.approval_id=approval_request.approval_id
              AND link.sequence_no=(
                 SELECT max(latest.sequence_no)
                 FROM agent_workspace_regression_ci_pause_approval_links latest
                 WHERE latest.pause_id=approval_request.pause_id
              ))
       OR resume_event.resume_id IS NULL
       OR resume_event.pause_id IS DISTINCT FROM approval_request.pause_id
       OR resume_event.decision_id IS DISTINCT FROM approval.decision_id
       OR resume_event.approval_hash IS DISTINCT FROM p_approval_hash
       OR resume_event.approval_target_hash IS DISTINCT FROM p_approval_target_hash
       OR accepted_at < resume_event.resumed_at
       OR accepted_at IS NULL OR accepted_at < approval.decided_at
       OR accepted_at >= approval_request.expires_at OR accepted_at > p_started_at
       OR p_started_at < approval.decided_at
       OR p_started_at >= approval_request.expires_at THEN
        RAISE EXCEPTION 'CI receipt is not bound to the current exact approved J2 target'
            USING ERRCODE = '23514';
    END IF;
    IF existing.receipt_id IS NOT NULL THEN
        RETURN QUERY SELECT existing.receipt_hash,FALSE;
        RETURN;
    END IF;
    PERFORM set_config('app.j2_ci_receipt_append_id',p_receipt_id::TEXT,TRUE);
    INSERT INTO agent_workspace_regression_ci_receipts(
        receipt_id,journey_id,workspace_id,idempotency_key,provider,ci_project,pipeline,
        external_run_id,attempt,request_binding_hash,diff_snapshot_hash,base_commit,head_commit,
        plan_hash,selected_test_set_hash,ci_configuration_hash,assessment_hash,
        approval_target_hash,approval_hash,trust_state,outcome,exit_code,result_digest,verifier_id,
        started_at,finished_at,verified_at,receipt_hash,document_hash,receipt_json
    ) VALUES (
        p_receipt_id,p_journey_id,p_workspace_id,BTRIM(p_idempotency_key),p_provider,
        p_project,p_pipeline,p_external_run_id,p_attempt,p_binding_hash,p_diff_snapshot_hash,
        p_base_commit,p_head_commit,p_plan_hash,p_selected_hash,p_config_hash,p_assessment_hash,
        p_approval_target_hash,p_approval_hash,'VERIFIED',p_outcome,p_exit_code,p_result_digest,
        p_verifier_id,p_started_at,p_finished_at,p_verified_at,p_receipt_hash,p_document_hash,
        p_document_json
    );
    PERFORM set_config('app.j2_ci_receipt_append_id','',TRUE);
    RETURN QUERY SELECT p_receipt_hash,TRUE;
END;
$$;

DROP VIEW IF EXISTS agent_workspace_regression_trusted_ci_receipts;
CREATE VIEW agent_workspace_regression_trusted_ci_receipts
WITH (security_barrier = true)
AS
SELECT receipt.*
FROM agent_workspace_regression_ci_receipts receipt
JOIN agent_workspace_regression_assessments assessment
  ON assessment.journey_id = receipt.journey_id
 AND assessment.workspace_id = receipt.workspace_id
 AND assessment.assessment_hash = receipt.assessment_hash
 AND assessment.plan_status = 'READY'
 AND assessment.plan_hash = receipt.plan_hash
 AND assessment.selected_test_set_hash = receipt.selected_test_set_hash
JOIN agent_workspace_regression_ci_approval_decisions decision
  ON decision.decision = 'APPROVED'
 AND decision.approval_hash = receipt.approval_hash
 AND decision.target_hash = receipt.approval_target_hash
 AND decision.assessment_hash = receipt.assessment_hash
JOIN agent_workspace_regression_ci_approval_requests request
  ON request.approval_id = decision.approval_id
 AND request.journey_id = receipt.journey_id
 AND request.workspace_id = receipt.workspace_id
 AND request.target_hash = receipt.approval_target_hash
 AND request.assessment_hash = receipt.assessment_hash
 AND request.ci_idempotency_key = receipt.idempotency_key
 AND request.plan_hash = receipt.plan_hash
 AND request.selected_test_set_hash = receipt.selected_test_set_hash
 AND request.ci_configuration_hash = receipt.ci_configuration_hash
JOIN agent_workspace_regression_ci_pause_approval_links link
  ON link.pause_id = request.pause_id
 AND link.approval_id = request.approval_id
 AND link.sequence_no = (
     SELECT max(latest.sequence_no)
     FROM agent_workspace_regression_ci_pause_approval_links latest
     WHERE latest.pause_id = request.pause_id
 )
JOIN agent_workspace_regression_ci_resume_events resume
  ON resume.pause_id = request.pause_id
 AND resume.approval_id = request.approval_id
 AND resume.decision_id = decision.decision_id
 AND resume.approval_hash = receipt.approval_hash
 AND resume.approval_target_hash = receipt.approval_target_hash
WHERE receipt.trust_state = 'VERIFIED'
  AND decision.approval_hash = workspace_regression_ci_claim_approval_hash(
      decision.approval_id,decision.target_hash,decision.authority_id,
      decision.decided_by,decision.approval_token_hash,decision.decided_at,
      request.expires_at,decision.evidence_id,decision.evidence_content_hash,
      decision.evidence_source)
  AND CASE jsonb_typeof(receipt.receipt_json::JSONB #> '{handle,acceptedAt}')
      WHEN 'number' THEN to_timestamp(
          (receipt.receipt_json::JSONB #>> '{handle,acceptedAt}')::DOUBLE PRECISION)
      WHEN 'string' THEN
          (receipt.receipt_json::JSONB #>> '{handle,acceptedAt}')::TIMESTAMPTZ
      ELSE NULL END >= resume.resumed_at
  AND receipt.receipt_json::JSONB #>> '{binding,assessmentHash}' = receipt.assessment_hash
  AND receipt.receipt_json::JSONB #>> '{binding,approvalTargetHash}' = receipt.approval_target_hash
  AND receipt.receipt_json::JSONB #>> '{binding,approvalHash}' = receipt.approval_hash;

REVOKE INSERT, UPDATE, DELETE, TRUNCATE
    ON agent_workspace_regression_ci_receipts FROM PUBLIC;

COMMENT ON COLUMN agent_workspace_regression_ci_receipts.trust_state IS
    'LEGACY_UNVERIFIED for pre-V389 evidence; VERIFIED only through the guarded exact append boundary.';
COMMENT ON VIEW agent_workspace_regression_trusted_ci_receipts IS
    'Read-only J2 CI receipts whose assessment, exact approval target, approval and resume links are re-verified.';
