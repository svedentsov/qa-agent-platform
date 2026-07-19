CREATE TABLE IF NOT EXISTS agent_workspace_j3_local_defect_bindings
(
    request_id UUID PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL,
    request_hash CHAR(64) NOT NULL UNIQUE,
    issue_id UUID NOT NULL UNIQUE REFERENCES issues(id) ON DELETE RESTRICT,
    tenant_id VARCHAR(160) NOT NULL,
    project_id UUID NOT NULL,
    workspace_id UUID NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash CHAR(64) NOT NULL,
    tracker_project VARCHAR(160) NOT NULL,
    defect_draft_hash CHAR(64) NOT NULL,
    approval_hash CHAR(64) NOT NULL,
    reproduction_receipt_hash CHAR(64) NOT NULL,
    issue_type VARCHAR(80) NOT NULL,
    severity VARCHAR(32) NOT NULL,
    title_hash CHAR(64) NOT NULL,
    description_hash CHAR(64) NOT NULL,
    record_json TEXT NOT NULL,
    record_digest CHAR(64) NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_workspace_j3_local_defect_idempotency
        UNIQUE (scope_hash, idempotency_key),
    CONSTRAINT chk_workspace_j3_local_defect_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND defect_draft_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
        AND reproduction_receipt_hash ~ '^[0-9a-f]{64}$'
        AND title_hash ~ '^[0-9a-f]{64}$'
        AND description_hash ~ '^[0-9a-f]{64}$'
        AND record_digest ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_workspace_j3_local_defect_record_digest CHECK (
        record_digest = encode(
            digest(convert_to(record_json, 'UTF8'), 'sha256'), 'hex'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_workspace_j3_local_defect_scope_created
    ON agent_workspace_j3_local_defect_bindings(scope_hash, created_at DESC);

CREATE OR REPLACE FUNCTION create_local_j3_platform_defect(
    p_request_id UUID,
    p_idempotency_key VARCHAR,
    p_request_hash CHAR(64),
    p_issue_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_workspace_id UUID,
    p_scope_hash CHAR(64),
    p_tracker_project VARCHAR,
    p_defect_draft_hash CHAR(64),
    p_approval_hash CHAR(64),
    p_reproduction_receipt_hash CHAR(64),
    p_issue_type VARCHAR,
    p_severity VARCHAR,
    p_title TEXT,
    p_description TEXT,
    p_requested_at TIMESTAMPTZ
)
RETURNS TABLE(
    stored_issue_id UUID,
    stored_request_hash CHAR(64),
    stored_tracker_project VARCHAR,
    stored_created_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    existing agent_workspace_j3_local_defect_bindings%ROWTYPE;
    issue_row issues%ROWTYPE;
    board_tenant_id VARCHAR(120);
    board_project_id UUID;
    v_expected_scope_hash CHAR(64);
    v_created_at TIMESTAMPTZ;
    v_title_hash CHAR(64);
    v_description_hash CHAR(64);
    v_record_json TEXT;
    v_record_digest CHAR(64);
BEGIN
    IF p_request_id IS NULL OR p_issue_id IS NULL OR p_workspace_id IS NULL
       OR p_project_id IS NULL OR p_requested_at IS NULL
       OR p_idempotency_key IS NULL OR btrim(p_idempotency_key) = ''
       OR p_idempotency_key <> btrim(p_idempotency_key)
       OR length(p_idempotency_key) > 160
       OR p_tenant_id IS NULL OR btrim(p_tenant_id) = ''
       OR p_tenant_id <> btrim(p_tenant_id)
       OR length(p_tenant_id) > 160
       OR p_tracker_project IS NULL OR btrim(p_tracker_project) = ''
       OR p_tracker_project <> btrim(p_tracker_project)
       OR length(p_tracker_project) > 160
       OR p_issue_type IS DISTINCT FROM 'BUG'
       OR p_severity NOT IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')
       OR p_title IS NULL OR btrim(p_title) = '' OR length(p_title) > 500
       OR p_description IS NULL OR btrim(p_description) = ''
       OR length(p_description) > 262144
       OR p_scope_hash !~ '^[0-9a-f]{64}$'
       OR p_request_hash !~ '^[0-9a-f]{64}$'
       OR p_defect_draft_hash !~ '^[0-9a-f]{64}$'
       OR p_approval_hash !~ '^[0-9a-f]{64}$'
       OR p_reproduction_receipt_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Invalid local J3 platform defect request'
            USING ERRCODE = '23514';
    END IF;

    IF p_requested_at > clock_timestamp() + INTERVAL '5 minutes' THEN
        RAISE EXCEPTION 'Local J3 defect request time is in the future'
            USING ERRCODE = '23514';
    END IF;

    IF p_tracker_project <> p_project_id::TEXT THEN
        RAISE EXCEPTION 'Local J3 tracker project must equal the scoped project'
            USING ERRCODE = '42501';
    END IF;

    SELECT board.tenant_id, board.project_id
    INTO board_tenant_id, board_project_id
    FROM agent_task_workspaces workspace
    JOIN agent_runtime_task_boards board
      ON board.id = workspace.task_board_id
    WHERE workspace.id = p_workspace_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Local J3 defect workspace scope is missing'
            USING ERRCODE = '23503';
    END IF;
    IF board_tenant_id IS DISTINCT FROM p_tenant_id
       OR board_project_id IS DISTINCT FROM p_project_id THEN
        RAISE EXCEPTION 'Local J3 defect workspace scope does not match its task board'
            USING ERRCODE = '42501';
    END IF;

    v_expected_scope_hash := encode(digest(convert_to(
        length('j3-scope-v1')::TEXT || ':' || 'j3-scope-v1' || ';'
        || length(p_tenant_id)::TEXT || ':' || p_tenant_id || ';'
        || length(p_project_id::TEXT)::TEXT || ':' || p_project_id::TEXT || ';'
        || length(p_workspace_id::TEXT)::TEXT || ':' || p_workspace_id::TEXT || ';',
        'UTF8'), 'sha256'), 'hex');
    IF p_scope_hash IS DISTINCT FROM v_expected_scope_hash THEN
        RAISE EXCEPTION 'Local J3 defect scope hash does not match the server scope'
            USING ERRCODE = '42501';
    END IF;

    v_title_hash := encode(digest(convert_to(p_title, 'UTF8'), 'sha256'), 'hex');
    v_description_hash := encode(
        digest(convert_to(p_description, 'UTF8'), 'sha256'), 'hex'
    );

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_scope_hash::TEXT || ':' || btrim(p_idempotency_key), 390
    ));

    SELECT item.* INTO existing
    FROM agent_workspace_j3_local_defect_bindings item
    WHERE item.scope_hash = p_scope_hash
      AND item.idempotency_key = p_idempotency_key
    FOR UPDATE;

    IF FOUND THEN
        IF existing.request_id <> p_request_id
           OR existing.request_hash <> p_request_hash
           OR existing.issue_id <> p_issue_id
           OR existing.tenant_id <> p_tenant_id
           OR existing.project_id <> p_project_id
           OR existing.workspace_id <> p_workspace_id
           OR existing.tracker_project <> p_tracker_project
           OR existing.defect_draft_hash <> p_defect_draft_hash
           OR existing.approval_hash <> p_approval_hash
           OR existing.reproduction_receipt_hash <> p_reproduction_receipt_hash
           OR existing.issue_type <> p_issue_type
           OR existing.severity <> p_severity
           OR existing.title_hash <> v_title_hash
           OR existing.description_hash <> v_description_hash
           OR existing.requested_at <> p_requested_at THEN
            RAISE EXCEPTION 'Local J3 defect idempotency conflict'
                USING ERRCODE = '23505';
        END IF;

        SELECT item.* INTO issue_row FROM issues item WHERE item.id = existing.issue_id;
        IF NOT FOUND
           OR issue_row.project_id <> existing.project_id
           OR issue_row.type <> existing.issue_type
           OR encode(digest(convert_to(issue_row.title, 'UTF8'), 'sha256'), 'hex')
                <> existing.title_hash
           OR encode(digest(convert_to(issue_row.description, 'UTF8'), 'sha256'), 'hex')
                <> existing.description_hash THEN
            RAISE EXCEPTION 'Local J3 defect official issue no longer matches binding'
                USING ERRCODE = '23514';
        END IF;

        RETURN QUERY SELECT existing.issue_id, existing.request_hash,
            existing.tracker_project, existing.created_at;
        RETURN;
    END IF;

    IF EXISTS (
        SELECT 1 FROM agent_workspace_j3_local_defect_bindings item
        WHERE item.request_id = p_request_id
           OR item.request_hash = p_request_hash
           OR item.issue_id = p_issue_id
    ) THEN
        RAISE EXCEPTION 'Local J3 defect request coordinates conflict'
            USING ERRCODE = '23505';
    END IF;

    v_created_at := GREATEST(clock_timestamp(), p_requested_at);
    v_record_json := jsonb_build_object(
        'schemaVersion', 'j3-platform-defect-record-v1',
        'requestId', p_request_id,
        'requestHash', p_request_hash,
        'issueId', p_issue_id,
        'tenantId', p_tenant_id,
        'projectId', p_project_id,
        'workspaceId', p_workspace_id,
        'scopeHash', p_scope_hash,
        'trackerProject', p_tracker_project,
        'defectDraftHash', p_defect_draft_hash,
        'approvalHash', p_approval_hash,
        'reproductionReceiptHash', p_reproduction_receipt_hash,
        'issueType', p_issue_type,
        'severity', p_severity,
        'status', 'OPEN',
        'titleHash', v_title_hash,
        'descriptionHash', v_description_hash,
        'requestedAt', p_requested_at,
        'createdAt', v_created_at
    )::TEXT;
    v_record_digest := encode(
        digest(convert_to(v_record_json, 'UTF8'), 'sha256'), 'hex'
    );

    BEGIN
        INSERT INTO issues(
            id, project_id, title, description, type, status, priority,
            assignee_type, progress, created_by, created_at, updated_by,
            updated_at, subtype, component, severity, labels_json
        ) VALUES (
            p_issue_id, p_project_id, p_title, p_description, p_issue_type,
            'OPEN', CASE p_severity
                WHEN 'CRITICAL' THEN 'CRITICAL'
                WHEN 'HIGH' THEN 'HIGH'
                WHEN 'MEDIUM' THEN 'MEDIUM'
                ELSE 'LOW'
            END,
            'UNASSIGNED', 0, 'qa-assistant-j3', v_created_at,
            'qa-assistant-j3', v_created_at, 'J3_VERIFIED_DEFECT',
            'orchestration', p_severity, '["j3","verified","local-platform"]'
        );

        PERFORM set_config(
            'app.j3_local_defect_binding_insert_id', p_request_id::TEXT, TRUE
        );
        INSERT INTO agent_workspace_j3_local_defect_bindings(
            request_id, idempotency_key, request_hash, issue_id, tenant_id,
            project_id, workspace_id, scope_hash, tracker_project,
            defect_draft_hash, approval_hash, reproduction_receipt_hash,
            issue_type, severity, title_hash, description_hash,
            record_json, record_digest, requested_at, created_at
        ) VALUES (
            p_request_id, p_idempotency_key, p_request_hash, p_issue_id,
            p_tenant_id, p_project_id, p_workspace_id, p_scope_hash,
            p_tracker_project, p_defect_draft_hash, p_approval_hash,
            p_reproduction_receipt_hash, p_issue_type, p_severity,
            v_title_hash, v_description_hash, v_record_json,
            v_record_digest, p_requested_at, v_created_at
        );
    EXCEPTION WHEN unique_violation THEN
        SELECT item.* INTO existing
        FROM agent_workspace_j3_local_defect_bindings item
        WHERE item.scope_hash = p_scope_hash
          AND item.idempotency_key = p_idempotency_key;
        IF NOT FOUND
           OR existing.request_id <> p_request_id
           OR existing.request_hash <> p_request_hash
           OR existing.issue_id <> p_issue_id
           OR existing.tenant_id <> p_tenant_id
           OR existing.project_id <> p_project_id
           OR existing.workspace_id <> p_workspace_id
           OR existing.scope_hash <> p_scope_hash
           OR existing.tracker_project <> p_tracker_project
           OR existing.defect_draft_hash <> p_defect_draft_hash
           OR existing.approval_hash <> p_approval_hash
           OR existing.reproduction_receipt_hash <> p_reproduction_receipt_hash
           OR existing.issue_type <> p_issue_type
           OR existing.severity <> p_severity
           OR existing.title_hash <> v_title_hash
           OR existing.description_hash <> v_description_hash
           OR existing.requested_at <> p_requested_at THEN
            RAISE EXCEPTION 'Local J3 defect concurrent request conflict'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.issue_id, existing.request_hash,
            existing.tracker_project, existing.created_at;
        RETURN;
    END;

    RETURN QUERY SELECT p_issue_id, p_request_hash, p_tracker_project, v_created_at;
END;
$$;

CREATE OR REPLACE FUNCTION guard_local_j3_defect_binding_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    call_context TEXT;
    trusted_request_id TEXT;
BEGIN
    GET DIAGNOSTICS call_context = PG_CONTEXT;
    trusted_request_id := NULLIF(
        current_setting('app.j3_local_defect_binding_insert_id', TRUE), ''
    );
    IF trusted_request_id IS DISTINCT FROM NEW.request_id::TEXT
       OR NOT EXISTS (
            SELECT 1
            FROM regexp_split_to_table(call_context, E'\n') AS context_line
            WHERE context_line ~
                '^PL/pgSQL function (public[.])?create_local_j3_platform_defect[(][^)]*[)] line [0-9]+ at SQL statement$'
       ) THEN
        RAISE EXCEPTION 'Local J3 defect bindings may be inserted only through verified boundary'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_local_j3_defect_binding_insert
    ON agent_workspace_j3_local_defect_bindings;
CREATE TRIGGER trg_local_j3_defect_binding_insert
    BEFORE INSERT ON agent_workspace_j3_local_defect_bindings
    FOR EACH ROW EXECUTE FUNCTION guard_local_j3_defect_binding_insert();

DROP TRIGGER IF EXISTS trg_local_j3_defect_binding_update
    ON agent_workspace_j3_local_defect_bindings;
CREATE TRIGGER trg_local_j3_defect_binding_update
    BEFORE UPDATE ON agent_workspace_j3_local_defect_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_local_j3_defect_binding_delete
    ON agent_workspace_j3_local_defect_bindings;
CREATE TRIGGER trg_local_j3_defect_binding_delete
    BEFORE DELETE ON agent_workspace_j3_local_defect_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_local_j3_defect_binding_truncate
    ON agent_workspace_j3_local_defect_bindings;
CREATE TRIGGER trg_local_j3_defect_binding_truncate
    BEFORE TRUNCATE ON agent_workspace_j3_local_defect_bindings
    FOR EACH STATEMENT EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

REVOKE INSERT, UPDATE, DELETE, TRUNCATE
    ON agent_workspace_j3_local_defect_bindings FROM PUBLIC;
REVOKE ALL ON FUNCTION create_local_j3_platform_defect(
    UUID, VARCHAR, CHAR, UUID, VARCHAR, UUID, UUID, CHAR, VARCHAR,
    CHAR, CHAR, CHAR, VARCHAR, VARCHAR, TEXT, TEXT, TIMESTAMPTZ
) FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_local_j3_defect_binding_insert() FROM PUBLIC;

COMMENT ON TABLE agent_workspace_j3_local_defect_bindings IS
    'Неизменяемые точные привязки J3 к настоящим локальным задачам платформы; это не Jira.';
COMMENT ON FUNCTION create_local_j3_platform_defect IS
    'Атомарно создаёт локальную задачу платформы и её точную повторяемую J3-привязку.';
