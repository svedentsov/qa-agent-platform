-- Atomic, append-only preparation of the four exact J5 context artifacts.
-- Environment coordinates, credentials and fixture hashes are never accepted here.

CREATE TABLE IF NOT EXISTS agent_j5_security_context_captures
(
    capture_id                 UUID PRIMARY KEY,
    workspace_id               UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id                   UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id                     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    openapi_step_id            UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    openapi_task_id            UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    openapi_artifact_id        UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    openapi_receipt_id         UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    openapi_evidence_id        UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    code_step_id               UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    code_task_id               UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    code_artifact_id           UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    code_receipt_id            UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    code_evidence_id           UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    policy_step_id             UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    policy_task_id             UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    policy_artifact_id         UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    policy_receipt_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    policy_evidence_id         UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    environment_step_id        UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    environment_task_id        UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    environment_artifact_id    UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_execution_artifacts(artifact_id) ON DELETE RESTRICT,
    environment_receipt_id     UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    environment_evidence_id    UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_evidence_receipts(id) ON DELETE RESTRICT,
    tenant_id                  VARCHAR(120)             NOT NULL,
    project_id                 UUID                     NOT NULL,
    session_id                 UUID                     NOT NULL,
    profile_id                 VARCHAR(80)              NOT NULL,
    profile_label              VARCHAR(240)             NOT NULL,
    profile_inline_allowed     BOOLEAN                  NOT NULL,
    input_mode                 VARCHAR(32)              NOT NULL,
    source_capture_id          UUID REFERENCES agent_j5_security_context_captures(capture_id) ON DELETE RESTRICT,
    source_label               VARCHAR(240)             NOT NULL,
    requested_by               VARCHAR(160)             NOT NULL,
    idempotency_key            VARCHAR(160)             NOT NULL,
    request_hash               CHAR(64)                 NOT NULL,
    openapi_hash               CHAR(64)                 NOT NULL,
    code_hash                  CHAR(64)                 NOT NULL,
    policy_hash                CHAR(64)                 NOT NULL,
    environment_hash           CHAR(64)                 NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j5_context_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_j5_context_mode CHECK (
        (input_mode = 'INLINE' AND source_capture_id IS NULL)
        OR (input_mode = 'STORED_SOURCE' AND source_capture_id IS NOT NULL)
    ),
    CONSTRAINT chk_agent_j5_context_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$'
        AND openapi_hash ~ '^[0-9a-f]{64}$'
        AND code_hash ~ '^[0-9a-f]{64}$'
        AND policy_hash ~ '^[0-9a-f]{64}$'
        AND environment_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_j5_context_time CHECK (completed_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_j5_context_scope
    ON agent_j5_security_context_captures(
        workspace_id, tenant_id, project_id, session_id, completed_at DESC
    );

DROP TRIGGER IF EXISTS trg_agent_j5_context_append_only
    ON agent_j5_security_context_captures;
CREATE TRIGGER trg_agent_j5_context_append_only
    BEFORE UPDATE OR DELETE ON agent_j5_security_context_captures
    FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation();

CREATE OR REPLACE FUNCTION verified_j5_context_artifact(
    p_capture agent_j5_security_context_captures,
    p_artifact agent_task_workspace_execution_artifacts,
    p_receipt_id UUID,
    p_evidence_id UUID,
    p_expected_type TEXT
)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
AS $$
    SELECT (p_artifact).workspace_id = (p_capture).workspace_id
       AND (p_artifact).board_id = (p_capture).board_id
       AND (p_artifact).run_id = (p_capture).run_id
       AND (p_artifact).tenant_id = (p_capture).tenant_id
       AND (p_artifact).project_id = (p_capture).project_id
       AND (p_artifact).session_id = (p_capture).session_id
       AND (p_artifact).artifact_type = p_expected_type
       AND (p_artifact).content_hash = encode(digest(
            convert_to((p_artifact).payload_json, 'UTF8'), 'sha256'), 'hex')
       AND (p_artifact).content_size = octet_length(
            convert_to((p_artifact).payload_json, 'UTF8'))
       AND EXISTS (
            SELECT 1
            FROM agent_task_workspace_step_receipts receipt
            JOIN agent_task_workspace_evidence_receipts evidence
              ON evidence.id = p_evidence_id
             AND evidence.execution_receipt_id = receipt.receipt_id
             AND evidence.workspace_id = (p_capture).workspace_id
             AND evidence.run_id = (p_capture).run_id
             AND evidence.step_id = (p_artifact).step_id
             AND evidence.task_id = (p_artifact).task_id
             AND evidence.evidence_kind = 'CONTEXT'
             AND evidence.origin = 'EXECUTION_RECEIPT'
             AND evidence.integrity = 'VERIFIED'
             AND evidence.result_status = 'PASSED'
             AND evidence.content_hash = (p_artifact).content_hash
             AND evidence.source_receipt_digest = receipt.receipt_digest
             AND evidence.observed_at = receipt.verified_at
             AND evidence.verified_at = receipt.verified_at
            WHERE receipt.receipt_id = p_receipt_id
              AND receipt.run_id = (p_capture).run_id
              AND receipt.step_id = (p_artifact).step_id
              AND receipt.task_id = (p_artifact).task_id
              AND receipt.board_id = (p_capture).board_id
              AND receipt.output_hash = (p_artifact).content_hash
              AND receipt.verification_evidence_hash = (p_artifact).content_hash
              AND receipt.outcome = 'SUCCEEDED'
              AND receipt.exit_code = 0
              AND receipt.receipt_digest = encode(digest(
                    convert_to(receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
       );
$$;

CREATE OR REPLACE FUNCTION create_agent_j5_security_context_capture(
    p_capture_id UUID,
    p_run_id UUID,
    p_openapi_step_id UUID,
    p_openapi_task_id UUID,
    p_openapi_artifact_id UUID,
    p_openapi_receipt_id UUID,
    p_openapi_evidence_id UUID,
    p_code_step_id UUID,
    p_code_task_id UUID,
    p_code_artifact_id UUID,
    p_code_receipt_id UUID,
    p_code_evidence_id UUID,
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
    p_profile_id VARCHAR,
    p_profile_label VARCHAR,
    p_profile_inline_allowed BOOLEAN,
    p_input_mode VARCHAR,
    p_source_capture_id UUID,
    p_source_label VARCHAR,
    p_openapi_payload TEXT,
    p_openapi_hash CHAR(64),
    p_code_payload TEXT,
    p_code_hash CHAR(64),
    p_policy_payload TEXT,
    p_policy_hash CHAR(64),
    p_environment_payload TEXT,
    p_environment_hash CHAR(64),
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(capture_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing agent_j5_security_context_captures%ROWTYPE;
    source_capture agent_j5_security_context_captures%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    openapi_json JSONB;
    code_json JSONB;
    policy_json JSONB;
    environment_json JSONB;
    computed_openapi_hash CHAR(64);
    computed_code_hash CHAR(64);
    computed_policy_hash CHAR(64);
    computed_environment_hash CHAR(64);
    request_hash CHAR(64);
    input_json TEXT;
    input_hash CHAR(64);
    route_json TEXT;
    route_hash CHAR(64);
    profile_json TEXT;
    profile_hash CHAR(64);
    plan_json TEXT;
    plan_hash CHAR(64);
    definition_hash CHAR(64);
    openapi_size BIGINT;
    code_size BIGINT;
    policy_size BIGINT;
    environment_size BIGINT;
    openapi_artifacts TEXT;
    code_artifacts TEXT;
    policy_artifacts TEXT;
    environment_artifacts TEXT;
    openapi_receipt_json TEXT;
    code_receipt_json TEXT;
    policy_receipt_json TEXT;
    environment_receipt_json TEXT;
    openapi_receipt_digest CHAR(64);
    code_receipt_digest CHAR(64);
    policy_receipt_digest CHAR(64);
    environment_receipt_digest CHAR(64);
BEGIN
    IF p_capture_id IS NULL OR p_run_id IS NULL
       OR p_openapi_step_id IS NULL OR p_openapi_task_id IS NULL
       OR p_openapi_artifact_id IS NULL OR p_openapi_receipt_id IS NULL
       OR p_openapi_evidence_id IS NULL
       OR p_code_step_id IS NULL OR p_code_task_id IS NULL
       OR p_code_artifact_id IS NULL OR p_code_receipt_id IS NULL
       OR p_code_evidence_id IS NULL
       OR p_policy_step_id IS NULL OR p_policy_task_id IS NULL
       OR p_policy_artifact_id IS NULL OR p_policy_receipt_id IS NULL
       OR p_policy_evidence_id IS NULL
       OR p_environment_step_id IS NULL OR p_environment_task_id IS NULL
       OR p_environment_artifact_id IS NULL OR p_environment_receipt_id IS NULL
       OR p_environment_evidence_id IS NULL
       OR (SELECT COUNT(DISTINCT generated_id)
           FROM unnest(ARRAY[
               p_capture_id, p_run_id,
               p_openapi_step_id, p_openapi_task_id, p_openapi_artifact_id,
               p_openapi_receipt_id, p_openapi_evidence_id,
               p_code_step_id, p_code_task_id, p_code_artifact_id,
               p_code_receipt_id, p_code_evidence_id,
               p_policy_step_id, p_policy_task_id, p_policy_artifact_id,
               p_policy_receipt_id, p_policy_evidence_id,
               p_environment_step_id, p_environment_task_id, p_environment_artifact_id,
               p_environment_receipt_id, p_environment_evidence_id
           ]) generated(generated_id)) <> 22
       OR p_workspace_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_profile_id), '') IS NULL OR LENGTH(BTRIM(p_profile_id)) > 80
       OR BTRIM(p_profile_id) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,79}$'
       OR NULLIF(BTRIM(p_profile_label), '') IS NULL OR LENGTH(BTRIM(p_profile_label)) > 240
       OR p_profile_inline_allowed IS NULL
       OR p_input_mode NOT IN ('INLINE', 'STORED_SOURCE')
       OR (p_input_mode = 'INLINE') <> (p_source_capture_id IS NULL)
       OR (p_input_mode = 'INLINE' AND NOT p_profile_inline_allowed)
       OR NULLIF(BTRIM(p_source_label), '') IS NULL OR LENGTH(BTRIM(p_source_label)) > 240
       OR p_openapi_payload IS NULL OR LENGTH(p_openapi_payload) NOT BETWEEN 2 AND 16000000
       OR p_code_payload IS NULL OR LENGTH(p_code_payload) NOT BETWEEN 2 AND 32000000
       OR p_policy_payload IS NULL OR LENGTH(p_policy_payload) NOT BETWEEN 2 AND 32000000
       OR p_environment_payload IS NULL OR LENGTH(p_environment_payload) NOT BETWEEN 2 AND 64000
       OR p_openapi_hash !~ '^[0-9a-f]{64}$'
       OR p_code_hash !~ '^[0-9a-f]{64}$'
       OR p_policy_hash !~ '^[0-9a-f]{64}$'
       OR p_environment_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR BTRIM(p_idempotency_key) !~ '^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$' THEN
        RAISE EXCEPTION 'J5 context command is incomplete' USING ERRCODE = '22023';
    END IF;

    IF LOWER(p_profile_label) ~ '(https?://|jdbc:|password|secret|api[ _-]?key|token)'
       OR LOWER(p_source_label) ~ '(https?://|jdbc:|password|secret|api[ _-]?key|token)'
       OR LOWER(p_openapi_payload || p_code_payload || p_policy_payload
                || p_environment_payload)
          ~ '(https?://|jdbc:|"(password|secret|authorization|token|api[_-]?key)"[[:space:]]*:)' THEN
        RAISE EXCEPTION 'J5 context contains an address or credential'
            USING ERRCODE = '42501';
    END IF;

    computed_openapi_hash := encode(digest(convert_to(p_openapi_payload, 'UTF8'), 'sha256'), 'hex');
    computed_code_hash := encode(digest(convert_to(p_code_payload, 'UTF8'), 'sha256'), 'hex');
    computed_policy_hash := encode(digest(convert_to(p_policy_payload, 'UTF8'), 'sha256'), 'hex');
    computed_environment_hash := encode(digest(convert_to(p_environment_payload, 'UTF8'), 'sha256'), 'hex');
    IF computed_openapi_hash <> p_openapi_hash
       OR computed_code_hash <> p_code_hash
       OR computed_policy_hash <> p_policy_hash
       OR computed_environment_hash <> p_environment_hash THEN
        RAISE EXCEPTION 'J5 context payload digest mismatch' USING ERRCODE = '22000';
    END IF;

    openapi_json := p_openapi_payload::JSONB;
    code_json := p_code_payload::JSONB;
    policy_json := p_policy_payload::JSONB;
    environment_json := p_environment_payload::JSONB;

    IF jsonb_typeof(openapi_json) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(openapi_json)) <> 6
       OR NOT (openapi_json ?& ARRAY[
            'schemaVersion', 'specificationId', 'specificationVersion',
            'documentHash', 'endpoints', 'observedAt'])
       OR openapi_json->>'schemaVersion' <> 'qa-context-openapi-snapshot-v1'
       OR (openapi_json->>'documentHash') !~ '^[0-9a-f]{64}$'
       OR jsonb_typeof(openapi_json->'endpoints') <> 'array'
       OR jsonb_array_length(openapi_json->'endpoints') NOT BETWEEN 1 AND 20000
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(openapi_json->'endpoints') endpoint
            WHERE jsonb_typeof(endpoint) <> 'object'
               OR (SELECT COUNT(*) FROM jsonb_object_keys(endpoint)) <> 8
               OR NOT (endpoint ?& ARRAY[
                    'operationId', 'pathTemplate', 'method', 'sensitivity',
                    'requestSchemaHash', 'responseSchemaHash', 'pathParameters',
                    'resourceIdentifierParameters'])
               OR NULLIF(endpoint->>'operationId', '') IS NULL
               OR endpoint->>'method' NOT IN ('GET','POST','PUT','PATCH','DELETE','HEAD','OPTIONS')
               OR endpoint->>'sensitivity' NOT IN ('PUBLIC','AUTHENTICATED','SENSITIVE')
               OR (endpoint->>'requestSchemaHash') !~ '^(|[0-9a-f]{64})$'
               OR (endpoint->>'responseSchemaHash') !~ '^[0-9a-f]{64}$'
               OR jsonb_typeof(endpoint->'pathParameters') <> 'array'
               OR jsonb_typeof(endpoint->'resourceIdentifierParameters') <> 'array'
       )
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(openapi_json->'endpoints') endpoint
            GROUP BY endpoint->>'operationId' HAVING COUNT(*) > 1
       ) THEN
        RAISE EXCEPTION 'J5 OpenAPI context schema is invalid' USING ERRCODE = '22023';
    END IF;

    IF jsonb_typeof(code_json) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(code_json)) <> 6
       OR NOT (code_json ?& ARRAY[
            'schemaVersion', 'repositoryId', 'commitHash', 'treeHash', 'files', 'observedAt'])
       OR code_json->>'schemaVersion' <> 'qa-context-code-snapshot-v1'
       OR (code_json->>'commitHash') !~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
       OR (code_json->>'treeHash') !~ '^[0-9a-f]{64}$'
       OR jsonb_typeof(code_json->'files') <> 'array'
       OR jsonb_array_length(code_json->'files') NOT BETWEEN 1 AND 50000
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(code_json->'files') file_entry
            WHERE jsonb_typeof(file_entry) <> 'object'
               OR (SELECT COUNT(*) FROM jsonb_object_keys(file_entry)) <> 2
               OR NOT (file_entry ?& ARRAY['path', 'contentHash'])
               OR NULLIF(file_entry->>'path', '') IS NULL
               OR file_entry->>'path' LIKE '/%'
               OR file_entry->>'path' LIKE '%..%'
               OR file_entry->>'path' LIKE '%:%'
               OR (file_entry->>'contentHash') !~ '^[0-9a-f]{64}$'
       )
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(code_json->'files') file_entry
            GROUP BY file_entry->>'path' HAVING COUNT(*) > 1
       ) THEN
        RAISE EXCEPTION 'J5 code context schema is invalid' USING ERRCODE = '22023';
    END IF;

    IF jsonb_typeof(policy_json) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(policy_json)) <> 6
       OR NOT (policy_json ?& ARRAY[
            'schemaVersion', 'openApiDocumentHash', 'codeTreeHash',
            'rules', 'unknownOperationIds', 'observedAt'])
       OR policy_json->>'schemaVersion' <> 'qa-context-access-policy-v1'
       OR policy_json->>'openApiDocumentHash' <> openapi_json->>'documentHash'
       OR policy_json->>'codeTreeHash' <> code_json->>'treeHash'
       OR jsonb_typeof(policy_json->'rules') <> 'array'
       OR jsonb_array_length(policy_json->'rules') NOT BETWEEN 1 AND 50000
       OR jsonb_typeof(policy_json->'unknownOperationIds') <> 'array'
       OR jsonb_array_length(policy_json->'unknownOperationIds') > 20000
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(policy_json->'rules') rule_entry
            WHERE jsonb_typeof(rule_entry) <> 'object'
               OR (SELECT COUNT(*) FROM jsonb_object_keys(rule_entry)) <> 9
               OR NOT (rule_entry ?& ARRAY[
                    'ruleId', 'operationId', 'effect', 'principal', 'resourceBoundary',
                    'certainty', 'criticality', 'evidenceKind', 'evidenceContentHash'])
               OR NULLIF(rule_entry->>'ruleId', '') IS NULL
               OR NULLIF(rule_entry->>'operationId', '') IS NULL
               OR rule_entry->>'effect' NOT IN ('ALLOW','DENY')
               OR rule_entry->>'resourceBoundary' NOT IN (
                    'NONE','OWN_RESOURCE','TENANT_RESOURCE','ANY_RESOURCE')
               OR rule_entry->>'certainty' NOT IN ('CONFIRMED','HYPOTHESIS')
               OR rule_entry->>'criticality' NOT IN ('LOW','MEDIUM','HIGH','CRITICAL')
               OR rule_entry->>'evidenceKind' NOT IN (
                    'CODE_RULE','POLICY_RULE','RULE_INFERENCE')
               OR ((rule_entry->>'certainty' = 'CONFIRMED') <>
                   (rule_entry->>'evidenceKind' IN ('CODE_RULE','POLICY_RULE')))
               OR (rule_entry->>'evidenceContentHash') !~ '^[0-9a-f]{64}$'
               OR (rule_entry->>'evidenceKind' = 'CODE_RULE'
                   AND rule_entry->>'evidenceContentHash' <> code_json->>'treeHash')
       )
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(policy_json->'rules') rule_entry
            GROUP BY rule_entry->>'ruleId' HAVING COUNT(*) > 1
       )
       OR EXISTS (
            SELECT 1 FROM jsonb_array_elements_text(policy_json->'unknownOperationIds') operation_id
            GROUP BY operation_id HAVING COUNT(*) > 1
       )
       OR EXISTS (
            SELECT operation_id FROM (
                SELECT endpoint->>'operationId' AS operation_id
                FROM jsonb_array_elements(openapi_json->'endpoints') endpoint
                EXCEPT
                SELECT rule_entry->>'operationId'
                FROM jsonb_array_elements(policy_json->'rules') rule_entry
                EXCEPT
                SELECT jsonb_array_elements_text(policy_json->'unknownOperationIds')
            ) missing
       )
       OR EXISTS (
            SELECT operation_id FROM (
                SELECT rule_entry->>'operationId' AS operation_id
                FROM jsonb_array_elements(policy_json->'rules') rule_entry
                UNION
                SELECT jsonb_array_elements_text(policy_json->'unknownOperationIds')
                EXCEPT
                SELECT endpoint->>'operationId'
                FROM jsonb_array_elements(openapi_json->'endpoints') endpoint
            ) extra
       )
       OR EXISTS (
            SELECT rule_entry->>'operationId'
            FROM jsonb_array_elements(policy_json->'rules') rule_entry
            INTERSECT
            SELECT jsonb_array_elements_text(policy_json->'unknownOperationIds')
       ) THEN
        RAISE EXCEPTION 'J5 access policy context schema or source binding is invalid'
            USING ERRCODE = '22023';
    END IF;

    IF jsonb_typeof(environment_json) <> 'object'
       OR (SELECT COUNT(*) FROM jsonb_object_keys(environment_json)) <> 9
       OR NOT (environment_json ?& ARRAY[
            'schemaVersion', 'environmentId', 'environmentClass', 'projectId',
            'allowedDataClasses', 'accessPolicyHash', 'validFrom', 'expiresAt',
            'receiptDigest'])
       OR environment_json->>'schemaVersion' <> 'qa-context-allowed-environment-v1'
       OR environment_json->>'environmentId' <> BTRIM(p_profile_id)
       OR environment_json->>'environmentClass' <> 'J5_API_SECURITY_ISOLATED'
       OR environment_json->>'projectId' <> p_project_id::TEXT
       OR jsonb_typeof(environment_json->'allowedDataClasses') <> 'array'
       OR jsonb_array_length(environment_json->'allowedDataClasses') NOT BETWEEN 1 AND 32
       OR (environment_json->>'accessPolicyHash') !~ '^[0-9a-f]{64}$'
       OR (environment_json->>'receiptDigest') !~ '^[0-9a-f]{64}$'
       OR (environment_json->>'validFrom')::timestamptz > database_now
       OR (environment_json->>'expiresAt')::timestamptz <= database_now THEN
        RAISE EXCEPTION 'J5 allowed environment is not an exact current server profile'
            USING ERRCODE = '42501';
    END IF;

    IF (openapi_json->>'observedAt')::timestamptz > database_now + INTERVAL '5 minutes'
       OR openapi_json->>'observedAt' <> code_json->>'observedAt'
       OR openapi_json->>'observedAt' <> policy_json->>'observedAt' THEN
        RAISE EXCEPTION 'J5 source observation time is invalid' USING ERRCODE = '22023';
    END IF;

    request_hash := encode(digest(convert_to(jsonb_build_object(
        'schemaVersion', 'j5-context-request-v1',
        'workspaceId', p_workspace_id, 'tenantId', BTRIM(p_tenant_id),
        'projectId', p_project_id, 'sessionId', p_session_id,
        'profileId', BTRIM(p_profile_id), 'profileLabel', BTRIM(p_profile_label),
        'profileInlineAllowed', p_profile_inline_allowed,
        'inputMode', p_input_mode, 'sourceCaptureId', p_source_capture_id,
        'sourceLabel', BTRIM(p_source_label),
        'openapiHash', computed_openapi_hash, 'codeHash', computed_code_hash,
        'policyHash', computed_policy_hash, 'environmentHash', computed_environment_hash,
        'requestedBy', BTRIM(p_requested_by),
        'idempotencyKey', BTRIM(p_idempotency_key))::TEXT, 'UTF8'), 'sha256'), 'hex');

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 406));
    SELECT capture.* INTO existing
    FROM agent_j5_security_context_captures capture
    WHERE capture.workspace_id = p_workspace_id
      AND capture.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.request_hash <> request_hash
           OR existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.session_id <> p_session_id
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'J5 context idempotency key is bound to different input'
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
        RAISE EXCEPTION 'J5 context workspace scope is unavailable'
            USING ERRCODE = '42501';
    END IF;

    IF p_source_capture_id IS NOT NULL THEN
        SELECT source.* INTO source_capture
        FROM agent_j5_security_context_captures source
        WHERE source.capture_id = p_source_capture_id
        FOR SHARE;
        IF source_capture.capture_id IS NULL
           OR source_capture.workspace_id <> p_workspace_id
           OR source_capture.tenant_id <> BTRIM(p_tenant_id)
           OR source_capture.project_id <> p_project_id
           OR source_capture.session_id <> p_session_id
           OR source_capture.openapi_hash <> computed_openapi_hash
           OR source_capture.code_hash <> computed_code_hash
           OR source_capture.policy_hash <> computed_policy_hash
           OR NOT EXISTS (
                SELECT 1
                FROM agent_task_workspace_execution_artifacts source_open
                JOIN agent_task_workspace_execution_artifacts source_code
                  ON source_code.artifact_id = source_capture.code_artifact_id
                JOIN agent_task_workspace_execution_artifacts source_policy
                  ON source_policy.artifact_id = source_capture.policy_artifact_id
                WHERE source_open.artifact_id = source_capture.openapi_artifact_id
                  AND verified_j5_context_artifact(
                        source_capture, source_open, source_capture.openapi_receipt_id,
                        source_capture.openapi_evidence_id, 'qa.context.openapi-snapshot')
                  AND verified_j5_context_artifact(
                        source_capture, source_code, source_capture.code_receipt_id,
                        source_capture.code_evidence_id, 'qa.context.code-snapshot')
                  AND verified_j5_context_artifact(
                        source_capture, source_policy, source_capture.policy_receipt_id,
                        source_capture.policy_evidence_id, 'qa.context.access-policy')
           ) THEN
            RAISE EXCEPTION 'J5 stored source is outside scope or was replayed with different data'
                USING ERRCODE = '42501';
        END IF;
    END IF;

    openapi_size := octet_length(convert_to(p_openapi_payload, 'UTF8'));
    code_size := octet_length(convert_to(p_code_payload, 'UTF8'));
    policy_size := octet_length(convert_to(p_policy_payload, 'UTF8'));
    environment_size := octet_length(convert_to(p_environment_payload, 'UTF8'));
    input_json := jsonb_build_object(
        'captureId', p_capture_id,
        'openapiHash', computed_openapi_hash, 'codeHash', computed_code_hash,
        'policyHash', computed_policy_hash, 'environmentHash', computed_environment_hash,
        'scope', jsonb_build_object(
            'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id,
            'sessionId', p_session_id, 'workspaceId', p_workspace_id))::TEXT;
    input_hash := encode(digest(convert_to(input_json, 'UTF8'), 'sha256'), 'hex');
    route_json := jsonb_build_object(
        'schemaVersion', 'j5-context-route-v1', 'captureId', p_capture_id,
        'workspaceId', p_workspace_id, 'kind', 'CONTEXT_CAPTURE')::TEXT;
    route_hash := encode(digest(convert_to(route_json, 'UTF8'), 'sha256'), 'hex');
    profile_json := jsonb_build_object(
        'schemaVersion', 'j5-context-runtime-profile-v1',
        'runtimeModeId', 'DETERMINISTIC',
        'allowedCapabilityId', 'qa.context.j5-security.capture')::TEXT;
    profile_hash := encode(digest(convert_to(profile_json, 'UTF8'), 'sha256'), 'hex');
    plan_json := jsonb_build_object(
        'schemaVersion', 'j5-context-plan-v1', 'captureId', p_capture_id,
        'openapiStepId', p_openapi_step_id, 'codeStepId', p_code_step_id,
        'policyStepId', p_policy_step_id, 'environmentStepId', p_environment_step_id,
        'inputHash', input_hash)::TEXT;
    plan_hash := encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex');
    definition_hash := encode(digest(convert_to(
        'qa.context.j5-security.capture@1', 'UTF8'), 'sha256'), 'hex');

    openapi_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_openapi_artifact_id, 'artifactType', 'qa.context.openapi-snapshot',
        'contentHash', computed_openapi_hash, 'size', openapi_size,
        'verificationId', 'postgres-j5-context-openapi-v1'))::TEXT;
    code_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_code_artifact_id, 'artifactType', 'qa.context.code-snapshot',
        'contentHash', computed_code_hash, 'size', code_size,
        'verificationId', 'postgres-j5-context-code-v1'))::TEXT;
    policy_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_policy_artifact_id, 'artifactType', 'qa.context.access-policy',
        'contentHash', computed_policy_hash, 'size', policy_size,
        'verificationId', 'postgres-j5-context-policy-v1'))::TEXT;
    environment_artifacts := jsonb_build_array(jsonb_build_object(
        'artifactId', p_environment_artifact_id, 'artifactType', 'qa.context.allowed-environment',
        'contentHash', computed_environment_hash, 'size', environment_size,
        'verificationId', 'postgres-j5-context-environment-v1'))::TEXT;

    openapi_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_openapi_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_openapi_step_id, 'taskId', p_openapi_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j5-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.openapi-snapshot.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', computed_openapi_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', openapi_artifacts::JSONB,
        'verifierId', 'postgres-j5-context-verifier-v1',
        'verificationEvidenceHash', computed_openapi_hash, 'verifiedAt', database_now)::TEXT;
    code_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_code_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_code_step_id, 'taskId', p_code_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j5-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.code-snapshot.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', computed_code_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', code_artifacts::JSONB,
        'verifierId', 'postgres-j5-context-verifier-v1',
        'verificationEvidenceHash', computed_code_hash, 'verifiedAt', database_now)::TEXT;
    policy_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_policy_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_policy_step_id, 'taskId', p_policy_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j5-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.access-policy.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', computed_policy_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', policy_artifacts::JSONB,
        'verifierId', 'postgres-j5-context-verifier-v1',
        'verificationEvidenceHash', computed_policy_hash, 'verifiedAt', database_now)::TEXT;
    environment_receipt_json := jsonb_build_object(
        'schemaVersion', '1.0', 'receiptId', p_environment_receipt_id,
        'workspaceId', p_workspace_id, 'boardId', board_record.id, 'runId', p_run_id,
        'stepId', p_environment_step_id, 'taskId', p_environment_task_id,
        'tenantId', BTRIM(p_tenant_id), 'projectId', p_project_id, 'sessionId', p_session_id,
        'workerId', 'postgres-j5-context', 'fencingToken', 1,
        'capabilityId', 'qa.context.allowed-environment.capture', 'capabilityVersion', '1',
        'inputHash', input_hash, 'outputHash', computed_environment_hash,
        'outcome', 'SUCCEEDED', 'exitCode', 0, 'artifacts', environment_artifacts::JSONB,
        'verifierId', 'postgres-j5-context-verifier-v1',
        'verificationEvidenceHash', computed_environment_hash, 'verifiedAt', database_now)::TEXT;
    openapi_receipt_digest := encode(digest(convert_to(openapi_receipt_json, 'UTF8'), 'sha256'), 'hex');
    code_receipt_digest := encode(digest(convert_to(code_receipt_json, 'UTF8'), 'sha256'), 'hex');
    policy_receipt_digest := encode(digest(convert_to(policy_receipt_json, 'UTF8'), 'sha256'), 'hex');
    environment_receipt_digest := encode(digest(convert_to(environment_receipt_json, 'UTF8'), 'sha256'), 'hex');

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id, route_journey, route_schema_version,
        route_definition_id, route_definition_version, route_definition_hash,
        route_snapshot_hash, route_snapshot_json, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json, tenant_id, project_id, session_id,
        created_by, deadline_at, started_at, execution_kind
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_capture_id, 'CONTEXT_CAPTURE', 1,
        'qa.context.j5-security.capture', 1, definition_hash, route_hash, route_json,
        'DETERMINISTIC', 'j5-context-v1', profile_hash, profile_json,
        'j5-context:' || request_hash, plan_hash, plan_json,
        BTRIM(p_tenant_id), p_project_id, p_session_id, BTRIM(p_requested_by),
        NULL, database_now, 'CONTEXT_CAPTURE');

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version,
        capability_type, assigned_agent, capability_profile, input_payload_json,
        input_hash, trace_id, created_at
    ) VALUES
        (p_openapi_step_id, p_run_id, 'J5_OPENAPI_CONTEXT', p_openapi_task_id,
         'qa.context.openapi-snapshot.capture', '1', 'TOOL_AGENT',
         'postgres-j5-context', 'TASK_WORKER', input_json, input_hash,
         'j5-context:' || p_capture_id::TEXT || ':openapi', database_now),
        (p_code_step_id, p_run_id, 'J5_CODE_CONTEXT', p_code_task_id,
         'qa.context.code-snapshot.capture', '1', 'TOOL_AGENT',
         'postgres-j5-context', 'TASK_WORKER', input_json, input_hash,
         'j5-context:' || p_capture_id::TEXT || ':code', database_now),
        (p_policy_step_id, p_run_id, 'J5_ACCESS_POLICY_CONTEXT', p_policy_task_id,
         'qa.context.access-policy.capture', '1', 'TOOL_AGENT',
         'postgres-j5-context', 'TASK_WORKER', input_json, input_hash,
         'j5-context:' || p_capture_id::TEXT || ':policy', database_now),
        (p_environment_step_id, p_run_id, 'J5_ALLOWED_ENVIRONMENT_CONTEXT', p_environment_task_id,
         'qa.context.allowed-environment.capture', '1', 'TOOL_AGENT',
         'postgres-j5-context', 'TASK_WORKER', input_json, input_hash,
         'j5-context:' || p_capture_id::TEXT || ':environment', database_now);

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    ) VALUES
        (p_openapi_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j5-context',
         'TASK_WORKER', input_json, 0, 1,
         'j5-context:' || p_capture_id::TEXT || ':openapi', database_now, database_now),
        (p_code_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j5-context',
         'TASK_WORKER', input_json, 0, 1,
         'j5-context:' || p_capture_id::TEXT || ':code', database_now, database_now),
        (p_policy_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j5-context',
         'TASK_WORKER', input_json, 0, 1,
         'j5-context:' || p_capture_id::TEXT || ':policy', database_now, database_now),
        (p_environment_task_id, board_record.id, NULL, 'SUCCEEDED', 'postgres-j5-context',
         'TASK_WORKER', input_json, 0, 1,
         'j5-context:' || p_capture_id::TEXT || ':environment', database_now, database_now);

    INSERT INTO agent_task_workspace_execution_artifacts(
        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
        tenant_id, project_id, session_id, artifact_type, content_hash,
        content_size, payload_json, created_at
    ) VALUES
        (p_openapi_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_openapi_step_id, p_openapi_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.openapi-snapshot', computed_openapi_hash,
         openapi_size, p_openapi_payload, database_now),
        (p_code_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_code_step_id, p_code_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.code-snapshot', computed_code_hash,
         code_size, p_code_payload, database_now),
        (p_policy_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_policy_step_id, p_policy_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.access-policy', computed_policy_hash,
         policy_size, p_policy_payload, database_now),
        (p_environment_artifact_id, p_workspace_id, board_record.id, p_run_id,
         p_environment_step_id, p_environment_task_id, BTRIM(p_tenant_id), p_project_id,
         p_session_id, 'qa.context.allowed-environment', computed_environment_hash,
         environment_size, p_environment_payload, database_now);

    INSERT INTO agent_task_workspace_step_receipts(
        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
        capability_id, capability_version, input_hash, output_hash, outcome,
        exit_code, artifacts_json, verifier_id, verification_evidence_hash,
        verified_at, receipt_digest, receipt_json, created_at
    ) VALUES
        (p_openapi_receipt_id, p_run_id, p_openapi_step_id, p_openapi_task_id,
         board_record.id, 'postgres-j5-context', 1,
         'qa.context.openapi-snapshot.capture', '1', input_hash, computed_openapi_hash,
         'SUCCEEDED', 0, openapi_artifacts, 'postgres-j5-context-verifier-v1',
         computed_openapi_hash, database_now, openapi_receipt_digest,
         openapi_receipt_json, database_now),
        (p_code_receipt_id, p_run_id, p_code_step_id, p_code_task_id,
         board_record.id, 'postgres-j5-context', 1,
         'qa.context.code-snapshot.capture', '1', input_hash, computed_code_hash,
         'SUCCEEDED', 0, code_artifacts, 'postgres-j5-context-verifier-v1',
         computed_code_hash, database_now, code_receipt_digest,
         code_receipt_json, database_now),
        (p_policy_receipt_id, p_run_id, p_policy_step_id, p_policy_task_id,
         board_record.id, 'postgres-j5-context', 1,
         'qa.context.access-policy.capture', '1', input_hash, computed_policy_hash,
         'SUCCEEDED', 0, policy_artifacts, 'postgres-j5-context-verifier-v1',
         computed_policy_hash, database_now, policy_receipt_digest,
         policy_receipt_json, database_now),
        (p_environment_receipt_id, p_run_id, p_environment_step_id, p_environment_task_id,
         board_record.id, 'postgres-j5-context', 1,
         'qa.context.allowed-environment.capture', '1', input_hash, computed_environment_hash,
         'SUCCEEDED', 0, environment_artifacts, 'postgres-j5-context-verifier-v1',
         computed_environment_hash, database_now, environment_receipt_digest,
         environment_receipt_json, database_now);

    INSERT INTO agent_task_workspace_evidence_receipts(
        id, workspace_id, run_id, step_id, task_id, worker_id, fencing_token,
        execution_receipt_id, evidence_kind, origin, integrity, result_status,
        content_hash, source_receipt_digest, observed_at, verified_at,
        idempotency_key, created_at
    ) VALUES
        (p_openapi_evidence_id, p_workspace_id, p_run_id, p_openapi_step_id,
         p_openapi_task_id, 'postgres-j5-context', 1, p_openapi_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', computed_openapi_hash,
         openapi_receipt_digest, database_now, database_now,
         'j5-openapi-context-evidence:' || p_capture_id::TEXT, database_now),
        (p_code_evidence_id, p_workspace_id, p_run_id, p_code_step_id,
         p_code_task_id, 'postgres-j5-context', 1, p_code_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', computed_code_hash,
         code_receipt_digest, database_now, database_now,
         'j5-code-context-evidence:' || p_capture_id::TEXT, database_now),
        (p_policy_evidence_id, p_workspace_id, p_run_id, p_policy_step_id,
         p_policy_task_id, 'postgres-j5-context', 1, p_policy_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', computed_policy_hash,
         policy_receipt_digest, database_now, database_now,
         'j5-policy-context-evidence:' || p_capture_id::TEXT, database_now),
        (p_environment_evidence_id, p_workspace_id, p_run_id, p_environment_step_id,
         p_environment_task_id, 'postgres-j5-context', 1, p_environment_receipt_id,
         'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', computed_environment_hash,
         environment_receipt_digest, database_now, database_now,
         'j5-environment-context-evidence:' || p_capture_id::TEXT, database_now);

    INSERT INTO agent_j5_security_context_captures(
        capture_id, workspace_id, board_id, run_id,
        openapi_step_id, openapi_task_id, openapi_artifact_id,
        openapi_receipt_id, openapi_evidence_id,
        code_step_id, code_task_id, code_artifact_id, code_receipt_id, code_evidence_id,
        policy_step_id, policy_task_id, policy_artifact_id,
        policy_receipt_id, policy_evidence_id,
        environment_step_id, environment_task_id, environment_artifact_id,
        environment_receipt_id, environment_evidence_id,
        tenant_id, project_id, session_id, profile_id, profile_label,
        profile_inline_allowed, input_mode, source_capture_id, source_label,
        requested_by, idempotency_key, request_hash,
        openapi_hash, code_hash, policy_hash, environment_hash,
        created_at, completed_at
    ) VALUES (
        p_capture_id, p_workspace_id, board_record.id, p_run_id,
        p_openapi_step_id, p_openapi_task_id, p_openapi_artifact_id,
        p_openapi_receipt_id, p_openapi_evidence_id,
        p_code_step_id, p_code_task_id, p_code_artifact_id,
        p_code_receipt_id, p_code_evidence_id,
        p_policy_step_id, p_policy_task_id, p_policy_artifact_id,
        p_policy_receipt_id, p_policy_evidence_id,
        p_environment_step_id, p_environment_task_id, p_environment_artifact_id,
        p_environment_receipt_id, p_environment_evidence_id,
        BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_profile_id), BTRIM(p_profile_label), p_profile_inline_allowed,
        p_input_mode, p_source_capture_id, BTRIM(p_source_label),
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), request_hash,
        computed_openapi_hash, computed_code_hash, computed_policy_hash,
        computed_environment_hash, database_now, database_now);

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES
        (gen_random_uuid(), p_run_id, NULL, 'J5_CONTEXT_CAPTURE_STARTED',
         'RUNNING', NULL, NULL, jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_openapi_step_id, 'J5_OPENAPI_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_openapi_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_code_step_id, 'J5_CODE_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_code_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_policy_step_id, 'J5_POLICY_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_policy_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, p_environment_step_id, 'J5_ENVIRONMENT_CONTEXT_SUCCEEDED',
         NULL, 'SUCCEEDED', p_environment_receipt_id,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now),
        (gen_random_uuid(), p_run_id, NULL, 'J5_CONTEXT_CAPTURE_COMPLETED',
         'SUCCEEDED', NULL, NULL,
         jsonb_build_object('captureId', p_capture_id)::TEXT, database_now);

    RETURN QUERY SELECT p_capture_id;
END;
$$;

REVOKE ALL ON FUNCTION verified_j5_context_artifact(
    agent_j5_security_context_captures,
    agent_task_workspace_execution_artifacts,
    UUID, UUID, TEXT
) FROM PUBLIC;

REVOKE ALL ON FUNCTION create_agent_j5_security_context_capture(
    UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, UUID, UUID, UUID, UUID,
    UUID, VARCHAR, UUID, UUID,
    VARCHAR, VARCHAR, BOOLEAN, VARCHAR, UUID, VARCHAR,
    TEXT, CHAR, TEXT, CHAR, TEXT, CHAR, TEXT, CHAR,
    VARCHAR, VARCHAR
) FROM PUBLIC;

COMMENT ON TABLE agent_j5_security_context_captures IS
    'Append-only binding of a user-visible J5 preparation to four exact verified context artifacts.';
