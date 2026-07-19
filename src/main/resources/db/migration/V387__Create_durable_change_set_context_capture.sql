-- A change-set context is a separate durable execution. It intentionally uses
-- the V359 run/step/task/artifact/receipt chain, but never becomes the primary
-- workspace run and never publishes WORKSPACE_RUN_COMPLETED.

ALTER TABLE agent_task_workspace_runs
    ADD COLUMN IF NOT EXISTS execution_kind VARCHAR(40) NOT NULL DEFAULT 'ROUTE';

ALTER TABLE agent_task_workspace_runs
    DROP CONSTRAINT IF EXISTS chk_agent_task_workspace_runs_execution_kind;
ALTER TABLE agent_task_workspace_runs
    ADD CONSTRAINT chk_agent_task_workspace_runs_execution_kind
        CHECK (execution_kind IN ('ROUTE', 'CONTEXT_CAPTURE')) NOT VALID;
ALTER TABLE agent_task_workspace_runs
    VALIDATE CONSTRAINT chk_agent_task_workspace_runs_execution_kind;

ALTER TABLE agent_task_workspace_evidence_receipts
    DROP CONSTRAINT IF EXISTS chk_workspace_evidence_kind;
ALTER TABLE agent_task_workspace_evidence_receipts
    ADD CONSTRAINT chk_workspace_evidence_kind
        CHECK (evidence_kind IN ('CONTEXT', 'CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')) NOT VALID;
ALTER TABLE agent_task_workspace_evidence_receipts
    VALIDATE CONSTRAINT chk_workspace_evidence_kind;

