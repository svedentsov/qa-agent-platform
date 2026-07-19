-- Серверный вход J1. Пользователь выбирает утверждённое требование или вводит
-- понятные поля вручную. Все идентификаторы выполнения, хэши, артефакт,
-- квитанция и подтверждение создаются одной транзакцией PostgreSQL.

CREATE TABLE IF NOT EXISTS agent_j1_requirement_context_captures
(
    capture_id            UUID PRIMARY KEY,
    workspace_id          UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id              UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id                UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id               UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id               UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    artifact_id           UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    receipt_id            UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    evidence_id           UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id             VARCHAR(120)             NOT NULL,
    project_id            UUID                     NOT NULL,
    session_id            UUID                     NOT NULL,
    source_kind           VARCHAR(40)              NOT NULL,
    source_requirement_id UUID REFERENCES requirements(id) ON DELETE RESTRICT,
    requirement_id        UUID                     NOT NULL,
    requested_by          VARCHAR(160)             NOT NULL,
    idempotency_key       VARCHAR(160)             NOT NULL,
    request_hash          CHAR(64)                 NOT NULL,
    artifact_hash         CHAR(64)                 NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j1_requirement_capture_request
        UNIQUE (workspace_id, requested_by, idempotency_key),
    CONSTRAINT chk_agent_j1_requirement_capture_source CHECK (
        (source_kind = 'APPROVED_REQUIREMENT'
            AND source_requirement_id IS NOT NULL
            AND source_requirement_id = requirement_id)
        OR
        (source_kind = 'MANUAL_INPUT' AND source_requirement_id IS NULL)
    ),
    CONSTRAINT chk_agent_j1_requirement_capture_actor CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND LENGTH(BTRIM(requested_by)) <= 160
    ),
    CONSTRAINT chk_agent_j1_requirement_capture_key CHECK (
        idempotency_key ~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
    ),
    CONSTRAINT chk_agent_j1_requirement_capture_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$'
        AND artifact_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_j1_requirement_capture_time CHECK (completed_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_j1_requirement_capture_scope
    ON agent_j1_requirement_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC
    );

DROP TRIGGER IF EXISTS trg_agent_j1_requirement_capture_append_only
    ON agent_j1_requirement_context_captures;
