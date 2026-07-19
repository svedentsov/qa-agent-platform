-- Server-owned J4 charter and allowed environment.  Both context claims use
-- immutable artifacts plus independent execution/evidence receipts.

CREATE TABLE IF NOT EXISTS agent_j4_exploration_context_captures
(
    capture_id              UUID PRIMARY KEY,
    workspace_id            UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id                UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id                  UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    charter_step_id         UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    charter_task_id         UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    charter_artifact_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    charter_receipt_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    charter_evidence_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    environment_step_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    environment_task_id     UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    environment_artifact_id UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    environment_receipt_id  UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    environment_evidence_id UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    objective               TEXT                     NOT NULL,
    start_uri               VARCHAR(2048)            NOT NULL,
    allowed_origin          VARCHAR(512)             NOT NULL,
    expected_checks         JSONB                    NOT NULL,
    stop_conditions         JSONB                    NOT NULL,
    timebox_minutes         INTEGER                  NOT NULL,
    allowed_actions         JSONB                    NOT NULL,
    environment_label       VARCHAR(160)             NOT NULL,
    policy_version          VARCHAR(80)              NOT NULL,
    requested_by            VARCHAR(160)             NOT NULL,
    idempotency_key         VARCHAR(160)             NOT NULL,
    request_hash            CHAR(64)                 NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j4_context_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_j4_context_hash CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_j4_context_timebox CHECK (timebox_minutes BETWEEN 1 AND 240),
    CONSTRAINT chk_agent_j4_context_arrays CHECK (
        jsonb_typeof(expected_checks) = 'array' AND jsonb_array_length(expected_checks) BETWEEN 1 AND 20
        AND jsonb_typeof(stop_conditions) = 'array' AND jsonb_array_length(stop_conditions) BETWEEN 1 AND 20
        AND jsonb_typeof(allowed_actions) = 'array' AND jsonb_array_length(allowed_actions) BETWEEN 1 AND 16
    ),
    CONSTRAINT chk_agent_j4_context_text CHECK (
        NULLIF(BTRIM(objective), '') IS NOT NULL
        AND NULLIF(BTRIM(start_uri), '') IS NOT NULL
        AND NULLIF(BTRIM(allowed_origin), '') IS NOT NULL
        AND NULLIF(BTRIM(environment_label), '') IS NOT NULL
        AND NULLIF(BTRIM(policy_version), '') IS NOT NULL
        AND NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_agent_j4_context_time CHECK (completed_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_j4_context_scope
    ON agent_j4_exploration_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC
    );

DROP TRIGGER IF EXISTS trg_agent_j4_context_append_only
    ON agent_j4_exploration_context_captures;
CREATE TRIGGER trg_agent_j4_context_append_only
    BEFORE UPDATE OR DELETE ON agent_j4_exploration_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION create_agent_j4_exploration_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_charter_step_id UUID,
    p_charter_task_id UUID,
    p_charter_artifact_id UUID,
    p_charter_receipt_id UUID,
    p_charter_evidence_id UUID,
    p_environment_step_id UUID,
    p_environment_task_id UUID,
    p_environment_artifact_id UUID,
    p_environment_receipt_id UUID,
    p_environment_evidence_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_objective TEXT,
    p_start_uri VARCHAR,
    p_allowed_origin VARCHAR,
    p_expected_checks JSONB,
    p_stop_conditions JSONB,
    p_timebox_minutes INTEGER,
    p_allowed_actions JSONB,
    p_environment_label VARCHAR,
    p_policy_version VARCHAR,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing agent_j4_exploration_context_captures%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_expires_at TIMESTAMP WITH TIME ZONE;
    v_input_json TEXT;
    v_input_hash CHAR(64);
    v_request_hash CHAR(64);
    v_access_policy_hash CHAR(64);
    v_environment_digest CHAR(64);
    v_charter_payload TEXT;
    v_environment_payload TEXT;
    v_charter_hash CHAR(64);
    v_environment_hash CHAR(64);
    v_charter_size BIGINT;
    v_environment_size BIGINT;
    v_route_json TEXT;
    v_route_hash CHAR(64);
    v_profile_json TEXT;
    v_profile_hash CHAR(64);
    v_plan_json TEXT;
    v_plan_hash CHAR(64);
    v_definition_hash CHAR(64);
    v_charter_artifacts TEXT;
    v_environment_artifacts TEXT;
    v_charter_receipt_json TEXT;
    v_environment_receipt_json TEXT;
    v_charter_receipt_digest CHAR(64);
    v_environment_receipt_digest CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL
       OR p_charter_step_id IS NULL OR p_charter_task_id IS NULL
       OR p_charter_artifact_id IS NULL OR p_charter_receipt_id IS NULL
       OR p_charter_evidence_id IS NULL OR p_environment_step_id IS NULL
       OR p_environment_task_id IS NULL OR p_environment_artifact_id IS NULL
       OR p_environment_receipt_id IS NULL OR p_environment_evidence_id IS NULL
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_objective), '') IS NULL OR LENGTH(p_objective) > 2000
       OR NULLIF(BTRIM(p_start_uri), '') IS NULL OR LENGTH(p_start_uri) > 2048
       OR NULLIF(BTRIM(p_allowed_origin), '') IS NULL OR LENGTH(p_allowed_origin) > 512
       OR p_timebox_minutes NOT BETWEEN 1 AND 240
       OR jsonb_typeof(p_expected_checks) <> 'array'
       OR jsonb_array_length(p_expected_checks) NOT BETWEEN 1 AND 20
       OR jsonb_typeof(p_stop_conditions) <> 'array'
       OR jsonb_array_length(p_stop_conditions) NOT BETWEEN 1 AND 20
       OR jsonb_typeof(p_allowed_actions) <> 'array'
       OR jsonb_array_length(p_allowed_actions) NOT BETWEEN 1 AND 16
       OR NULLIF(BTRIM(p_environment_label), '') IS NULL OR LENGTH(p_environment_label) > 160
       OR NULLIF(BTRIM(p_policy_version), '') IS NULL OR LENGTH(p_policy_version) > 80
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(p_requested_by) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(p_idempotency_key) > 160 THEN
        RAISE EXCEPTION 'J4 context command is incomplete' USING ERRCODE = '22023';
    END IF;
    IF p_start_uri !~ '^https?://[^[:space:]#?]+(/[^#?]*)?$'
       OR p_start_uri ~ '@' OR p_allowed_origin !~ '^https?://[^[:space:]#?/]+(:[0-9]+)?$'
       OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(p_expected_checks) item
                  WHERE NULLIF(BTRIM(item), '') IS NULL OR LENGTH(item) > 1000)
       OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(p_stop_conditions) item
                  WHERE NULLIF(BTRIM(item), '') IS NULL OR LENGTH(item) > 1000)
       OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(p_allowed_actions) item
                  WHERE item NOT IN ('READ_PAGE', 'ACCESSIBILITY_SCAN', 'TAKE_SCREENSHOT',
                                     'CAPTURE_HAR', 'READ_CONSOLE')) THEN
        RAISE EXCEPTION 'J4 context target or actions are unsafe' USING ERRCODE = '42501';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 394));
    SELECT capture.* INTO existing
    FROM agent_j4_exploration_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id OR existing.session_id <> p_session_id
           OR existing.objective <> BTRIM(p_objective)
           OR existing.start_uri <> BTRIM(p_start_uri)
           OR existing.allowed_origin <> BTRIM(p_allowed_origin)
           OR existing.expected_checks IS DISTINCT FROM p_expected_checks
           OR existing.stop_conditions IS DISTINCT FROM p_stop_conditions
           OR existing.timebox_minutes <> p_timebox_minutes
           OR existing.allowed_actions IS DISTINCT FROM p_allowed_actions
           OR existing.environment_label <> BTRIM(p_environment_label)
           OR existing.policy_version <> BTRIM(p_policy_version)
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J4 context idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.capture_id;
        RETURN;
    END IF;

    SELECT workspace.* INTO workspace_record
    FROM agent_task_workspaces workspace WHERE workspace.id = p_workspace_id FOR SHARE;
    SELECT board.* INTO board_record
    FROM agent_runtime_task_boards board WHERE board.id = workspace_record.task_board_id FOR SHARE;
    IF workspace_record.id IS NULL OR board_record.id IS NULL
       OR workspace_record.status <> 'READY'
       OR board_record.tenant_id IS DISTINCT FROM BTRIM(p_tenant_id)
       OR board_record.project_id IS DISTINCT FROM p_project_id
       OR board_record.session_id IS DISTINCT FROM p_session_id
       OR board_record.workspace_id IS DISTINCT FROM p_workspace_id::TEXT THEN
        RAISE EXCEPTION 'J4 context workspace scope is unavailable' USING ERRCODE = '42501';
    END IF;

    v_expires_at := database_now + INTERVAL '6 hours';
    v_access_policy_hash := encode(digest(convert_to(concat_ws('|',
        'j4-access-policy-v1', BTRIM(p_allowed_origin), p_allowed_actions::TEXT,
        BTRIM(p_policy_version)), 'UTF8'), 'sha256'), 'hex');
    v_environment_digest := encode(digest(convert_to(concat_ws('|',
        'j4-environment-receipt-v1', p_workspace_id::TEXT, p_project_id::TEXT,
        BTRIM(p_allowed_origin), v_access_policy_hash, database_now::TEXT,
        v_expires_at::TEXT), 'UTF8'), 'sha256'), 'hex');
    v_charter_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-exploration-charter-v1',
        'objective', BTRIM(p_objective), 'startUrl', BTRIM(p_start_uri),
        'allowedOrigin', BTRIM(p_allowed_origin),
        'expectedChecks', p_expected_checks, 'stopConditions', p_stop_conditions,
        'timeboxMinutes', p_timebox_minutes, 'allowedActions', p_allowed_actions,
        'environmentLabel', BTRIM(p_environment_label),
        'policyVersion', BTRIM(p_policy_version), 'capturedAt', database_now)::TEXT;
    v_environment_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-allowed-environment-v1',
        'environmentId', 'j4-local-read-only',
        'environmentClass', 'LOCAL_READ_ONLY', 'projectId', p_project_id,
        'allowedDataClasses', jsonb_build_array('NONE'),
        'accessPolicyHash', v_access_policy_hash, 'validFrom', database_now,
        'expiresAt', v_expires_at, 'receiptDigest', v_environment_digest)::TEXT;
    v_charter_hash := encode(digest(convert_to(v_charter_payload, 'UTF8'), 'sha256'), 'hex');
    v_environment_hash := encode(digest(convert_to(v_environment_payload, 'UTF8'), 'sha256'), 'hex');
    v_charter_size := octet_length(convert_to(v_charter_payload, 'UTF8'));
    v_environment_size := octet_length(convert_to(v_environment_payload, 'UTF8'));
    v_input_json := jsonb_build_object(
        'captureId', p_capture_id, 'charterHash', v_charter_hash,
        'environmentHash', v_environment_hash,
        'scope', jsonb_build_object('tenantId', BTRIM(p_tenant_id),
            'projectId', p_project_id, 'sessionId', p_session_id,
            'workspaceId', p_workspace_id))::TEXT;
    v_input_hash := encode(digest(convert_to(v_input_json, 'UTF8'), 'sha256'), 'hex');
    v_request_hash := encode(digest(convert_to(concat_ws('|',
        'j4-context-request-v1', p_workspace_id::TEXT, v_charter_hash,
        v_environment_hash, BTRIM(p_requested_by), BTRIM(p_idempotency_key)),
        'UTF8'), 'sha256'), 'hex');
    v_route_json := jsonb_build_object(
        'schemaVersion', 'j4-context-route-v1', 'captureId', p_capture_id,
        'workspaceId', p_workspace_id, 'kind', 'CONTEXT_CAPTURE')::TEXT;
    v_route_hash := encode(digest(convert_to(v_route_json, 'UTF8'), 'sha256'), 'hex');
    v_profile_json := jsonb_build_object(
        'schemaVersion', 'j4-context-profile-v1', 'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.exploration.capture')::TEXT;
    v_profile_hash := encode(digest(convert_to(v_profile_json, 'UTF8'), 'sha256'), 'hex');
    v_plan_json := jsonb_build_object(
        'schemaVersion', 'j4-context-plan-v1', 'captureId', p_capture_id,
        'charterStepId', p_charter_step_id, 'environmentStepId', p_environment_step_id,
        'inputHash', v_input_hash)::TEXT;
    v_plan_hash := encode(digest(convert_to(v_plan_json, 'UTF8'), 'sha256'), 'hex');
    v_definition_hash := encode(digest(convert_to(
        'qa.context.exploration.capture@1', 'UTF8'), 'sha256'), 'hex');

    v_charter_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_charter_artifact_id, 'artifactType', 'qa.context.exploration-charter',
        'contentHash', v_charter_hash, 'size', v_charter_size,
        'verificationId', 'postgres-j4-charter-v1'))::TEXT;
    v_environment_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_environment_artifact_id, 'artifactType', 'qa.context.allowed-environment',
        'contentHash', v_environment_hash, 'size', v_environment_size,
        'verificationId', 'postgres-j4-environment-v1'))::TEXT;
    v_charter_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_charter_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_charter_step_id, 'taskId', p_charter_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j4-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.exploration-charter.capture', 'capabilityVersion', '1',
        'inputHash', v_input_hash, 'outputHash', v_charter_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', v_charter_artifacts::JSONB,
        'verifierId', 'postgres-j4-context-verifier-v1',
        'verificationEvidenceHash', v_charter_hash, 'verifiedAt', database_now)::TEXT;
    v_environment_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_environment_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_environment_step_id, 'taskId', p_environment_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j4-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.allowed-environment.capture', 'capabilityVersion', '1',
        'inputHash', v_input_hash, 'outputHash', v_environment_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', v_environment_artifacts::JSONB,
        'verifierId', 'postgres-j4-context-verifier-v1',
        'verificationEvidenceHash', v_environment_hash, 'verifiedAt', database_now)::TEXT;
    v_charter_receipt_digest := encode(digest(convert_to(v_charter_receipt_json, 'UTF8'), 'sha256'), 'hex');
    v_environment_receipt_digest := encode(digest(convert_to(v_environment_receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.exploration.capture', 1, v_definition_hash, v_route_hash, v_route_json,
        'DETERMINISTIC', 'j4-context-v1', v_profile_hash, v_profile_json,
        'j4-context:' || v_request_hash, v_plan_hash, v_plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES
        (p_charter_step_id, p_run_id, 'J4_CHARTER_CONTEXT', p_charter_task_id,
         'qa.context.exploration-charter.capture', '1', 'TOOL_AGENT',
         'postgres-j4-context', 'TASK_WORKER', v_input_json, v_input_hash,
         'j4-context:' || p_capture_id::TEXT || ':charter', database_now),
        (p_environment_step_id, p_run_id, 'J4_ENVIRONMENT_CONTEXT', p_environment_task_id,
         'qa.context.allowed-environment.capture', '1', 'TOOL_AGENT',
         'postgres-j4-context', 'TASK_WORKER', v_input_json, v_input_hash,
         'j4-context:' || p_capture_id::TEXT || ':environment', database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES
        (p_charter_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j4-context',
         'TASK_WORKER', v_input_json, 0, 1,
         'j4-context:' || p_capture_id::TEXT || ':charter', database_now, database_now),
        (p_environment_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j4-context',
         'TASK_WORKER', v_input_json, 0, 1,
         'j4-context:' || p_capture_id::TEXT || ':environment', database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES
        (p_charter_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_charter_step_id, p_charter_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.exploration-charter', v_charter_hash,
         v_charter_size, v_charter_payload, database_now),
        (p_environment_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_environment_step_id, p_environment_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.allowed-environment', v_environment_hash,
         v_environment_size, v_environment_payload, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES
        (p_charter_receipt_id, p_run_id, p_charter_step_id, p_charter_task_id,
         board_record.id, 'postgres-j4-context', 1,
         'qa.context.exploration-charter.capture', '1', v_input_hash, v_charter_hash,
         'SUCCEEDED', 0, v_charter_artifacts, 'postgres-j4-context-verifier-v1',
         v_charter_hash, database_now, v_charter_receipt_digest,
         v_charter_receipt_json, database_now),
        (p_environment_receipt_id, p_run_id, p_environment_step_id, p_environment_task_id,
         board_record.id, 'postgres-j4-context', 1,
         'qa.context.allowed-environment.capture', '1', v_input_hash, v_environment_hash,
         'SUCCEEDED', 0, v_environment_artifacts, 'postgres-j4-context-verifier-v1',
         v_environment_hash, database_now, v_environment_receipt_digest,
         v_environment_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES
        (p_charter_evidence_id, p_workspace_id, p_run_id, p_charter_step_id,
         p_charter_task_id, 'postgres-j4-context', 1, p_charter_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', v_charter_hash,
         v_charter_receipt_digest, database_now, database_now,
         'j4-charter-evidence:' || p_capture_id::TEXT, database_now),
        (p_environment_evidence_id, p_workspace_id, p_run_id, p_environment_step_id,
         p_environment_task_id, 'postgres-j4-context', 1, p_environment_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', v_environment_hash,
         v_environment_receipt_digest, database_now, database_now,
         'j4-environment-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j4_exploration_context_captures(
        capture_id, workspace_id, board_id, run_id,
        charter_step_id, charter_task_id, charter_artifact_id,
        charter_receipt_id, charter_evidence_id,
        environment_step_id, environment_task_id, environment_artifact_id,
        environment_receipt_id, environment_evidence_id,
        tenant_id, project_id, session_id, objective, start_uri, allowed_origin,
        expected_checks, stop_conditions, timebox_minutes, allowed_actions,
        environment_label, policy_version, requested_by, idempotency_key,
        request_hash, created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id,
        p_charter_step_id, p_charter_task_id, p_charter_artifact_id,
        p_charter_receipt_id, p_charter_evidence_id,
        p_environment_step_id, p_environment_task_id, p_environment_artifact_id,
        p_environment_receipt_id, p_environment_evidence_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_objective),
        BTRIM(p_start_uri), BTRIM(p_allowed_origin), p_expected_checks,
        p_stop_conditions, p_timebox_minutes, p_allowed_actions,
        BTRIM(p_environment_label), BTRIM(p_policy_version), BTRIM(p_requested_by),
        BTRIM(p_idempotency_key), v_request_hash, database_now, database_now);

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J4_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_charter_step_id, 'J4_CHARTER_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_charter_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_environment_step_id, 'J4_ENVIRONMENT_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_environment_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J4_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

REVOKE ALL ON FUNCTION create_agent_j4_exploration_context_capture(
    UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID,
    UUID, VARCHAR, UUID, UUID, TEXT, VARCHAR, VARCHAR, JSONB, JSONB, INTEGER,
    JSONB, VARCHAR, VARCHAR, VARCHAR, VARCHAR
) FROM PUBLIC;

COMMENT ON TABLE agent_j4_exploration_context_captures IS
    'Неизменяемые серверные хартии J4 и точные границы разрешённой среды.';
