CREATE TABLE IF NOT EXISTS agent_qa_assistant_run_bindings
(
    assistant_run_id        UUID PRIMARY KEY,
    workspace_run_id        UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    workspace_id            UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    idempotency_key         VARCHAR(160)             NOT NULL,
    scope_hash              CHAR(64)                 NOT NULL,
    intent                  VARCHAR(80)              NOT NULL,
    plan_hash               CHAR(64)                 NOT NULL,
    approval_hash           CHAR(64)                 NOT NULL,
    step_set_hash           CHAR(64)                 NOT NULL,
    binding_hash            CHAR(64)                 NOT NULL,
    ordered_step_codes_json TEXT                     NOT NULL,
    acceptance_hash         CHAR(64)                 NOT NULL,
    requested_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_qa_assistant_run_request UNIQUE (session_id, idempotency_key),
    CONSTRAINT chk_qa_assistant_run_binding_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
        AND step_set_hash ~ '^[0-9a-f]{64}$'
        AND binding_hash ~ '^[0-9a-f]{64}$'
        AND acceptance_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_qa_assistant_run_binding_key CHECK (
        NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_qa_assistant_run_binding_steps CHECK (
        jsonb_typeof(ordered_step_codes_json::JSONB) = 'array'
        AND jsonb_array_length(ordered_step_codes_json::JSONB) > 0
        AND jsonb_array_length(ordered_step_codes_json::JSONB) <= 64
    )
);

CREATE INDEX IF NOT EXISTS idx_qa_assistant_run_binding_scope
    ON agent_qa_assistant_run_bindings(tenant_id, project_id, session_id, workspace_id);

CREATE OR REPLACE FUNCTION reject_qa_assistant_run_binding_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent_qa_assistant_run_bindings is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_qa_assistant_run_binding_update
    ON agent_qa_assistant_run_bindings;
CREATE TRIGGER trg_qa_assistant_run_binding_update
    BEFORE UPDATE ON agent_qa_assistant_run_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_qa_assistant_run_binding_mutation();

DROP TRIGGER IF EXISTS trg_qa_assistant_run_binding_delete
    ON agent_qa_assistant_run_bindings;
CREATE TRIGGER trg_qa_assistant_run_binding_delete
    BEFORE DELETE ON agent_qa_assistant_run_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_qa_assistant_run_binding_mutation();

COMMENT ON TABLE agent_qa_assistant_run_bindings IS
    'Неизменяемая связь подтверждённого запуска помощника с настоящим запуском рабочего окружения.';

CREATE TABLE IF NOT EXISTS agent_qa_assistant_approval_requests
(
    approval_id     UUID PRIMARY KEY,
    workspace_id    UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    tenant_id       VARCHAR(120)             NOT NULL,
    project_id      UUID                     NOT NULL,
    session_id      UUID                     NOT NULL,
    scope_hash      CHAR(64)                 NOT NULL,
    plan_hash       CHAR(64)                 NOT NULL,
    requested_by    VARCHAR(160)             NOT NULL,
    idempotency_key VARCHAR(160)             NOT NULL,
    requested_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    request_hash    CHAR(64)                 NOT NULL,
    CONSTRAINT uq_qa_assistant_approval_request UNIQUE (session_id, idempotency_key),
    CONSTRAINT chk_qa_assistant_approval_request_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_qa_assistant_approval_request_text CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    ),
    CONSTRAINT chk_qa_assistant_approval_request_expiry CHECK (
        expires_at > requested_at
        AND expires_at <= requested_at + INTERVAL '30 minutes'
    )
);