CREATE TABLE IF NOT EXISTS agent_task_workspace_change_set_captures
(
    capture_id       UUID PRIMARY KEY,
    workspace_id     UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id         UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id           UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id          UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id        VARCHAR(120)             NOT NULL,
    project_id       UUID                     NOT NULL,
    session_id       UUID                     NOT NULL,
    repository_id    VARCHAR(80)              NOT NULL,
    base_ref         VARCHAR(255)             NOT NULL,
    head_ref         VARCHAR(255)             NOT NULL,
    requested_by     VARCHAR(160)             NOT NULL,
    idempotency_key  VARCHAR(160)             NOT NULL,
    request_hash     CHAR(64)                 NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_change_set_capture_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_workspace_change_set_capture_repository CHECK (
        repository_id ~ '^local:[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_change_set_capture_refs CHECK (
        base_ref ~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,254}$'
        AND head_ref ~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,254}$'
        AND base_ref !~ '(^-|[.][.]|//|/$|[.]$|[.]lock$)'
        AND head_ref !~ '(^-|[.][.]|//|/$|[.]$|[.]lock$)'
        AND base_ref <> head_ref
    ),
    CONSTRAINT chk_workspace_change_set_capture_actor CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
    ),
    CONSTRAINT chk_workspace_change_set_capture_idempotency CHECK (
        NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_workspace_change_set_capture_hash CHECK (
        request_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_change_set_capture_scope
    ON agent_task_workspace_change_set_captures(
        workspace_id, tenant_id, project_id, session_id, created_at
    );

DROP TRIGGER IF EXISTS trg_workspace_change_set_capture_append_only_update
    ON agent_task_workspace_change_set_captures;
CREATE TRIGGER trg_workspace_change_set_capture_append_only_update
    BEFORE UPDATE ON agent_task_workspace_change_set_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

DROP TRIGGER IF EXISTS trg_workspace_change_set_capture_append_only_delete
    ON agent_task_workspace_change_set_captures;
CREATE TRIGGER trg_workspace_change_set_capture_append_only_delete
    BEFORE DELETE ON agent_task_workspace_change_set_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION workspace_change_set_capture_evidence_hash(
    p_input_hash VARCHAR,
    p_base_commit VARCHAR,
    p_head_commit VARCHAR,
    p_observed_at VARCHAR
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        length('qa-change-set-evidence-v1')::TEXT || ':qa-change-set-evidence-v1;' ||
        length(p_input_hash)::TEXT || ':' || p_input_hash || ';' ||
        length(p_base_commit)::TEXT || ':' || p_base_commit || ';' ||
        length(p_head_commit)::TEXT || ':' || p_head_commit || ';' ||
        length(p_observed_at)::TEXT || ':' || p_observed_at || ';',
        'UTF8'
    ), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION accept_workspace_execution_evidence(
    p_evidence_id UUID,
    p_execution_receipt_id UUID,
    p_evidence_kind VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_task_workspace_evidence_receipts
LANGUAGE plpgsql AS $$
DECLARE
    source_receipt agent_task_workspace_step_receipts%ROWTYPE;
    source_step agent_task_workspace_run_steps%ROWTYPE;
    source_run agent_task_workspace_runs%ROWTYPE;
    source_task agent_runtime_tasks%ROWTYPE;
    source_workspace agent_task_workspaces%ROWTYPE;
    existing agent_task_workspace_evidence_receipts%ROWTYPE;
    mapped_status VARCHAR;
BEGIN
    IF p_evidence_id IS NULL OR p_execution_receipt_id IS NULL
       OR p_evidence_kind NOT IN ('CONTEXT', 'CHECK', 'FINDING', 'DEFECT', 'RETEST_RUN')
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL THEN
        RAISE EXCEPTION 'Evidence command is incomplete' USING ERRCODE = '22023';
    END IF;

    SELECT receipt.* INTO source_receipt
    FROM agent_task_workspace_step_receipts receipt
    WHERE receipt.receipt_id = p_execution_receipt_id
    FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Execution receipt is absent' USING ERRCODE = '55000';
    END IF;

    SELECT step.* INTO source_step
    FROM agent_task_workspace_run_steps step
    WHERE step.id = source_receipt.step_id
      AND step.run_id = source_receipt.run_id
      AND step.queue_task_id = source_receipt.task_id
    FOR SHARE;
    SELECT run.* INTO source_run
    FROM agent_task_workspace_runs run
    WHERE run.id = source_receipt.run_id
      AND run.board_id = source_receipt.board_id
    FOR SHARE;
    SELECT task.* INTO source_task
    FROM agent_runtime_tasks task
    WHERE task.id = source_receipt.task_id
      AND task.board_id = source_receipt.board_id
    FOR SHARE;
    IF source_step.id IS NULL OR source_run.id IS NULL OR source_task.id IS NULL THEN
        RAISE EXCEPTION 'Execution context does not match receipt' USING ERRCODE = '55000';
    END IF;

    SELECT workspace.* INTO source_workspace
    FROM agent_task_workspaces workspace
    WHERE workspace.id = source_run.workspace_id
    FOR SHARE;
    mapped_status := workspace_result_status(source_receipt.outcome);
    IF source_workspace.id IS NULL
       OR source_task.claim_version <> source_receipt.fencing_token
       OR mapped_status = 'UNKNOWN'
       OR source_receipt.verified_at IS NULL
       OR NULLIF(BTRIM(source_receipt.verifier_id), '') IS NULL
       OR source_receipt.verified_at < source_run.started_at
       OR (source_receipt.outcome = 'SUCCEEDED' AND source_task.status <> 'SUCCEEDED')
       OR (source_receipt.outcome <> 'SUCCEEDED' AND source_task.status <> source_receipt.outcome)
       OR EXISTS (
            SELECT 1 FROM agent_runtime_task_leases lease
            WHERE lease.task_id = source_task.id
              AND (lease.worker_id <> source_receipt.worker_id
                   OR lease.fencing_token <> source_receipt.fencing_token)
       ) THEN
        RAISE EXCEPTION 'Receipt worker, lease, fencing, task, or time is not verified by database state'
            USING ERRCODE = '55000';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        source_workspace.id::TEXT || ':' || BTRIM(p_idempotency_key), 362));
    SELECT evidence.* INTO existing
    FROM agent_task_workspace_evidence_receipts evidence
    WHERE evidence.workspace_id = source_workspace.id
      AND evidence.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.id <> p_evidence_id
           OR existing.execution_receipt_id <> p_execution_receipt_id
           OR existing.evidence_kind <> p_evidence_kind THEN
            RAISE EXCEPTION 'Evidence idempotency key is bound to different input' USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at, idempotency_key
    ) VALUES (
        p_evidence_id, source_workspace.id, source_run.id, source_step.id, source_task.id,
        source_receipt.worker_id, source_receipt.fencing_token, source_receipt.receipt_id,
        p_evidence_kind, 'EXECUTION_RECEIPT', 'VERIFIED', mapped_status,
        source_receipt.output_hash, source_receipt.receipt_digest,
        source_receipt.verified_at, source_receipt.verified_at, BTRIM(p_idempotency_key)
    ) RETURNING * INTO existing;

    PERFORM append_workspace_verification_event(
        existing.workspace_id, 'EVIDENCE_RECEIPT', existing.id, p_idempotency_key,
        NULL, 0, NULL, existing.result_status, existing.id, existing.worker_id,
        'EXECUTION_RECEIPT_VERIFIED', jsonb_build_object(
            'runId', existing.run_id,
            'stepId', existing.step_id,
            'taskId', existing.task_id,
            'fencingToken', existing.fencing_token
        )
    );
    RETURN NEXT existing;
END;
$$;

