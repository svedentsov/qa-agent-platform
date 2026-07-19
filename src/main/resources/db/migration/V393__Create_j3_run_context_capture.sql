-- J3 input is captured by the server from a completed TMS run.  The selected
-- rows are frozen into the same artifact/receipt/evidence chain used by J8,
-- so a browser cannot manufacture an artifact id or an evidence receipt.

CREATE TABLE IF NOT EXISTS agent_j3_run_context_captures
(
    capture_id      UUID PRIMARY KEY,
    workspace_id    UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id        UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id         UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id         UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    artifact_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    receipt_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    evidence_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id       VARCHAR(120)             NOT NULL,
    project_id      UUID                     NOT NULL,
    session_id      UUID                     NOT NULL,
    source_run_id   UUID                     NOT NULL REFERENCES test_runs(id) ON DELETE RESTRICT,
    source_digest   CHAR(64)                 NOT NULL,
    run_ref         VARCHAR(256)             NOT NULL,
    run_option_json JSONB                    NOT NULL,
    payload_json    TEXT                     NOT NULL,
    requested_by    VARCHAR(160)             NOT NULL,
    idempotency_key VARCHAR(160)             NOT NULL,
    request_hash    CHAR(64)                 NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j3_run_context_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_j3_run_context_hashes CHECK (
        source_digest ~ '^[0-9a-f]{64}$' AND request_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_j3_run_context_ref CHECK (run_ref = 'tms:' || source_run_id::TEXT),
    CONSTRAINT chk_agent_j3_run_context_text CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_agent_j3_run_context_time CHECK (completed_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_j3_run_context_scope
    ON agent_j3_run_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC
    );

DROP TRIGGER IF EXISTS trg_agent_j3_run_context_append_only
    ON agent_j3_run_context_captures;
CREATE TRIGGER trg_agent_j3_run_context_append_only
    BEFORE UPDATE OR DELETE ON agent_j3_run_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION create_agent_j3_run_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_step_id UUID,
    p_task_id UUID,
    p_artifact_id UUID,
    p_receipt_id UUID,
    p_evidence_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_source_run_id UUID,
    p_source_digest VARCHAR,
    p_run_ref VARCHAR,
    p_run_option JSONB,
    p_payload_json TEXT,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    source_run test_runs%ROWTYPE;
    existing agent_j3_run_context_captures%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_actual_source_digest CHAR(64);
    v_payload JSONB;
    v_input_json TEXT;
    v_input_hash CHAR(64);
    v_artifact_hash CHAR(64);
    v_artifact_size BIGINT;
    v_route_json TEXT;
    v_route_hash CHAR(64);
    v_profile_json TEXT;
    v_profile_hash CHAR(64);
    v_plan_json TEXT;
    v_plan_hash CHAR(64);
    v_definition_hash CHAR(64);
    v_receipt_json TEXT;
    v_receipt_digest CHAR(64);
    v_artifacts_json TEXT;
    v_request_hash CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL OR p_step_id IS NULL
       OR p_task_id IS NULL OR p_artifact_id IS NULL OR p_receipt_id IS NULL
       OR p_evidence_id IS NULL OR p_workspace_id IS NULL OR p_project_id IS NULL
       OR p_session_id IS NULL OR p_source_run_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR p_source_digest !~ '^[0-9a-f]{64}$'
       OR p_run_ref IS DISTINCT FROM 'tms:' || p_source_run_id::TEXT
       OR p_payload_json IS NULL OR octet_length(convert_to(p_payload_json, 'UTF8')) > 1048576
       OR jsonb_typeof(p_run_option) <> 'object' THEN
        RAISE EXCEPTION 'J3 run context capture command is invalid' USING ERRCODE = '22023';
    END IF;

    BEGIN
        v_payload := p_payload_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J3 run context payload is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(v_payload) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(v_payload)) <> 2
       OR v_payload->>'schemaVersion' <> 'qa-context-test-run-receipt-v1'
       OR jsonb_typeof(v_payload->'authoritativeRun') <> 'object'
       OR v_payload->'authoritativeRun'->'locator'->>'provider' <> 'platform-tms-capture'
       OR v_payload->'authoritativeRun'->'locator'->>'project' <> p_project_id::TEXT
       OR v_payload->'authoritativeRun'->'locator'->>'externalRunId' <> p_capture_id::TEXT
       OR v_payload->'authoritativeRun'->'binding'->>'purpose' <> 'ORIGINAL'
       OR v_payload->'authoritativeRun'->>'resultDigest' <> lower(p_source_digest)
       OR p_run_option->>'runRef' <> p_run_ref
       OR p_run_option->>'status' <> 'FAILED'
       OR p_run_option->>'canAnalyze' <> 'true' THEN
        RAISE EXCEPTION 'J3 run context payload is not bound to the selected run'
            USING ERRCODE = '42501';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 393));
    SELECT capture.* INTO existing
    FROM agent_j3_run_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.session_id <> p_session_id
           OR existing.source_run_id <> p_source_run_id
           OR existing.source_digest <> lower(p_source_digest)
           OR existing.run_ref <> p_run_ref
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J3 run context idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.capture_id;
        RETURN;
    END IF;

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = p_workspace_id
    FOR SHARE;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = workspace_record.task_board_id
    FOR SHARE;
    IF workspace_record.id IS NULL OR board_record.id IS NULL
       OR workspace_record.status <> 'READY'
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'J3 run context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    SELECT run.* INTO source_run
    FROM test_runs run
    WHERE run.id = p_source_run_id AND run.project_id = p_project_id
    FOR SHARE;
    IF source_run.id IS NULL OR source_run.status <> 'COMPLETED'
       OR COALESCE(source_run.failed_count, 0) < 1
       OR source_run.actual_start_date IS NULL
       OR COALESCE(source_run.completed_at, source_run.actual_end_date) IS NULL
       OR LOWER(COALESCE(source_run.configuration::JSONB->>'commitHash', ''))
            !~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
       OR COALESCE(source_run.total_cases, 0) <> (
            SELECT COUNT(*) FROM test_run_results result
            WHERE result.test_run_id = source_run.id)
       OR EXISTS (
            SELECT 1 FROM test_run_results result
            WHERE result.test_run_id = source_run.id
              AND (result.status = 'NOT_RUN'
                OR (result.status = 'FAILED' AND (
                     NULLIF(BTRIM(COALESCE(result.actual_result, '')), '') IS NULL
                     OR NULLIF(BTRIM(COALESCE(result.stack_trace, '')), '') IS NULL)))
          ) THEN
        RAISE EXCEPTION 'J3 selected source run is not a complete official failure'
            USING ERRCODE = '55000';
    END IF;

    SELECT encode(digest(convert_to(jsonb_build_object(
        'run', to_jsonb(source_run),
        'results', COALESCE((SELECT jsonb_agg(jsonb_build_object(
            'id', result.id,
            'testCaseId', result.test_case_id,
            'status', result.status,
            'actualResult', result.actual_result,
            'automatedLog', result.automated_log,
            'stackTrace', result.stack_trace,
            'durationSeconds', result.duration_seconds,
            'completedAt', result.completed_at,
            'executedAt', result.executed_at
        ) ORDER BY result.test_case_id, result.id)
        FROM test_run_results result
        WHERE result.test_run_id = source_run.id), '[]'::JSONB)
    )::TEXT, 'UTF8'), 'sha256'), 'hex') INTO v_actual_source_digest;
    IF v_actual_source_digest <> lower(p_source_digest) THEN
        RAISE EXCEPTION 'J3 source run changed while it was being captured'
            USING ERRCODE = '40001';
    END IF;

    v_input_json := jsonb_build_object(
        'captureId', p_capture_id,
        'sourceRunId', p_source_run_id,
        'sourceDigest', lower(p_source_digest),
        'scope', jsonb_build_object(
            'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id,
            'sessionId', p_session_id, 'workspaceId', p_workspace_id)
    )::TEXT;
    v_input_hash := encode(digest(convert_to(v_input_json, 'UTF8'), 'sha256'), 'hex');
    v_artifact_hash := encode(digest(convert_to(p_payload_json, 'UTF8'), 'sha256'), 'hex');
    v_artifact_size := octet_length(convert_to(p_payload_json, 'UTF8'));
    v_route_json := jsonb_build_object(
        'schemaVersion', 'j3-run-context-route-v1', 'captureId', p_capture_id,
        'workspaceId', p_workspace_id, 'kind', 'CONTEXT_CAPTURE')::TEXT;
    v_route_hash := encode(digest(convert_to(v_route_json, 'UTF8'), 'sha256'), 'hex');
    v_profile_json := jsonb_build_object(
        'schemaVersion', 'j3-run-context-profile-v1', 'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.test-run.capture')::TEXT;
    v_profile_hash := encode(digest(convert_to(v_profile_json, 'UTF8'), 'sha256'), 'hex');
    v_plan_json := jsonb_build_object(
        'schemaVersion', 'j3-run-context-plan-v1', 'captureId', p_capture_id,
        'stepId', p_step_id, 'taskId', p_task_id, 'inputHash', v_input_hash)::TEXT;
    v_plan_hash := encode(digest(convert_to(v_plan_json, 'UTF8'), 'sha256'), 'hex');
    v_definition_hash := encode(digest(convert_to(
        'qa.context.test-run.capture@1', 'UTF8'), 'sha256'), 'hex');
    v_artifacts_json := jsonb_build_array(jsonb_build_object(
        'artifactId', p_artifact_id, 'artifactType', 'qa.context.test-run-receipt',
        'contentHash', v_artifact_hash, 'size', v_artifact_size,
        'verificationId', 'postgres-j3-run-context-v1'))::TEXT;
    v_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id,
        'runId', p_run_id, 'stepId', p_step_id, 'taskId', p_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id,
        'sessionId', p_session_id, 'workerId', 'postgres-j3-run-context',
        'fencingToken', 1, 'capabilityId', 'qa.context.test-run.capture',
        'capabilityVersion', '1', 'inputHash', v_input_hash,
        'outputHash', v_artifact_hash, 'outcome', 'SUCCEEDED', 'exitCode', 0,
        'artifacts', v_artifacts_json::JSONB,
        'verifierId', 'postgres-j3-run-context-verifier-v1',
        'verificationEvidenceHash', v_artifact_hash, 'verifiedAt', database_now)::TEXT;
    v_receipt_digest := encode(digest(convert_to(v_receipt_json, 'UTF8'), 'sha256'), 'hex');
    v_request_hash := encode(digest(convert_to(concat_ws('|',
        'j3-run-context-request-v1', p_workspace_id::TEXT, p_source_run_id::TEXT,
        lower(p_source_digest), BTRIM(p_requested_by), BTRIM(p_idempotency_key),
        v_artifact_hash), 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.test-run.capture', 1, v_definition_hash, v_route_hash, v_route_json,
        'DETERMINISTIC', 'j3-run-context-v1', v_profile_hash, v_profile_json,
        'j3-context:' || v_request_hash, v_plan_hash, v_plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES (
        p_step_id, p_run_id, 'J3_RUN_CONTEXT_CAPTURE', p_task_id,
        'qa.context.test-run.capture', '1', 'TOOL_AGENT', 'postgres-j3-run-context',
        'TASK_WORKER', v_input_json, v_input_hash, 'j3-context:' || p_capture_id::TEXT,
        database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES (
        p_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j3-run-context',
        'TASK_WORKER', v_input_json, 0, 1, 'j3-context:' || p_capture_id::TEXT,
        database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES (
        p_artifact_id, p_workspace_id, board_record.id, p_run_id, p_step_id, p_task_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id, 'qa.context.test-run-receipt',
        v_artifact_hash, v_artifact_size, p_payload_json, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES (
        p_receipt_id, p_run_id, p_step_id, p_task_id, board_record.id,
        'postgres-j3-run-context', 1, 'qa.context.test-run.capture', '1',
        v_input_hash, v_artifact_hash, 'SUCCEEDED', 0, v_artifacts_json,
        'postgres-j3-run-context-verifier-v1', v_artifact_hash, database_now,
        v_receipt_digest, v_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES (
        p_evidence_id, p_workspace_id, p_run_id, p_step_id, p_task_id,
        'postgres-j3-run-context', 1, p_receipt_id, 'CONTEXT',
        'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', v_artifact_hash,
        v_receipt_digest, database_now, database_now,
        'j3-context-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j3_run_context_captures(
        capture_id, workspace_id, board_id, run_id, step_id, task_id,
        artifact_id, receipt_id, evidence_id, tenant_id, project_id, session_id,
        source_run_id, source_digest, run_ref, run_option_json, payload_json,
        requested_by, idempotency_key, request_hash, created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id, p_step_id, p_task_id,
        p_artifact_id, p_receipt_id, p_evidence_id, BTRIM(p_tenant_id), p_project_id,
        p_session_id, p_source_run_id, lower(p_source_digest), p_run_ref,
        p_run_option, p_payload_json, BTRIM(p_requested_by), BTRIM(p_idempotency_key),
        v_request_hash, database_now, database_now);

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J3_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_step_id, 'J3_CONTEXT_CAPTURE_SUCCEEDED',
         NULL, 'SUCCEEDED', p_receipt_id,
         jsonb_build_object('captureId', p_capture_id, 'artifactId', p_artifact_id)::TEXT,
         database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J3_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT,
         database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

REVOKE ALL ON FUNCTION create_agent_j3_run_context_capture(
    UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, UUID, UUID,
    UUID, VARCHAR, VARCHAR, JSONB, TEXT, VARCHAR, VARCHAR
) FROM PUBLIC;

COMMENT ON TABLE agent_j3_run_context_captures IS
    'Неизменяемая серверная фиксация выбранного завершённого прогона для J3.';