CREATE TABLE IF NOT EXISTS agent_qa_assistant_approval_decisions
(
    decision_id     UUID PRIMARY KEY,
    approval_id     UUID                     NOT NULL UNIQUE
        REFERENCES agent_qa_assistant_approval_requests(approval_id) ON DELETE RESTRICT,
    decision        VARCHAR(20)              NOT NULL,
    decided_by      VARCHAR(160)             NOT NULL,
    reason_hash     CHAR(64)                 NOT NULL,
    idempotency_key VARCHAR(160)             NOT NULL UNIQUE,
    decided_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash   CHAR(64)                 NOT NULL,
    CONSTRAINT chk_qa_assistant_approval_decision CHECK (
        decision IN ('APPROVED', 'REJECTED')
    ),
    CONSTRAINT chk_qa_assistant_approval_decision_hashes CHECK (
        reason_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_qa_assistant_approval_decision_text CHECK (
        NULLIF(BTRIM(decided_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
    )
);

DROP TRIGGER IF EXISTS trg_qa_assistant_approval_request_update
    ON agent_qa_assistant_approval_requests;
CREATE TRIGGER trg_qa_assistant_approval_request_update
    BEFORE UPDATE OR DELETE ON agent_qa_assistant_approval_requests
    FOR EACH ROW EXECUTE FUNCTION reject_qa_assistant_run_binding_mutation();

DROP TRIGGER IF EXISTS trg_qa_assistant_approval_decision_update
    ON agent_qa_assistant_approval_decisions;
CREATE TRIGGER trg_qa_assistant_approval_decision_update
    BEFORE UPDATE OR DELETE ON agent_qa_assistant_approval_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_qa_assistant_run_binding_mutation();

CREATE OR REPLACE FUNCTION qa_assistant_approval_request_hash(
    p_approval_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_scope_hash CHAR(64),
    p_plan_hash CHAR(64),
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE,
    p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        p_approval_id::TEXT, p_workspace_id::TEXT, p_tenant_id,
        p_project_id::TEXT, p_session_id::TEXT, p_scope_hash, p_plan_hash,
        p_requested_by, p_idempotency_key, p_requested_at::TEXT,
        p_expires_at::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION qa_assistant_approval_decision_hash(
    p_decision_id UUID,
    p_approval_id UUID,
    p_request_hash CHAR(64),
    p_decision VARCHAR,
    p_decided_by VARCHAR,
    p_reason_hash CHAR(64),
    p_idempotency_key VARCHAR,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        p_decision_id::TEXT, p_approval_id::TEXT, p_request_hash,
        p_decision, p_decided_by, p_reason_hash, p_idempotency_key,
        p_decided_at::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION append_qa_assistant_approval_request(
    p_approval_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_scope_hash CHAR(64),
    p_plan_hash CHAR(64),
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_qa_assistant_approval_requests
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_qa_assistant_approval_requests%ROWTYPE;
    now_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_session_id::TEXT || ':' || BTRIM(p_idempotency_key), 375));
    SELECT request.* INTO existing
    FROM agent_qa_assistant_approval_requests request
    WHERE request.session_id = p_session_id
      AND request.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing.approval_id <> p_approval_id
           OR existing.workspace_id <> p_workspace_id
           OR existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.scope_hash <> p_scope_hash
           OR existing.plan_hash <> p_plan_hash
           OR existing.requested_by <> BTRIM(p_requested_by) THEN
            RAISE EXCEPTION 'QA assistant approval request replay mismatch'
                USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;

    INSERT INTO agent_qa_assistant_approval_requests(
        approval_id, workspace_id, tenant_id, project_id, session_id,
        scope_hash, plan_hash, requested_by, idempotency_key,
        requested_at, expires_at, request_hash
    ) VALUES (
        p_approval_id, p_workspace_id, BTRIM(p_tenant_id), p_project_id, p_session_id,
        p_scope_hash, p_plan_hash, BTRIM(p_requested_by), BTRIM(p_idempotency_key),
        now_at, now_at + INTERVAL '30 minutes',
        qa_assistant_approval_request_hash(
            p_approval_id, p_workspace_id, BTRIM(p_tenant_id)::VARCHAR, p_project_id,
            p_session_id, p_scope_hash, p_plan_hash,
            BTRIM(p_requested_by)::VARCHAR, BTRIM(p_idempotency_key)::VARCHAR, now_at,
            now_at + INTERVAL '30 minutes'
        )
    ) RETURNING * INTO existing;
    RETURN NEXT existing;
END;
$$;

CREATE OR REPLACE FUNCTION decide_qa_assistant_approval(
    p_decision_id UUID,
    p_approval_id UUID,
    p_decision VARCHAR,
    p_decided_by VARCHAR,
    p_reason_hash CHAR(64),
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_qa_assistant_approval_decisions
LANGUAGE plpgsql
AS $$
DECLARE
    request agent_qa_assistant_approval_requests%ROWTYPE;
    existing agent_qa_assistant_approval_decisions%ROWTYPE;
    now_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_approval_id::TEXT, 375));
    SELECT approval.* INTO request
    FROM agent_qa_assistant_approval_requests approval
    WHERE approval.approval_id = p_approval_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'QA assistant approval request not found' USING ERRCODE = 'P0002';
    END IF;
    IF p_decision NOT IN ('APPROVED', 'REJECTED') THEN
        RAISE EXCEPTION 'Unsupported QA assistant approval decision' USING ERRCODE = '22023';
    END IF;

    SELECT decision.* INTO existing
    FROM agent_qa_assistant_approval_decisions decision
    WHERE decision.approval_id = p_approval_id
       OR decision.idempotency_key = BTRIM(p_idempotency_key)
    ORDER BY decision.approval_id = p_approval_id DESC
    LIMIT 1;
    IF FOUND THEN
        IF existing.decision_id <> p_decision_id
           OR existing.approval_id <> p_approval_id
           OR existing.decision <> p_decision
           OR existing.decided_by <> BTRIM(p_decided_by)
           OR existing.reason_hash <> p_reason_hash
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'QA assistant approval decision replay mismatch'
                USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing;
        RETURN;
    END IF;

    IF request.expires_at <= now_at THEN
        RAISE EXCEPTION 'QA assistant approval request expired' USING ERRCODE = '55000';
    END IF;
    IF request.requested_by = BTRIM(p_decided_by) THEN
        RAISE EXCEPTION 'QA assistant dangerous action requires an independent reviewer'
            USING ERRCODE = '42501';
    END IF;

    INSERT INTO agent_qa_assistant_approval_decisions(
        decision_id, approval_id, decision, decided_by, reason_hash,
        idempotency_key, decided_at, decision_hash
    ) VALUES (
        p_decision_id, p_approval_id, p_decision, BTRIM(p_decided_by), p_reason_hash,
        BTRIM(p_idempotency_key), now_at,
        qa_assistant_approval_decision_hash(
            p_decision_id, p_approval_id, request.request_hash,
            p_decision, BTRIM(p_decided_by)::VARCHAR, p_reason_hash,
            BTRIM(p_idempotency_key)::VARCHAR, now_at
        )
    ) RETURNING * INTO existing;
    RETURN NEXT existing;
END;
$$;

COMMENT ON TABLE agent_qa_assistant_approval_requests IS
    'Неизменяемые запросы независимого подтверждения опасного запуска J8.';
COMMENT ON TABLE agent_qa_assistant_approval_decisions IS
    'Неизменяемые решения независимого проверяющего по опасному запуску J8.';