CREATE TRIGGER trg_agent_j1_requirement_capture_append_only
    BEFORE UPDATE OR DELETE ON agent_j1_requirement_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION create_agent_j1_requirement_context_capture(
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
    p_source_kind VARCHAR,
    p_source_requirement_id UUID,
    p_requirement_payload_json TEXT,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    source_requirement requirements%ROWTYPE;
    existing agent_j1_requirement_context_captures%ROWTYPE;
    payload JSONB;
    requirement JSONB;
    approved_metadata JSONB;
    expected_sources JSONB;
    v_requirement_id UUID;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    artifact_hash CHAR(64);
    artifact_size BIGINT;
    request_hash CHAR(64);
    input_json TEXT;
    route_json TEXT;
    route_hash CHAR(64);
    profile_json TEXT;
    profile_hash CHAR(64);
    plan_json TEXT;
    plan_hash CHAR(64);
    definition_hash CHAR(64);
    artifacts_json TEXT;
    receipt_json TEXT;
    receipt_digest CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL OR p_step_id IS NULL
       OR p_task_id IS NULL OR p_artifact_id IS NULL OR p_receipt_id IS NULL
       OR p_evidence_id IS NULL
       OR (SELECT COUNT(DISTINCT generated_id)
           FROM unnest(ARRAY[
               p_capture_id, p_run_id, p_step_id, p_task_id,
               p_artifact_id, p_receipt_id, p_evidence_id
           ]) generated(generated_id)) <> 7
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR p_source_kind IS NULL
       OR p_source_kind NOT IN ('APPROVED_REQUIREMENT', 'MANUAL_INPUT')
       OR (p_source_kind = 'APPROVED_REQUIREMENT') IS DISTINCT FROM
          (p_source_requirement_id IS NOT NULL)
       OR p_requirement_payload_json IS NULL
       OR octet_length(convert_to(p_requirement_payload_json, 'UTF8')) > 1048576
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL
       OR LENGTH(BTRIM(p_requested_by)) > 160
       OR p_idempotency_key IS NULL
       OR BTRIM(p_idempotency_key) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$' THEN
        RAISE EXCEPTION 'J1 requirement context command is incomplete'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        payload := p_requirement_payload_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 requirement context payload is not JSON'
            USING ERRCODE = '22023';
    END;

    IF jsonb_typeof(payload) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(payload)) <> 2
       OR NOT (payload ?& ARRAY['schemaVersion', 'requirement'])
       OR payload->>'schemaVersion' <> 'qa-context-requirement-snapshot-v1'
       OR jsonb_typeof(payload->'requirement') <> 'object' THEN
        RAISE EXCEPTION 'J1 requirement context payload has an unsupported shape'
            USING ERRCODE = '22023';
    END IF;
    requirement := payload->'requirement';

    IF (SELECT COUNT(*) FROM jsonb_object_keys(requirement)) <> 7
       OR NOT (requirement ?& ARRAY[
            'requirementId', 'title', 'statement', 'acceptanceCriteria',
            'businessRules', 'openQuestions', 'sourceReferences'])
       OR (requirement->>'requirementId') !~
          '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
       OR requirement->>'requirementId' = '00000000-0000-0000-0000-000000000000'
       OR NULLIF(BTRIM(requirement->>'title'), '') IS NULL
       OR LENGTH(requirement->>'title') > 500
       OR requirement->>'title' <> BTRIM(requirement->>'title')
       OR NULLIF(BTRIM(requirement->>'statement'), '') IS NULL
       OR LENGTH(requirement->>'statement') > 20000
       OR requirement->>'statement' <> BTRIM(requirement->>'statement')
       OR jsonb_typeof(requirement->'acceptanceCriteria') <> 'array'
       OR jsonb_array_length(requirement->'acceptanceCriteria') > 256
       OR jsonb_typeof(requirement->'businessRules') <> 'array'
       OR jsonb_array_length(requirement->'businessRules') > 256
       OR jsonb_typeof(requirement->'openQuestions') <> 'array'
       OR jsonb_array_length(requirement->'openQuestions') > 128
       OR jsonb_typeof(requirement->'sourceReferences') <> 'array'
       OR jsonb_array_length(requirement->'sourceReferences') > 256 THEN
        RAISE EXCEPTION 'J1 requirement context contains an invalid requirement'
            USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(requirement->'acceptanceCriteria')
             WITH ORDINALITY criterion(value, ordinal)
        WHERE jsonb_typeof(criterion.value) <> 'object'
           OR (SELECT COUNT(*) FROM jsonb_object_keys(criterion.value)) <> 3
           OR NOT (criterion.value ?& ARRAY['criterionId', 'statement', 'verifiable'])
           OR criterion.value->>'criterionId' !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,119}$'
           OR NULLIF(BTRIM(criterion.value->>'statement'), '') IS NULL
           OR LENGTH(criterion.value->>'statement') > 4000
           OR criterion.value->>'statement' <> BTRIM(criterion.value->>'statement')
           OR jsonb_typeof(criterion.value->'verifiable') <> 'boolean'
           OR (p_source_kind = 'MANUAL_INPUT'
               AND criterion.value->>'criterionId' <>
                   'AC-' || LPAD(criterion.ordinal::TEXT, 3, '0'))
    ) OR (
        SELECT COUNT(*) <> COUNT(DISTINCT criterion->>'criterionId')
        FROM jsonb_array_elements(requirement->'acceptanceCriteria') criterion
    ) THEN
        RAISE EXCEPTION 'J1 acceptance criteria are invalid or duplicated'
            USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM unnest(ARRAY['businessRules', 'openQuestions', 'sourceReferences']) field(name)
        CROSS JOIN LATERAL jsonb_array_elements(requirement->field.name) item(value)
        WHERE jsonb_typeof(item.value) <> 'string'
           OR NULLIF(BTRIM(item.value #>> '{}'), '') IS NULL
           OR item.value #>> '{}' <> BTRIM(item.value #>> '{}')
           OR LENGTH(item.value #>> '{}') >
              CASE WHEN field.name = 'sourceReferences' THEN 1000 ELSE 4000 END
    ) OR EXISTS (
        SELECT 1
        FROM unnest(ARRAY['businessRules', 'openQuestions', 'sourceReferences']) field(name)
        WHERE (SELECT COUNT(*) FROM jsonb_array_elements(requirement->field.name)) <>
              (SELECT COUNT(DISTINCT item.value #>> '{}')
               FROM jsonb_array_elements(requirement->field.name) item(value))
    ) THEN
        RAISE EXCEPTION 'J1 requirement lists are invalid or duplicated'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        v_requirement_id := (requirement->>'requirementId')::UUID;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'J1 requirement id is invalid' USING ERRCODE = '22023';
    END;

    artifact_hash := encode(digest(
        convert_to(p_requirement_payload_json, 'UTF8'), 'sha256'), 'hex');
    artifact_size := octet_length(convert_to(p_requirement_payload_json, 'UTF8'));
    request_hash := encode(digest(convert_to(jsonb_build_object(
        'schemaVersion', 'j1-requirement-context-request-v1',
        'workspaceId', p_workspace_id,
        'tenantId', BTRIM(p_tenant_id),
        'projectId', p_project_id,
        'sessionId', p_session_id,
        'sourceKind', p_source_kind,
        'sourceRequirementId', p_source_requirement_id,
        'requirementId', v_requirement_id,
        'artifactHash', artifact_hash,
        'requestedBy', BTRIM(p_requested_by),
        'idempotencyKey', BTRIM(p_idempotency_key))::TEXT, 'UTF8'), 'sha256'), 'hex');

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_requested_by) || ':' ||
        BTRIM(p_idempotency_key), 405));
    SELECT capture.* INTO existing
    FROM agent_j1_requirement_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.requested_by = BTRIM(p_requested_by)
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.session_id <> p_session_id
           OR existing.source_kind <> p_source_kind
           OR existing.source_requirement_id IS DISTINCT FROM p_source_requirement_id
           OR existing.requirement_id <> v_requirement_id
           OR existing.request_hash <> request_hash
           OR existing.artifact_hash <> artifact_hash THEN
            RAISE EXCEPTION 'J1 requirement context idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.capture_id, FALSE;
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
        RAISE EXCEPTION 'J1 requirement context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    IF p_source_kind = 'APPROVED_REQUIREMENT' THEN
        SELECT source.* INTO source_requirement
        FROM requirements source
        WHERE source.id = p_source_requirement_id
          AND source.project_id = p_project_id
          AND source.status IN ('APPROVED', 'ACTIVE')
          AND NULLIF(BTRIM(source.approved_by), '') IS NOT NULL
          AND source.approved_at IS NOT NULL
        FOR SHARE;
        IF source_requirement.id IS NULL THEN
            RAISE EXCEPTION 'J1 approved requirement is not available in this project'
                USING ERRCODE = '42501';
        END IF;

        BEGIN
            approved_metadata := source_requirement.metadata::JSONB;
        EXCEPTION WHEN OTHERS THEN
            RAISE EXCEPTION 'J1 approved requirement has no normalized acceptance metadata'
                USING ERRCODE = '42501';
        END;
        IF jsonb_typeof(approved_metadata) <> 'object'
           OR (SELECT COUNT(*) FROM jsonb_object_keys(approved_metadata)) <> 5
           OR NOT (approved_metadata ?& ARRAY[
                'schemaVersion', 'acceptanceCriteria', 'businessRules',
                'openQuestions', 'sourceReferences'])
           OR approved_metadata->>'schemaVersion' <>
              'j1-approved-requirement-metadata-v1'
           OR jsonb_typeof(approved_metadata->'acceptanceCriteria') <> 'array'
           OR jsonb_array_length(approved_metadata->'acceptanceCriteria') NOT BETWEEN 1 AND 256
           OR jsonb_typeof(approved_metadata->'businessRules') <> 'array'
           OR jsonb_array_length(approved_metadata->'businessRules') > 256
           OR jsonb_typeof(approved_metadata->'openQuestions') <> 'array'
           OR jsonb_array_length(approved_metadata->'openQuestions') > 128
           OR jsonb_typeof(approved_metadata->'sourceReferences') <> 'array'
           OR jsonb_array_length(approved_metadata->'sourceReferences') > 254 THEN
            RAISE EXCEPTION 'J1 approved requirement has no normalized acceptance metadata'
                USING ERRCODE = '42501';
        END IF;

        expected_sources := jsonb_build_array(
            'tms-requirement:' || source_requirement.id::TEXT);
        IF NULLIF(BTRIM(source_requirement.source_reference), '') IS NOT NULL
           AND BTRIM(source_requirement.source_reference) <>
               'tms-requirement:' || source_requirement.id::TEXT THEN
            expected_sources := expected_sources ||
                jsonb_build_array(BTRIM(source_requirement.source_reference));
        END IF;
        expected_sources := expected_sources || (approved_metadata->'sourceReferences');

        IF v_requirement_id <> source_requirement.id
           OR requirement->>'title' <> BTRIM(source_requirement.title)
           OR requirement->>'statement' <>
              COALESCE(NULLIF(BTRIM(source_requirement.description), ''),
                       BTRIM(source_requirement.title))
           OR requirement->'acceptanceCriteria' IS DISTINCT FROM
              (approved_metadata->'acceptanceCriteria')
           OR requirement->'businessRules' IS DISTINCT FROM
              (approved_metadata->'businessRules')
           OR requirement->'openQuestions' IS DISTINCT FROM
              (approved_metadata->'openQuestions')
           OR requirement->'sourceReferences' IS DISTINCT FROM expected_sources THEN
            RAISE EXCEPTION 'J1 approved requirement snapshot differs from its server source'
                USING ERRCODE = '42501';
        END IF;
    END IF;

    input_json := jsonb_build_object(
        'schemaVersion', 'j1-requirement-context-input-v1',
        'captureId', p_capture_id,
        'workspaceId', p_workspace_id,
        'sourceKind', p_source_kind,
        'sourceRequirementId', p_source_requirement_id,
        'requirementId', v_requirement_id,
        'artifactHash', artifact_hash,
        'requestHash', request_hash)::TEXT;
    route_json := jsonb_build_object(
        'schemaVersion', 'j1-requirement-context-route-v1',
        'captureId', p_capture_id,
        'workspaceId', p_workspace_id,
        'kind', 'CONTEXT_CAPTURE')::TEXT;
    route_hash := encode(digest(convert_to(route_json, 'UTF8'), 'sha256'), 'hex');
    profile_json := jsonb_build_object(
        'schemaVersion', 'j1-requirement-context-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.requirement-snapshot.capture')::TEXT;
    profile_hash := encode(digest(convert_to(profile_json, 'UTF8'), 'sha256'), 'hex');
    plan_json := jsonb_build_object(
        'schemaVersion', 'j1-requirement-context-plan-v1',
        'captureId', p_capture_id,
        'stepId', p_step_id,
        'requestHash', request_hash)::TEXT;
    plan_hash := encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex');
    definition_hash := encode(digest(convert_to(
        'qa.context.requirement-snapshot.capture@1', 'UTF8'), 'sha256'), 'hex');
    artifacts_json := jsonb_build_array(jsonb_build_object(
        'artifactId', p_artifact_id,
        'artifactType', 'qa.context.requirement-snapshot',
        'contentHash', artifact_hash,
        'size', artifact_size,
        'verificationId', 'postgres-j1-requirement-context-v1'))::TEXT;
    receipt_json := jsonb_build_object(
        'schemaVersion', '1.0',
        'receiptId', p_receipt_id,
        'workspaceId', p_workspace_id,
        'boardId', board_record.id,
        'runId', p_run_id,
        'stepId', p_step_id,
        'taskId', p_task_id,
        'tenantId', BTRIM(p_tenant_id),
        'projectId', p_project_id,
        'sessionId', p_session_id,
        'workerId', 'postgres-j1-requirement-context',
        'fencingToken', 1,
        'capabilityId', 'qa.context.requirement-snapshot.capture',
        'capabilityVersion', '1',
        'inputHash', request_hash,
        'outputHash', artifact_hash,
        'outcome', 'SUCCEEDED',
        'exitCode', 0,
        'artifacts', artifacts_json::JSONB,
        'verifierId', 'postgres-j1-requirement-context-verifier-v1',
        'verificationEvidenceHash', artifact_hash,
        'verifiedAt', database_now)::TEXT;
    receipt_digest := encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.requirement-snapshot.capture', 1, definition_hash,
        route_hash, route_json, 'DETERMINISTIC', 'j1-requirement-context-v1',
        profile_hash, profile_json, 'j1-requirement:' || request_hash,
        plan_hash, plan_json, BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_requested_by), NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES (
        p_step_id, p_run_id, 'J1_REQUIREMENT_SNAPSHOT_CONTEXT', p_task_id,
        'qa.context.requirement-snapshot.capture', '1', 'TOOL_AGENT',
        'postgres-j1-requirement-context', 'TASK_WORKER', input_json,
        request_hash, 'j1-requirement-context:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES (
        p_task_id, board_record.id, NULL, 'SUCCEEDED',
        'postgres-j1-requirement-context', 'TASK_WORKER', input_json, 0, 1,
        'j1-requirement-context:' || p_capture_id::TEXT, database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES (
        p_artifact_id, p_workspace_id, board_record.id, p_run_id, p_step_id, p_task_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id,
        'qa.context.requirement-snapshot', artifact_hash, artifact_size,
        p_requirement_payload_json, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES (
        p_receipt_id, p_run_id, p_step_id, p_task_id, board_record.id,
        'postgres-j1-requirement-context', 1,
        'qa.context.requirement-snapshot.capture', '1', request_hash,
        artifact_hash, 'SUCCEEDED', 0, artifacts_json,
        'postgres-j1-requirement-context-verifier-v1', artifact_hash,
        database_now, receipt_digest, receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES (
        p_evidence_id, p_workspace_id, p_run_id, p_step_id, p_task_id,
        'postgres-j1-requirement-context', 1, p_receipt_id,
        'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', artifact_hash,
        receipt_digest, database_now, database_now,
        'j1-requirement-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j1_requirement_context_captures(
        capture_id, workspace_id, board_id, run_id, step_id, task_id,
        artifact_id, receipt_id, evidence_id, tenant_id, project_id, session_id,
        source_kind, source_requirement_id, requirement_id, requested_by,
        idempotency_key, request_hash, artifact_hash, created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id, p_step_id, p_task_id,
        p_artifact_id, p_receipt_id, p_evidence_id, BTRIM(p_tenant_id),
        p_project_id, p_session_id, p_source_kind, p_source_requirement_id,
        v_requirement_id, BTRIM(p_requested_by), BTRIM(p_idempotency_key),
        request_hash, artifact_hash, database_now, database_now);

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J1_REQUIREMENT_CONTEXT_STARTED',
         'RUNNING', NULL, NULL,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_step_id, 'J1_REQUIREMENT_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_receipt_id,
         jsonb_build_object('captureId', p_capture_id,
                            'artifactId', p_artifact_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J1_REQUIREMENT_CONTEXT_COMPLETED',
         'SUCCEEDED', NULL, NULL,
         jsonb_build_object('captureId', p_capture_id,
                            'evidenceId', p_evidence_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id, TRUE;
END;
$$;

REVOKE ALL ON FUNCTION create_agent_j1_requirement_context_capture(
    UUID, UUID, UUID, UUID, UUID, UUID, UUID,
    UUID, VARCHAR, UUID, UUID, VARCHAR, UUID, TEXT, VARCHAR, VARCHAR
) FROM PUBLIC;

COMMENT ON TABLE agent_j1_requirement_context_captures IS
    'Неизменяемая серверная привязка пользовательского входа J1 к точному артефакту и квитанции.';