CREATE OR REPLACE FUNCTION start_agent_task_workspace_change_set_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_step_id UUID,
    p_task_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_base_ref VARCHAR,
    p_head_ref VARCHAR,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID, run_id UUID, step_id UUID, task_id UUID, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing_record agent_task_workspace_change_set_captures%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_repository_id VARCHAR(80);
    v_input_json TEXT;
    v_input_hash CHAR(64);
    v_task_json TEXT;
    v_route_snapshot_json TEXT;
    v_route_snapshot_hash CHAR(64);
    v_runtime_profile_json TEXT;
    v_runtime_profile_hash CHAR(64);
    v_plan_json TEXT;
    v_plan_hash CHAR(64);
    v_route_definition_hash CHAR(64);
    v_run_idempotency_key VARCHAR(160);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL OR p_step_id IS NULL OR p_task_id IS NULL
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR p_base_ref IS NULL OR p_head_ref IS NULL
       OR BTRIM(p_base_ref) !~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,254}$'
       OR BTRIM(p_head_ref) !~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,254}$'
       OR BTRIM(p_base_ref) ~ '(^-|[.][.]|//|/$|[.]$|[.]lock$)'
       OR BTRIM(p_head_ref) ~ '(^-|[.][.]|//|/$|[.]$|[.]lock$)'
       OR BTRIM(p_base_ref) = BTRIM(p_head_ref) THEN
        RAISE EXCEPTION 'Change-set capture command is incomplete or unsafe' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 387));

    SELECT capture.* INTO existing_record
    FROM agent_task_workspace_change_set_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing_record.tenant_id <> BTRIM(p_tenant_id)
           OR existing_record.project_id <> p_project_id
           OR existing_record.session_id <> p_session_id
           OR existing_record.base_ref <> BTRIM(p_base_ref)
           OR existing_record.head_ref <> BTRIM(p_head_ref)
           OR existing_record.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'Change-set capture idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_record.capture_id, existing_record.run_id,
            existing_record.step_id, existing_record.task_id, FALSE;
        RETURN;
    END IF;

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = p_workspace_id
    FOR UPDATE;
    IF NOT FOUND OR workspace_record.task_board_id IS NULL
       OR workspace_record.status <> 'READY'
       OR NULLIF(BTRIM(workspace_record.repo_root), '') IS NULL
       OR NULLIF(BTRIM(workspace_record.worktree_path), '') IS NULL THEN
        RAISE EXCEPTION 'Workspace is unavailable for change-set capture' USING ERRCODE = '55000';
    END IF;

    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = workspace_record.task_board_id
    FOR SHARE;
    IF NOT FOUND
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'Workspace task board scope differs for change-set capture'
            USING ERRCODE = '42501';
    END IF;

    v_repository_id := 'local:' || encode(digest(convert_to(
        REPLACE(BTRIM(workspace_record.repo_root), E'\\', '/'), 'UTF8'), 'sha256'), 'hex');
    v_input_json := jsonb_build_object(
        'repositoryId', v_repository_id,
        'baseRef', BTRIM(p_base_ref),
        'headRef', BTRIM(p_head_ref),
        'requestedBy', BTRIM(p_requested_by),
        'scope', jsonb_build_object(
            'tenantId', BTRIM(p_tenant_id),
            'projectId', p_project_id,
            'sessionId', p_session_id,
            'workspaceId', p_workspace_id
        )
    )::TEXT;
    v_input_hash := encode(digest(convert_to(v_input_json, 'UTF8'), 'sha256'), 'hex');
    v_task_json := jsonb_build_object(
        'schemaVersion', 'workspace-context-capture-task-v1',
        'captureId', p_capture_id,
        'workspaceId', p_workspace_id,
        'runId', p_run_id,
        'stepId', p_step_id,
        'capabilityId', 'qa.context.capture',
        'capabilityVersion', '1',
        'capabilityType', 'TOOL_AGENT',
        'inputHash', v_input_hash,
        'input', v_input_json::JSONB
    )::TEXT;
    v_route_snapshot_json := jsonb_build_object(
        'schemaVersion', 'workspace-context-capture-route-v1',
        'captureId', p_capture_id,
        'workspaceId', p_workspace_id,
        'kind', 'CONTEXT_CAPTURE'
    )::TEXT;
    v_route_snapshot_hash := encode(digest(
        convert_to(v_route_snapshot_json, 'UTF8'), 'sha256'), 'hex');
    v_runtime_profile_json := jsonb_build_object(
        'schemaVersion', 'workspace-context-capture-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.capture'
    )::TEXT;
    v_runtime_profile_hash := encode(digest(
        convert_to(v_runtime_profile_json, 'UTF8'), 'sha256'), 'hex');
    v_plan_json := jsonb_build_object(
        'schemaVersion', 'workspace-context-capture-plan-v1',
        'captureId', p_capture_id,
        'stepId', p_step_id,
        'taskId', p_task_id,
        'inputHash', v_input_hash
    )::TEXT;
    v_plan_hash := encode(digest(convert_to(v_plan_json, 'UTF8'), 'sha256'), 'hex');
    v_route_definition_hash := encode(digest(
        convert_to('qa.context.capture@1', 'UTF8'), 'sha256'), 'hex');
    v_run_idempotency_key := 'context-capture:' || encode(digest(convert_to(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id,
        route_journey, route_schema_version, route_definition_id, route_definition_version,
        route_definition_hash, route_snapshot_hash, route_snapshot_json,
        runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json,
        tenant_id, project_id, session_id, created_by, deadline_at, started_at,
        execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id,
        'CONTEXT_CAPTURE', 1, 'qa.context.capture', 1,
        v_route_definition_hash, v_route_snapshot_hash, v_route_snapshot_json,
        'DETERMINISTIC', 'context-capture-v1', v_runtime_profile_hash, v_runtime_profile_json,
        v_run_idempotency_key, v_plan_hash, v_plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by), NULL, database_now,
        'CONTEXT_CAPTURE'
    );

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES (
        p_step_id, p_run_id, 'CONTEXT_CAPTURE', p_task_id, 'qa.context.capture', '1',
        'TOOL_AGENT', 'workspace-context-capture', 'TASK_WORKER', v_input_json,
        v_input_hash, 'context-capture:' || p_capture_id::TEXT, database_now
    );

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES (
        p_task_id, board_record.id, NULL, 'QUEUED', 'workspace-context-capture', 'TASK_WORKER',
        v_task_json, 0, 0, 'context-capture:' || p_capture_id::TEXT, database_now, database_now
    );

    INSERT INTO agent_task_workspace_change_set_captures(
        capture_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, repository_id, base_ref, head_ref,
        requested_by, idempotency_key, request_hash, created_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id, p_step_id, p_task_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id, v_repository_id,
        BTRIM(p_base_ref), BTRIM(p_head_ref), BTRIM(p_requested_by),
        BTRIM(p_idempotency_key), v_input_hash, database_now
    );

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), p_run_id, NULL, 'CONTEXT_CAPTURE_STARTED', 'RUNNING', NULL,
        NULL, jsonb_build_object('captureId', p_capture_id, 'requestHash', v_input_hash)::TEXT,
        database_now
    );
    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), p_run_id, p_step_id, 'CONTEXT_CAPTURE_QUEUED', NULL, 'QUEUED',
        NULL, jsonb_build_object('captureId', p_capture_id, 'queueTaskId', p_task_id)::TEXT,
        database_now
    );

    RETURN QUERY SELECT p_capture_id, p_run_id, p_step_id, p_task_id, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION recover_stale_agent_task_workspace_change_set_captures(
    p_limit INTEGER
)
RETURNS TABLE(task_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    candidate RECORD;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_limit IS NULL OR p_limit < 1 OR p_limit > 100 THEN
        RAISE EXCEPTION 'Context capture recovery limit must be between 1 and 100'
            USING ERRCODE = '22023';
    END IF;

    FOR candidate IN
        SELECT capture.capture_id, capture.run_id, capture.step_id, capture.task_id,
               task.claim_version, lease.worker_id
        FROM agent_task_workspace_change_set_captures capture
        JOIN agent_task_workspace_runs run
          ON run.id = capture.run_id
         AND run.execution_kind = 'CONTEXT_CAPTURE'
        JOIN agent_runtime_tasks task
          ON task.id = capture.task_id
         AND task.board_id = capture.board_id
        JOIN agent_runtime_task_leases lease
          ON lease.task_id = task.id
         AND lease.fencing_token = task.claim_version
        WHERE task.status IN ('CLAIMED', 'RUNNING')
          AND task.assigned_agent = 'workspace-context-capture'
          AND task.capability_profile = 'TASK_WORKER'
          AND lease.expires_at <= database_now
        ORDER BY lease.expires_at, capture.capture_id
        LIMIT p_limit
        FOR UPDATE OF task, lease SKIP LOCKED
    LOOP
        UPDATE agent_runtime_tasks task
        SET status = 'QUEUED', blocked_reason = NULL, updated_at = database_now
        WHERE task.id = candidate.task_id
          AND task.status IN ('CLAIMED', 'RUNNING')
          AND task.claim_version = candidate.claim_version
          AND EXISTS (
              SELECT 1
              FROM agent_runtime_task_leases lease
              WHERE lease.task_id = task.id
                AND lease.worker_id = candidate.worker_id
                AND lease.fencing_token = candidate.claim_version
                AND lease.expires_at <= database_now
          );
        IF FOUND THEN
            DELETE FROM agent_runtime_task_leases lease
            WHERE lease.task_id = candidate.task_id
              AND lease.worker_id = candidate.worker_id
              AND lease.fencing_token = candidate.claim_version
              AND lease.expires_at <= database_now;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'Context capture stale lease changed during recovery'
                    USING ERRCODE = '55000';
            END IF;

            INSERT INTO agent_task_workspace_step_events(
                event_id, run_id, step_id, event_type, run_status, step_status,
                receipt_id, details_json, created_at
            ) VALUES (
                gen_random_uuid(), candidate.run_id, candidate.step_id,
                'CONTEXT_CAPTURE_REQUEUED', NULL, 'QUEUED', NULL,
                jsonb_build_object(
                    'captureId', candidate.capture_id,
                    'staleFencingToken', candidate.claim_version
                )::TEXT,
                database_now
            );
            task_id := candidate.task_id;
            RETURN NEXT;
        END IF;
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION complete_agent_task_workspace_change_set_capture_step(
    p_receipt_digest VARCHAR,
    p_receipt_json TEXT
)
RETURNS TABLE(
    receipt_id UUID,
    accepted_new BOOLEAN,
    step_status VARCHAR,
    opened_task_ids JSONB,
    run_status VARCHAR,
    outbox_event_id UUID
)
LANGUAGE plpgsql
AS $$
DECLARE
    receipt JSONB;
    artifact_payload JSONB;
    v_receipt_id UUID;
    v_workspace_id UUID;
    v_board_id UUID;
    v_run_id UUID;
    v_step_id UUID;
    v_task_id UUID;
    v_project_id UUID;
    v_session_id UUID;
    v_worker_id VARCHAR;
    v_fencing_token BIGINT;
    v_capability_id VARCHAR;
    v_capability_version VARCHAR;
    v_input_hash VARCHAR;
    v_output_hash VARCHAR;
    v_outcome VARCHAR;
    v_exit_code INTEGER;
    v_tenant_id VARCHAR;
    v_verifier_id VARCHAR;
    v_verification_evidence_hash VARCHAR;
    v_verified_at TIMESTAMP WITH TIME ZONE;
    v_observed_at_text VARCHAR;
    v_observed_at TIMESTAMP WITH TIME ZONE;
    v_evidence_id UUID;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    existing_receipt agent_task_workspace_step_receipts%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    lease_record agent_runtime_task_leases%ROWTYPE;
    capture_record agent_task_workspace_change_set_captures%ROWTYPE;
    artifact_record agent_task_workspace_execution_artifacts%ROWTYPE;
BEGIN
    IF p_receipt_json IS NULL OR octet_length(p_receipt_json) > 262144
       OR p_receipt_digest IS NULL OR p_receipt_digest !~ '^[0-9a-f]{64}$'
       OR encode(digest(convert_to(p_receipt_json, 'UTF8'), 'sha256'), 'hex') <> p_receipt_digest THEN
        RAISE EXCEPTION 'Context capture receipt digest is invalid' USING ERRCODE = '22023';
    END IF;
    BEGIN
        receipt := p_receipt_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Context capture receipt is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(receipt) <> 'object'
       OR receipt->>'schemaVersion' <> '1.0'
       OR NOT (receipt ?& ARRAY[
            'schemaVersion', 'receiptId', 'workspaceId', 'boardId', 'runId', 'stepId', 'taskId',
            'tenantId', 'projectId', 'sessionId', 'workerId', 'fencingToken',
            'capabilityId', 'capabilityVersion', 'inputHash', 'outputHash', 'outcome', 'exitCode',
            'artifacts', 'verifierId', 'verificationEvidenceHash', 'verifiedAt'
       ])
       OR (SELECT COUNT(*) FROM jsonb_object_keys(receipt)) <> 22
       OR jsonb_typeof(receipt->'artifacts') <> 'array'
       OR jsonb_array_length(receipt->'artifacts') <> 1 THEN
        RAISE EXCEPTION 'Context capture receipt has an unsupported shape' USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1 FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
        WHERE jsonb_typeof(artifact.value) <> 'object'
           OR NOT (artifact.value ?& ARRAY[
                'artifactId', 'artifactType', 'contentHash', 'size', 'verificationId'
           ])
           OR (SELECT COUNT(*) FROM jsonb_object_keys(artifact.value)) <> 5
           OR (artifact.value->>'artifactId') !~
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
           OR (artifact.value->>'artifactType') !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
           OR (artifact.value->>'contentHash') !~ '^[0-9a-f]{64}$'
           OR CASE
                WHEN coalesce(artifact.value->>'size', '') ~ '^[0-9]{1,19}$'
                    THEN (artifact.value->>'size')::NUMERIC > 9223372036854775807
                ELSE TRUE
              END
           OR NULLIF(BTRIM(artifact.value->>'verificationId'), '') IS NULL
           OR LENGTH(BTRIM(artifact.value->>'verificationId')) > 160
    ) THEN
        RAISE EXCEPTION 'Context capture receipt contains an invalid artifact reference'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        v_receipt_id := (receipt->>'receiptId')::UUID;
        v_workspace_id := (receipt->>'workspaceId')::UUID;
        v_board_id := (receipt->>'boardId')::UUID;
        v_run_id := (receipt->>'runId')::UUID;
        v_step_id := (receipt->>'stepId')::UUID;
        v_task_id := (receipt->>'taskId')::UUID;
        v_project_id := (receipt->>'projectId')::UUID;
        v_session_id := (receipt->>'sessionId')::UUID;
        v_worker_id := BTRIM(receipt->>'workerId');
        v_fencing_token := (receipt->>'fencingToken')::BIGINT;
        v_capability_id := BTRIM(receipt->>'capabilityId');
        v_capability_version := BTRIM(receipt->>'capabilityVersion');
        v_input_hash := LOWER(receipt->>'inputHash');
        v_output_hash := LOWER(receipt->>'outputHash');
        v_outcome := UPPER(receipt->>'outcome');
        v_exit_code := (receipt->>'exitCode')::INTEGER;
        v_tenant_id := BTRIM(receipt->>'tenantId');
        v_verifier_id := BTRIM(receipt->>'verifierId');
        v_verification_evidence_hash := LOWER(receipt->>'verificationEvidenceHash');
        v_verified_at := (receipt->>'verifiedAt')::TIMESTAMP WITH TIME ZONE;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Context capture receipt contains an invalid typed value'
            USING ERRCODE = '22023';
    END;

    IF v_receipt_id IS NULL OR v_workspace_id IS NULL OR v_board_id IS NULL
       OR v_run_id IS NULL OR v_step_id IS NULL OR v_task_id IS NULL
       OR v_project_id IS NULL OR v_session_id IS NULL
       OR v_fencing_token IS NULL OR v_fencing_token < 0
       OR v_exit_code IS NULL OR v_verified_at IS NULL
       OR v_input_hash !~ '^[0-9a-f]{64}$'
       OR v_output_hash !~ '^[0-9a-f]{64}$'
       OR v_verification_evidence_hash !~ '^[0-9a-f]{64}$'
       OR v_outcome NOT IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
       OR (v_outcome = 'SUCCEEDED' AND v_exit_code <> 0)
       OR NULLIF(v_worker_id, '') IS NULL OR LENGTH(v_worker_id) > 160
       OR v_capability_id <> 'qa.context.capture'
       OR v_capability_version <> '1'
       OR NULLIF(v_tenant_id, '') IS NULL OR LENGTH(v_tenant_id) > 120
       OR NULLIF(v_verifier_id, '') IS NULL OR LENGTH(v_verifier_id) > 160
       OR v_verified_at > database_now + INTERVAL '30 seconds' THEN
        RAISE EXCEPTION 'Context capture receipt failed typed validation' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_run_id::TEXT, 387));
    SELECT step.* INTO step_record
    FROM agent_task_workspace_run_steps step
    WHERE step.id = v_step_id AND step.run_id = v_run_id;
    SELECT run.* INTO run_record
    FROM agent_task_workspace_runs run
    WHERE run.id = v_run_id AND run.workspace_id = v_workspace_id;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = v_board_id;
    SELECT capture.* INTO capture_record
    FROM agent_task_workspace_change_set_captures capture
    WHERE capture.run_id = v_run_id AND capture.capture_id = run_record.route_id;

    IF step_record.id IS NULL OR run_record.id IS NULL OR board_record.id IS NULL
       OR capture_record.capture_id IS NULL
       OR run_record.execution_kind <> 'CONTEXT_CAPTURE'
       OR run_record.route_journey <> 'CONTEXT_CAPTURE'
       OR run_record.board_id <> v_board_id
       OR step_record.queue_task_id <> v_task_id
       OR capture_record.workspace_id <> v_workspace_id
       OR capture_record.board_id <> v_board_id
       OR capture_record.step_id <> v_step_id
       OR capture_record.task_id <> v_task_id
       OR run_record.tenant_id <> v_tenant_id
       OR run_record.project_id <> v_project_id
       OR run_record.session_id <> v_session_id
       OR run_record.created_by <> capture_record.requested_by
       OR capture_record.tenant_id <> v_tenant_id
       OR capture_record.project_id <> v_project_id
       OR capture_record.session_id <> v_session_id
       OR board_record.tenant_id IS DISTINCT FROM v_tenant_id
       OR board_record.project_id IS DISTINCT FROM v_project_id
       OR board_record.session_id IS DISTINCT FROM v_session_id
       OR board_record.workspace_id IS DISTINCT FROM v_workspace_id::TEXT
       OR step_record.capability_id <> v_capability_id
       OR step_record.capability_version <> v_capability_version
       OR step_record.capability_type <> 'TOOL_AGENT'
       OR step_record.assigned_agent <> 'workspace-context-capture'
       OR step_record.capability_profile <> 'TASK_WORKER'
       OR step_record.input_hash <> v_input_hash
       OR capture_record.request_hash <> v_input_hash THEN
        RAISE EXCEPTION 'Context capture receipt scope, task, step, run, actor, or capability differs'
            USING ERRCODE = '42501';
    END IF;

    SELECT stored.* INTO artifact_record
    FROM agent_task_workspace_execution_artifacts stored
    WHERE stored.artifact_id = ((receipt->'artifacts'->0)->>'artifactId')::UUID
      AND stored.workspace_id = v_workspace_id
      AND stored.board_id = v_board_id
      AND stored.run_id = v_run_id
      AND stored.step_id = v_step_id
      AND stored.task_id = v_task_id
      AND stored.tenant_id = v_tenant_id
      AND stored.project_id = v_project_id
      AND stored.session_id = v_session_id
      AND stored.artifact_type = (receipt->'artifacts'->0)->>'artifactType'
      AND stored.content_hash = (receipt->'artifacts'->0)->>'contentHash'
      AND stored.content_size = ((receipt->'artifacts'->0)->>'size')::BIGINT
      AND stored.content_hash = v_output_hash;
    IF NOT FOUND OR artifact_record.content_size < 0
       OR artifact_record.content_size <> octet_length(convert_to(artifact_record.payload_json, 'UTF8'))
       OR artifact_record.content_hash <>
          encode(digest(convert_to(artifact_record.payload_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Context capture artifact is absent or differs from the durable store'
            USING ERRCODE = '42501';
    END IF;

    SELECT stored.* INTO existing_receipt
    FROM agent_task_workspace_step_receipts stored
    WHERE stored.step_id = v_step_id;
    IF FOUND THEN
        IF existing_receipt.receipt_digest <> p_receipt_digest
           OR existing_receipt.receipt_id <> v_receipt_id THEN
            RAISE EXCEPTION 'Context capture step already has a different receipt'
                USING ERRCODE = '23505';
        END IF;
        IF existing_receipt.outcome = 'SUCCEEDED' AND NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_evidence_receipts evidence
            WHERE evidence.execution_receipt_id = existing_receipt.receipt_id
              AND evidence.evidence_kind = 'CONTEXT'
              AND evidence.integrity = 'VERIFIED'
        ) THEN
            RAISE EXCEPTION 'Successful context capture is missing atomic evidence'
                USING ERRCODE = '55000';
        END IF;
        RETURN QUERY SELECT v_receipt_id, FALSE, existing_receipt.outcome,
            '[]'::JSONB, existing_receipt.outcome, NULL::UUID;
        RETURN;
    END IF;

    SELECT task.* INTO task_record
    FROM agent_runtime_tasks task
    WHERE task.id = v_task_id
    FOR UPDATE;
    SELECT lease.* INTO lease_record
    FROM agent_runtime_task_leases lease
    WHERE lease.task_id = v_task_id
    FOR UPDATE;
    IF task_record.id IS NULL OR lease_record.task_id IS NULL
       OR task_record.board_id <> v_board_id
       OR task_record.assigned_agent IS DISTINCT FROM 'workspace-context-capture'
       OR task_record.capability_profile IS DISTINCT FROM 'TASK_WORKER'
       OR task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR task_record.claim_version <> v_fencing_token
       OR lease_record.worker_id <> v_worker_id
       OR lease_record.fencing_token <> v_fencing_token
       OR lease_record.expires_at <= database_now
       OR task_record.input_payload::JSONB->>'schemaVersion' <> 'workspace-context-capture-task-v1'
       OR task_record.input_payload::JSONB->>'captureId' <> capture_record.capture_id::TEXT
       OR task_record.input_payload::JSONB->>'workspaceId' <> v_workspace_id::TEXT
       OR task_record.input_payload::JSONB->>'runId' <> v_run_id::TEXT
       OR task_record.input_payload::JSONB->>'stepId' <> v_step_id::TEXT
       OR task_record.input_payload::JSONB->>'capabilityId' <> 'qa.context.capture'
       OR task_record.input_payload::JSONB->>'capabilityVersion' <> '1'
       OR task_record.input_payload::JSONB->>'capabilityType' <> 'TOOL_AGENT'
       OR task_record.input_payload::JSONB->>'inputHash' <> v_input_hash
       OR task_record.input_payload::JSONB->'input' IS DISTINCT FROM step_record.input_payload_json::JSONB
       OR (SELECT COUNT(*) FROM jsonb_object_keys(task_record.input_payload::JSONB)) <> 10 THEN
        RAISE EXCEPTION 'Context capture worker lease is absent, expired, or fenced'
            USING ERRCODE = '55000';
    END IF;

    BEGIN
        artifact_payload := artifact_record.payload_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Context capture artifact is not JSON' USING ERRCODE = '22023';
    END;
    IF v_outcome = 'SUCCEEDED' THEN
        v_observed_at_text := artifact_payload->>'observedAt';
        BEGIN
            v_observed_at := v_observed_at_text::TIMESTAMP WITH TIME ZONE;
        EXCEPTION WHEN OTHERS THEN
            RAISE EXCEPTION 'Context capture observedAt is invalid' USING ERRCODE = '22023';
        END;
        IF artifact_record.artifact_type <> 'qa.context.change-set'
           OR jsonb_typeof(artifact_payload) <> 'object'
           OR NOT (artifact_payload ?& ARRAY[
                'schemaVersion', 'repositoryId', 'baseRef', 'baseCommit',
                'headRef', 'headCommit', 'observedAt', 'evidenceHash'
           ])
           OR (SELECT COUNT(*) FROM jsonb_object_keys(artifact_payload)) <> 8
           OR artifact_payload->>'schemaVersion' <> 'qa-context-change-set-v1'
           OR artifact_payload->>'repositoryId' <> capture_record.repository_id
           OR artifact_payload->>'baseRef' <> capture_record.base_ref
           OR artifact_payload->>'headRef' <> capture_record.head_ref
           OR LOWER(artifact_payload->>'baseCommit') !~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
           OR LOWER(artifact_payload->>'headCommit') !~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
           OR LOWER(artifact_payload->>'baseCommit') <> artifact_payload->>'baseCommit'
           OR LOWER(artifact_payload->>'headCommit') <> artifact_payload->>'headCommit'
           OR artifact_payload->>'baseCommit' = artifact_payload->>'headCommit'
           OR v_observed_at_text !~
              '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,9})?Z$'
           OR v_observed_at < run_record.started_at
           OR v_observed_at > v_verified_at
           OR artifact_record.created_at > v_verified_at + INTERVAL '30 seconds'
           OR artifact_payload->>'evidenceHash' <>
              workspace_change_set_capture_evidence_hash(
                  v_input_hash,
                  artifact_payload->>'baseCommit',
                  artifact_payload->>'headCommit',
                  v_observed_at_text
              ) THEN
            RAISE EXCEPTION 'Successful context capture artifact is not bound to its request and scope'
                USING ERRCODE = '42501';
        END IF;
    ELSE
        IF artifact_record.artifact_type <> 'qa.context.capture-failure'
           OR jsonb_typeof(artifact_payload) <> 'object'
           OR NOT (artifact_payload ?& ARRAY['schemaVersion', 'failureCode'])
           OR (SELECT COUNT(*) FROM jsonb_object_keys(artifact_payload)) <> 2
           OR artifact_payload->>'schemaVersion' <> 'qa-context-capture-failure-v1'
           OR (artifact_payload->>'failureCode') !~ '^[A-Z0-9][A-Z0-9._:-]{0,159}$' THEN
            RAISE EXCEPTION 'Failed context capture artifact has an unsupported shape'
                USING ERRCODE = '42501';
        END IF;
    END IF;

    UPDATE agent_runtime_tasks
    SET status = v_outcome,
        result_payload = p_receipt_json,
        blocked_reason = CASE WHEN v_outcome = 'FAILED' THEN 'VERIFIED_CONTEXT_CAPTURE_FAILED' ELSE NULL END,
        updated_at = database_now
    WHERE id = v_task_id
      AND board_id = v_board_id
      AND status IN ('CLAIMED', 'RUNNING')
      AND claim_version = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Context capture task lost fencing ownership' USING ERRCODE = '55000';
    END IF;

    DELETE FROM agent_runtime_task_leases
    WHERE task_id = v_task_id
      AND worker_id = v_worker_id
      AND fencing_token = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Context capture lease disappeared during completion' USING ERRCODE = '55000';
    END IF;

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome, exit_code,
        artifacts_json, verifier_id, verification_evidence_hash, verified_at,
        receipt_digest, receipt_json, created_at
    ) VALUES (
        v_receipt_id, v_run_id, v_step_id, v_task_id, v_board_id, v_worker_id, v_fencing_token,
        v_capability_id, v_capability_version, v_input_hash, v_output_hash, v_outcome, v_exit_code,
        (receipt->'artifacts')::TEXT, v_verifier_id, v_verification_evidence_hash, v_verified_at,
        p_receipt_digest, p_receipt_json, database_now
    );

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), v_run_id, v_step_id, 'CONTEXT_CAPTURE_' || v_outcome,
        NULL, v_outcome, v_receipt_id,
        jsonb_build_object('captureId', capture_record.capture_id,
                           'taskId', v_task_id,
                           'receiptDigest', p_receipt_digest)::TEXT,
        database_now
    );

    IF v_outcome = 'SUCCEEDED' THEN
        SELECT evidence.id INTO v_evidence_id
        FROM accept_workspace_execution_evidence(
            gen_random_uuid(), v_receipt_id, 'CONTEXT',
            'context-capture:' || capture_record.capture_id::TEXT
        ) evidence;
        IF v_evidence_id IS NULL THEN
            RAISE EXCEPTION 'Context capture evidence was not accepted atomically'
                USING ERRCODE = '55000';
        END IF;
    END IF;

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), v_run_id, NULL, 'CONTEXT_CAPTURE_RUN_' || v_outcome,
        v_outcome, NULL, NULL,
        jsonb_build_object('captureId', capture_record.capture_id,
                           'contextEvidenceId', v_evidence_id)::TEXT,
        database_now
    );

    RETURN QUERY SELECT v_receipt_id, TRUE, v_outcome,
        '[]'::JSONB, v_outcome, NULL::UUID;
END;
$$;

COMMENT ON TABLE agent_task_workspace_change_set_captures IS
    'Immutable command ledger for auxiliary, verifier-backed CHANGE_SET context captures.';
COMMENT ON FUNCTION start_agent_task_workspace_change_set_capture IS
    'Creates one auxiliary CONTEXT_CAPTURE run/step/task without changing the primary workspace lifecycle.';
COMMENT ON FUNCTION recover_stale_agent_task_workspace_change_set_captures IS
    'Requeues only expired, exactly fenced CONTEXT_CAPTURE tasks for deterministic recovery.';
COMMENT ON FUNCTION complete_agent_task_workspace_change_set_capture_step IS
    'Completes a fenced CONTEXT_CAPTURE and atomically creates CONTEXT evidence without a workspace completion outbox.';
