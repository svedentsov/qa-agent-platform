-- Atomic, append-only capture of the three J6 contexts consumed by J8.
-- The request contains metadata only. PostgreSQL owns all hashes, timestamps,
-- receipts, evidence links and safe policy/environment values.

CREATE TABLE IF NOT EXISTS agent_j6_test_data_context_captures
(
    capture_id              UUID PRIMARY KEY,
    workspace_id            UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id                UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id                  UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    schema_step_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    schema_task_id          UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    schema_artifact_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    schema_receipt_id       UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    schema_evidence_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    policy_step_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    policy_task_id          UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    policy_artifact_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    policy_receipt_id       UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    policy_evidence_id      UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    environment_step_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    environment_task_id     UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    environment_artifact_id UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    environment_receipt_id  UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    environment_evidence_id UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    purpose                 TEXT                     NOT NULL,
    strategy                VARCHAR(32)              NOT NULL,
    requested_rows          INTEGER                  NOT NULL,
    retention_seconds       BIGINT                   NOT NULL,
    field_definitions       JSONB                    NOT NULL,
    test_id                 VARCHAR(200)             NOT NULL,
    environment_id          VARCHAR(160)             NOT NULL,
    environment_label       VARCHAR(200)             NOT NULL,
    requested_by            VARCHAR(160)             NOT NULL,
    idempotency_key         VARCHAR(160)             NOT NULL,
    request_hash            CHAR(64)                 NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j6_context_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_j6_context_strategy CHECK (strategy = 'SYNTHETIC'),
    CONSTRAINT chk_agent_j6_context_limits CHECK (
        requested_rows BETWEEN 1 AND 10000
        AND retention_seconds BETWEEN 3600 AND 2592000
    ),
    CONSTRAINT chk_agent_j6_context_fields CHECK (
        jsonb_typeof(field_definitions) = 'array'
        AND jsonb_array_length(field_definitions) BETWEEN 1 AND 64
    ),
    CONSTRAINT chk_agent_j6_context_hash CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_j6_context_time CHECK (completed_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_j6_context_scope
    ON agent_j6_test_data_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC
    );

DROP TRIGGER IF EXISTS trg_agent_j6_context_append_only
    ON agent_j6_test_data_context_captures;
CREATE TRIGGER trg_agent_j6_context_append_only
    BEFORE UPDATE OR DELETE ON agent_j6_test_data_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION create_agent_j6_test_data_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_schema_step_id UUID,
    p_schema_task_id UUID,
    p_schema_artifact_id UUID,
    p_schema_receipt_id UUID,
    p_schema_evidence_id UUID,
    p_policy_step_id UUID,
    p_policy_task_id UUID,
    p_policy_artifact_id UUID,
    p_policy_receipt_id UUID,
    p_policy_evidence_id UUID,
    p_environment_step_id UUID,
    p_environment_task_id UUID,
    p_environment_artifact_id UUID,
    p_environment_receipt_id UUID,
    p_environment_evidence_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_purpose TEXT,
    p_strategy VARCHAR,
    p_requested_rows INTEGER,
    p_retention_seconds BIGINT,
    p_fields JSONB,
    p_test_id VARCHAR,
    p_environment_id VARCHAR,
    p_environment_label VARCHAR,
    p_maximum_rows INTEGER,
    p_maximum_retention_seconds BIGINT,
    p_policy_validity_seconds BIGINT,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing agent_j6_test_data_context_captures%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    policy_expires_at TIMESTAMP WITH TIME ZONE;
    environment_expires_at TIMESTAMP WITH TIME ZONE;
    normalized_fields JSONB;
    sensitivity VARCHAR(32);
    constraints_hash CHAR(64);
    source_snapshot_hash CHAR(64);
    schema_hash CHAR(64);
    deterministic_seed VARCHAR(80);
    bindings JSONB;
    policy_hash CHAR(64);
    policy_receipt_digest CHAR(64);
    access_policy_hash CHAR(64);
    environment_receipt_digest CHAR(64);
    schema_payload TEXT;
    policy_payload TEXT;
    environment_payload TEXT;
    schema_artifact_hash CHAR(64);
    policy_artifact_hash CHAR(64);
    environment_artifact_hash CHAR(64);
    schema_size BIGINT;
    policy_size BIGINT;
    environment_size BIGINT;
    input_json TEXT;
    input_hash CHAR(64);
    request_hash CHAR(64);
    route_json TEXT;
    route_hash CHAR(64);
    profile_json TEXT;
    profile_hash CHAR(64);
    plan_json TEXT;
    plan_hash CHAR(64);
    definition_hash CHAR(64);
    schema_artifacts TEXT;
    policy_artifacts TEXT;
    environment_artifacts TEXT;
    schema_receipt_json TEXT;
    policy_receipt_json TEXT;
    environment_receipt_json TEXT;
    schema_receipt_digest CHAR(64);
    policy_execution_receipt_digest CHAR(64);
    environment_execution_receipt_digest CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL
       OR p_schema_step_id IS NULL OR p_schema_task_id IS NULL
       OR p_schema_artifact_id IS NULL OR p_schema_receipt_id IS NULL
       OR p_schema_evidence_id IS NULL
       OR p_policy_step_id IS NULL OR p_policy_task_id IS NULL
       OR p_policy_artifact_id IS NULL OR p_policy_receipt_id IS NULL
       OR p_policy_evidence_id IS NULL
       OR p_environment_step_id IS NULL OR p_environment_task_id IS NULL
       OR p_environment_artifact_id IS NULL OR p_environment_receipt_id IS NULL
       OR p_environment_evidence_id IS NULL
       OR (SELECT COUNT(DISTINCT generated_id)
           FROM unnest(ARRAY[
               p_capture_id, p_run_id,
               p_schema_step_id, p_schema_task_id, p_schema_artifact_id,
               p_schema_receipt_id, p_schema_evidence_id,
               p_policy_step_id, p_policy_task_id, p_policy_artifact_id,
               p_policy_receipt_id, p_policy_evidence_id,
               p_environment_step_id, p_environment_task_id, p_environment_artifact_id,
               p_environment_receipt_id, p_environment_evidence_id
           ]) generated(generated_id)) <> 17
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_purpose), '') IS NULL OR LENGTH(p_purpose) > 2000
       OR p_strategy IS DISTINCT FROM 'SYNTHETIC'
       OR p_requested_rows IS NULL OR p_retention_seconds IS NULL
       OR p_maximum_rows IS NULL OR p_maximum_retention_seconds IS NULL
       OR p_policy_validity_seconds IS NULL OR p_fields IS NULL
       OR p_requested_rows NOT BETWEEN 1 AND p_maximum_rows
       OR p_maximum_rows NOT BETWEEN 1 AND 10000
       OR p_retention_seconds NOT BETWEEN 3600 AND p_maximum_retention_seconds
       OR p_maximum_retention_seconds NOT BETWEEN 3600 AND 2592000
       OR p_policy_validity_seconds NOT BETWEEN 300 AND 86400
       OR jsonb_typeof(p_fields) <> 'array'
       OR jsonb_array_length(p_fields) NOT BETWEEN 1 AND 64
       OR NULLIF(BTRIM(p_test_id), '') IS NULL OR LENGTH(BTRIM(p_test_id)) > 200
       OR NULLIF(BTRIM(p_environment_id), '') IS NULL OR LENGTH(BTRIM(p_environment_id)) > 160
       OR NULLIF(BTRIM(p_environment_label), '') IS NULL OR LENGTH(BTRIM(p_environment_label)) > 200
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J6 context command is incomplete' USING ERRCODE = '22023';
    END IF;

    IF LOWER(p_purpose) LIKE '%jdbc:%'
       OR LOWER(p_purpose) LIKE '%http://%'
       OR LOWER(p_purpose) LIKE '%https://%'
       OR LOWER(p_purpose) LIKE '%password=%'
       OR LOWER(p_purpose) LIKE '%secret=%'
       OR LOWER(p_purpose) LIKE '%select %'
       OR LOWER(p_purpose) LIKE '%insert %'
       OR LOWER(p_purpose) LIKE '%update %'
       OR LOWER(p_purpose) LIKE '%delete %'
       OR LOWER(p_purpose) ~ '(select|insert|update|delete)[[:space:]]'
       OR LOWER(p_purpose) ~ '(password|secret|token|api[_-]?key)[[:space:]]*[:=]'
       OR BTRIM(p_test_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}$'
       OR BTRIM(p_environment_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
       OR BTRIM(p_idempotency_key) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$'
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(p_fields) field
            WHERE CASE
                WHEN jsonb_typeof(field) <> 'object' THEN TRUE
                ELSE (SELECT COUNT(*) FROM jsonb_object_keys(field)) <> 4
                    OR NOT (field ?& ARRAY['name', 'type', 'required', 'sensitive'])
                    OR (field->>'name') !~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                    OR (field->>'type') NOT IN (
                        'STRING', 'INTEGER', 'DECIMAL', 'BOOLEAN',
                        'DATE', 'TIMESTAMP', 'UUID')
                    OR jsonb_typeof(field->'required') <> 'boolean'
                    OR jsonb_typeof(field->'sensitive') <> 'boolean'
                END
       )
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(p_fields) field
            GROUP BY field->>'name' HAVING COUNT(*) > 1
       ) THEN
        RAISE EXCEPTION 'J6 context contains forbidden or invalid metadata'
            USING ERRCODE = '42501';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 399));
    SELECT capture.* INTO existing
    FROM agent_j6_test_data_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.session_id <> p_session_id
           OR existing.purpose <> BTRIM(p_purpose)
           OR existing.strategy <> p_strategy
           OR existing.requested_rows <> p_requested_rows
           OR existing.retention_seconds <> p_retention_seconds
           OR existing.field_definitions IS DISTINCT FROM p_fields
           OR existing.test_id <> BTRIM(p_test_id)
           OR existing.environment_id <> BTRIM(p_environment_id)
           OR existing.environment_label <> BTRIM(p_environment_label)
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J6 context idempotency key is bound to different input'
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
        RAISE EXCEPTION 'J6 context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    SELECT jsonb_agg(jsonb_build_object(
               'name', field->>'name',
               'type', field->>'type',
               'required', (field->>'required')::BOOLEAN,
               'sensitive', (field->>'sensitive')::BOOLEAN,
               'maxLength', CASE WHEN field->>'type' = 'STRING' THEN 255 ELSE 0 END
           ) ORDER BY ordinal)
    INTO normalized_fields
    FROM jsonb_array_elements(p_fields) WITH ORDINALITY item(field, ordinal);

    sensitivity := CASE WHEN EXISTS (
        SELECT 1 FROM jsonb_array_elements(p_fields) field
        WHERE (field->>'sensitive')::BOOLEAN
    ) THEN 'PERSONAL' ELSE 'INTERNAL' END;

    policy_expires_at := database_now + make_interval(secs => p_policy_validity_seconds::INTEGER);
    environment_expires_at := policy_expires_at;
    constraints_hash := encode(digest(convert_to(
        jsonb_build_object(
            'schemaVersion', 'j6-generated-constraints-v1',
            'fields', normalized_fields,
            'maximumRows', p_maximum_rows,
            'maximumRetentionSeconds', p_maximum_retention_seconds
        )::TEXT, 'UTF8'), 'sha256'), 'hex');
    source_snapshot_hash := encode(digest(convert_to(
        concat_ws('|', 'j6-synthetic-source-v1', 'postgres-local-generator-v1'),
        'UTF8'), 'sha256'), 'hex');
    schema_hash := encode(digest(convert_to(
        concat_ws('|', 'j6-schema-v1', p_capture_id::TEXT,
            normalized_fields::TEXT, constraints_hash), 'UTF8'), 'sha256'), 'hex');
    deterministic_seed := 'j6-' || encode(digest(convert_to(
        concat_ws('|', 'j6-deterministic-seed-v1', p_workspace_id::TEXT,
            p_project_id::TEXT, BTRIM(p_test_id), schema_hash,
            p_requested_rows::TEXT), 'UTF8'), 'sha256'), 'hex');
    bindings := jsonb_build_array(jsonb_build_object(
        'testId', BTRIM(p_test_id),
        'environmentId', BTRIM(p_environment_id),
        'dataAlias', 'prepared-data',
        'requiredSchemaHash', schema_hash));

    policy_hash := encode(digest(convert_to(
        jsonb_build_object(
            'schemaVersion', 'j6-local-synthetic-policy-v1',
            'allowedStrategies', jsonb_build_array('SYNTHETIC'),
            'allowedSources', jsonb_build_array('GENERATED'),
            'allowedSensitivities', jsonb_build_array('INTERNAL', 'PERSONAL'),
            'allowedStorageClasses', jsonb_build_array('ENCRYPTED_TEST'),
            'maxRows', p_maximum_rows,
            'maxRetentionSeconds', p_maximum_retention_seconds,
            'minimumQualityScore', 1.0,
            'allowProductionRead', FALSE,
            'allowSourceMutation', FALSE
        )::TEXT, 'UTF8'), 'sha256'), 'hex');
    policy_receipt_digest := encode(digest(convert_to(concat_ws('|',
        'j6-privacy-policy-receipt-v1', p_workspace_id::TEXT,
        p_project_id::TEXT, policy_hash, database_now::TEXT,
        policy_expires_at::TEXT), 'UTF8'), 'sha256'), 'hex');
    access_policy_hash := encode(digest(convert_to(concat_ws('|',
        'j6-environment-access-v1', p_workspace_id::TEXT,
        p_project_id::TEXT, BTRIM(p_environment_id),
        BTRIM(p_test_id), sensitivity), 'UTF8'), 'sha256'), 'hex');
    environment_receipt_digest := encode(digest(convert_to(concat_ws('|',
        'j6-environment-receipt-v1', p_workspace_id::TEXT,
        p_project_id::TEXT, BTRIM(p_environment_id), access_policy_hash,
        database_now::TEXT, environment_expires_at::TEXT), 'UTF8'), 'sha256'), 'hex');

    schema_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-data-schema-v1',
        'schemaId', 'j6-schema-' || p_capture_id::TEXT,
        'schemaRevision', 1,
        'schemaHash', schema_hash,
        'constraintsHash', constraints_hash,
        'sourceSnapshotHash', source_snapshot_hash,
        'fields', normalized_fields,
        'purpose', BTRIM(p_purpose),
        'strategy', 'SYNTHETIC',
        'sourceClass', 'GENERATED',
        'sensitivity', sensitivity,
        'requestedRows', p_requested_rows,
        'deterministicSeed', deterministic_seed,
        'storageClass', 'ENCRYPTED_TEST',
        'mutationMode', 'CREATE_ISOLATED',
        'retentionSeconds', p_retention_seconds,
        'bindings', bindings,
        'capturedAt', database_now)::TEXT;
    policy_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-privacy-policy-v1',
        'policy', jsonb_build_object(
            'policyId', 'j6-local-synthetic-policy',
            'policyVersion', 1,
            'policyHash', policy_hash,
            'allowedStrategies', jsonb_build_array('SYNTHETIC'),
            'allowedSources', jsonb_build_array('GENERATED'),
            'allowedSensitivities', jsonb_build_array('INTERNAL', 'PERSONAL'),
            'allowedStorageClasses', jsonb_build_array('ENCRYPTED_TEST'),
            'maxRows', p_maximum_rows,
            'maxRetentionSeconds', p_maximum_retention_seconds,
            'minimumQualityScore', 1.0,
            'allowProductionRead', FALSE,
            'allowSourceMutation', FALSE,
            'requireApprovalForRealData', TRUE,
            'maskingPolicyHash', '',
            'validFrom', database_now,
            'expiresAt', policy_expires_at,
            'receiptDigest', policy_receipt_digest),
        'capturedAt', database_now)::TEXT;
    environment_payload := jsonb_build_object(
        'schemaVersion', 'qa-context-allowed-environment-v1',
        'environmentId', BTRIM(p_environment_id),
        'environmentClass', 'LOCAL_SYNTHETIC_ISOLATED',
        'projectId', p_project_id,
        'allowedDataClasses', jsonb_build_array('INTERNAL', 'PERSONAL'),
        'accessPolicyHash', access_policy_hash,
        'validFrom', database_now,
        'expiresAt', environment_expires_at,
        'receiptDigest', environment_receipt_digest)::TEXT;

    schema_artifact_hash := encode(digest(convert_to(schema_payload, 'UTF8'), 'sha256'), 'hex');
    policy_artifact_hash := encode(digest(convert_to(policy_payload, 'UTF8'), 'sha256'), 'hex');
    environment_artifact_hash := encode(digest(convert_to(environment_payload, 'UTF8'), 'sha256'), 'hex');
    schema_size := octet_length(convert_to(schema_payload, 'UTF8'));
    policy_size := octet_length(convert_to(policy_payload, 'UTF8'));
    environment_size := octet_length(convert_to(environment_payload, 'UTF8'));

    input_json := jsonb_build_object(
        'captureId', p_capture_id,
        'schemaHash', schema_artifact_hash,
        'policyHash', policy_artifact_hash,
        'environmentHash', environment_artifact_hash,
        'scope', jsonb_build_object(
            'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id,
            'sessionId', p_session_id, 'workspaceId', p_workspace_id))::TEXT;
    input_hash := encode(digest(convert_to(input_json, 'UTF8'), 'sha256'), 'hex');
    request_hash := encode(digest(convert_to(concat_ws('|',
        'j6-context-request-v1', p_workspace_id::TEXT,
        schema_artifact_hash, policy_artifact_hash, environment_artifact_hash,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key)), 'UTF8'), 'sha256'), 'hex');
    route_json := jsonb_build_object(
        'schemaVersion', 'j6-context-route-v1',
        'captureId', p_capture_id, 'workspaceId', p_workspace_id,
        'kind', 'CONTEXT_CAPTURE')::TEXT;
    route_hash := encode(digest(convert_to(route_json, 'UTF8'), 'sha256'), 'hex');
    profile_json := jsonb_build_object(
        'schemaVersion', 'j6-context-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.test-data.capture')::TEXT;
    profile_hash := encode(digest(convert_to(profile_json, 'UTF8'), 'sha256'), 'hex');
    plan_json := jsonb_build_object(
        'schemaVersion', 'j6-context-plan-v1', 'captureId', p_capture_id,
        'schemaStepId', p_schema_step_id, 'policyStepId', p_policy_step_id,
        'environmentStepId', p_environment_step_id, 'inputHash', input_hash)::TEXT;
    plan_hash := encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex');
    definition_hash := encode(digest(convert_to(
        'qa.context.test-data.capture@1', 'UTF8'), 'sha256'), 'hex');

    schema_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_schema_artifact_id,
        'artifactType', 'qa.context.data-schema',
        'contentHash', schema_artifact_hash, 'size', schema_size,
        'verificationId', 'postgres-j6-schema-v1'))::TEXT;
    policy_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_policy_artifact_id,
        'artifactType', 'qa.context.privacy-policy',
        'contentHash', policy_artifact_hash, 'size', policy_size,
        'verificationId', 'postgres-j6-policy-v1'))::TEXT;
    environment_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_environment_artifact_id,
        'artifactType', 'qa.context.allowed-environment',
        'contentHash', environment_artifact_hash, 'size', environment_size,
        'verificationId', 'postgres-j6-environment-v1'))::TEXT;

    schema_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_schema_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_schema_step_id, 'taskId', p_schema_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j6-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.data-schema.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', schema_artifact_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', schema_artifacts::JSONB,
        'verifierId', 'postgres-j6-context-verifier-v1',
        'verificationEvidenceHash', schema_artifact_hash,
        'verifiedAt', database_now)::TEXT;
    policy_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_policy_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_policy_step_id, 'taskId', p_policy_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j6-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.privacy-policy.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', policy_artifact_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', policy_artifacts::JSONB,
        'verifierId', 'postgres-j6-context-verifier-v1',
        'verificationEvidenceHash', policy_artifact_hash,
        'verifiedAt', database_now)::TEXT;
    environment_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_environment_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_environment_step_id, 'taskId', p_environment_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j6-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.allowed-environment.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', environment_artifact_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', environment_artifacts::JSONB,
        'verifierId', 'postgres-j6-context-verifier-v1',
        'verificationEvidenceHash', environment_artifact_hash,
        'verifiedAt', database_now)::TEXT;
    schema_receipt_digest := encode(digest(convert_to(schema_receipt_json, 'UTF8'), 'sha256'), 'hex');
    policy_execution_receipt_digest := encode(digest(convert_to(policy_receipt_json, 'UTF8'), 'sha256'), 'hex');
    environment_execution_receipt_digest := encode(digest(convert_to(environment_receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.test-data.capture', 1, definition_hash, route_hash, route_json,
        'DETERMINISTIC', 'j6-context-v1', profile_hash, profile_json,
        'j6-context:' || request_hash, plan_hash, plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES
        (p_schema_step_id, p_run_id, 'J6_DATA_SCHEMA_CONTEXT', p_schema_task_id,
         'qa.context.data-schema.capture', '1', 'TOOL_AGENT',
         'postgres-j6-context', 'TASK_WORKER', input_json, input_hash,
         'j6-context:' || p_capture_id::TEXT || ':schema', database_now),
        (p_policy_step_id, p_run_id, 'J6_PRIVACY_POLICY_CONTEXT', p_policy_task_id,
         'qa.context.privacy-policy.capture', '1', 'TOOL_AGENT',
         'postgres-j6-context', 'TASK_WORKER', input_json, input_hash,
         'j6-context:' || p_capture_id::TEXT || ':policy', database_now),
        (p_environment_step_id, p_run_id, 'J6_ALLOWED_ENVIRONMENT_CONTEXT', p_environment_task_id,
         'qa.context.allowed-environment.capture', '1', 'TOOL_AGENT',
         'postgres-j6-context', 'TASK_WORKER', input_json, input_hash,
         'j6-context:' || p_capture_id::TEXT || ':environment', database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES
        (p_schema_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j6-context',
         'TASK_WORKER', input_json, 0, 1,
         'j6-context:' || p_capture_id::TEXT || ':schema', database_now, database_now),
        (p_policy_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j6-context',
         'TASK_WORKER', input_json, 0, 1,
         'j6-context:' || p_capture_id::TEXT || ':policy', database_now, database_now),
        (p_environment_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j6-context',
         'TASK_WORKER', input_json, 0, 1,
         'j6-context:' || p_capture_id::TEXT || ':environment', database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES
        (p_schema_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_schema_step_id, p_schema_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.data-schema', schema_artifact_hash,
         schema_size, schema_payload, database_now),
        (p_policy_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_policy_step_id, p_policy_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.privacy-policy', policy_artifact_hash,
         policy_size, policy_payload, database_now),
        (p_environment_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_environment_step_id, p_environment_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.allowed-environment', environment_artifact_hash,
         environment_size, environment_payload, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES
        (p_schema_receipt_id, p_run_id, p_schema_step_id, p_schema_task_id,
         board_record.id, 'postgres-j6-context', 1,
         'qa.context.data-schema.capture', '1', input_hash, schema_artifact_hash,
         'SUCCEEDED', 0, schema_artifacts, 'postgres-j6-context-verifier-v1',
         schema_artifact_hash, database_now, schema_receipt_digest,
         schema_receipt_json, database_now),
        (p_policy_receipt_id, p_run_id, p_policy_step_id, p_policy_task_id,
         board_record.id, 'postgres-j6-context', 1,
         'qa.context.privacy-policy.capture', '1', input_hash, policy_artifact_hash,
         'SUCCEEDED', 0, policy_artifacts, 'postgres-j6-context-verifier-v1',
         policy_artifact_hash, database_now, policy_execution_receipt_digest,
         policy_receipt_json, database_now),
        (p_environment_receipt_id, p_run_id, p_environment_step_id, p_environment_task_id,
         board_record.id, 'postgres-j6-context', 1,
         'qa.context.allowed-environment.capture', '1', input_hash, environment_artifact_hash,
         'SUCCEEDED', 0, environment_artifacts, 'postgres-j6-context-verifier-v1',
         environment_artifact_hash, database_now, environment_execution_receipt_digest,
         environment_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES
        (p_schema_evidence_id, p_workspace_id, p_run_id, p_schema_step_id,
         p_schema_task_id, 'postgres-j6-context', 1, p_schema_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', schema_artifact_hash,
         schema_receipt_digest, database_now, database_now,
         'j6-schema-evidence:' || p_capture_id::TEXT, database_now),
        (p_policy_evidence_id, p_workspace_id, p_run_id, p_policy_step_id,
         p_policy_task_id, 'postgres-j6-context', 1, p_policy_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', policy_artifact_hash,
         policy_execution_receipt_digest, database_now, database_now,
         'j6-policy-evidence:' || p_capture_id::TEXT, database_now),
        (p_environment_evidence_id, p_workspace_id, p_run_id, p_environment_step_id,
         p_environment_task_id, 'postgres-j6-context', 1, p_environment_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', environment_artifact_hash,
         environment_execution_receipt_digest, database_now, database_now,
         'j6-environment-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j6_test_data_context_captures(
        capture_id, workspace_id, board_id, run_id,
        schema_step_id, schema_task_id, schema_artifact_id,
        schema_receipt_id, schema_evidence_id,
        policy_step_id, policy_task_id, policy_artifact_id,
        policy_receipt_id, policy_evidence_id,
        environment_step_id, environment_task_id, environment_artifact_id,
        environment_receipt_id, environment_evidence_id,
        tenant_id, project_id, session_id, purpose, strategy, requested_rows,
        retention_seconds, field_definitions, test_id, environment_id,
        environment_label, requested_by, idempotency_key, request_hash,
        created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id,
        p_schema_step_id, p_schema_task_id, p_schema_artifact_id,
        p_schema_receipt_id, p_schema_evidence_id,
        p_policy_step_id, p_policy_task_id, p_policy_artifact_id,
        p_policy_receipt_id, p_policy_evidence_id,
        p_environment_step_id, p_environment_task_id, p_environment_artifact_id,
        p_environment_receipt_id, p_environment_evidence_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_purpose),
        p_strategy, p_requested_rows, p_retention_seconds, p_fields,
        BTRIM(p_test_id), BTRIM(p_environment_id), BTRIM(p_environment_label),
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), request_hash,
        database_now, database_now);

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J6_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_schema_step_id, 'J6_DATA_SCHEMA_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_schema_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_policy_step_id, 'J6_PRIVACY_POLICY_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_policy_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_environment_step_id, 'J6_ALLOWED_ENVIRONMENT_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_environment_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J6_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

REVOKE ALL ON FUNCTION create_agent_j6_test_data_context_capture(
    UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, VARCHAR, UUID, UUID,
    TEXT, VARCHAR, INTEGER, BIGINT, JSONB, VARCHAR, VARCHAR, VARCHAR,
    INTEGER, BIGINT, BIGINT, VARCHAR, VARCHAR
) FROM PUBLIC;

COMMENT ON TABLE agent_j6_test_data_context_captures IS
    'Неизменяемая привязка пользовательских метаданных J6 к трём серверным контекстам и их доказательствам.';
