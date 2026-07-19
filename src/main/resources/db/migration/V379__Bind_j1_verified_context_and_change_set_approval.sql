ALTER TABLE agent_qa_assistant_run_bindings
    ADD COLUMN IF NOT EXISTS verified_context_json TEXT NOT NULL DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS verified_context_hash CHAR(64) NOT NULL
        DEFAULT 'c82cab9babf8a4c980493f03f693f6f0c2dca25883eae5bd9ce73bec3e95e9fa';

ALTER TABLE agent_qa_assistant_run_bindings
    DROP CONSTRAINT IF EXISTS chk_agent_qa_assistant_verified_context;
ALTER TABLE agent_qa_assistant_run_bindings
    ADD CONSTRAINT chk_agent_qa_assistant_verified_context CHECK (
        jsonb_typeof(verified_context_json::JSONB) = 'array'
        AND jsonb_array_length(verified_context_json::JSONB) <= 128
        AND verified_context_hash ~ '^[0-9a-f]{64}$'
    );

CREATE TABLE IF NOT EXISTS agent_requirement_change_set_approval_requests
(
    approval_id       UUID PRIMARY KEY,
    workspace_id      UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    journey_id        UUID                     NOT NULL REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    change_set_id     UUID                     NOT NULL REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    change_set_hash   CHAR(64)                 NOT NULL,
    tenant_id         VARCHAR(120)             NOT NULL,
    project_id        UUID                     NOT NULL,
    session_id        UUID                     NOT NULL,
    requested_by      VARCHAR(160)             NOT NULL,
    idempotency_key   VARCHAR(160)             NOT NULL,
    requested_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    request_hash      CHAR(64)                 NOT NULL,
    CONSTRAINT uq_requirement_change_set_approval_request_key UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_requirement_change_set_approval_request_hash CHECK (
        change_set_hash ~ '^[0-9a-f]{64}$' AND request_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_requirement_change_set_approval_request_expiry CHECK (expires_at > requested_at),
    CONSTRAINT chk_requirement_change_set_approval_request_actor CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
    )
);

CREATE INDEX IF NOT EXISTS idx_requirement_change_set_approval_request_change_set
    ON agent_requirement_change_set_approval_requests(change_set_id, requested_at DESC);

CREATE TABLE IF NOT EXISTS agent_requirement_change_set_approval_decisions
(
    decision_id       UUID PRIMARY KEY,
    approval_id       UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_change_set_approval_requests(approval_id) ON DELETE RESTRICT,
    decision          VARCHAR(20)              NOT NULL,
    decided_by        VARCHAR(160)             NOT NULL,
    reason_hash       CHAR(64)                 NOT NULL,
    idempotency_key   VARCHAR(160)             NOT NULL,
    decided_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash     CHAR(64)                 NOT NULL UNIQUE,
    CONSTRAINT chk_requirement_change_set_approval_decision CHECK (
        decision IN ('APPROVED', 'REJECTED')
    ),
    CONSTRAINT chk_requirement_change_set_approval_decision_hashes CHECK (
        reason_hash ~ '^[0-9a-f]{64}$' AND decision_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_requirement_change_set_approval_decision_actor CHECK (
        NULLIF(BTRIM(decided_by), '') IS NOT NULL
    )
);

CREATE OR REPLACE FUNCTION requirement_change_set_approval_request_hash(
    p_approval_id UUID,
    p_workspace_id UUID,
    p_journey_id UUID,
    p_change_set_id UUID,
    p_change_set_hash VARCHAR,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE,
    p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j1-change-set-approval-request-v1', p_approval_id::TEXT,
        p_workspace_id::TEXT, p_journey_id::TEXT, p_change_set_id::TEXT,
        LOWER(p_change_set_hash), BTRIM(p_tenant_id), p_project_id::TEXT,
        p_session_id::TEXT, BTRIM(p_requested_by), BTRIM(p_idempotency_key),
        (EXTRACT(EPOCH FROM p_requested_at)::NUMERIC(20,6))::TEXT,
        (EXTRACT(EPOCH FROM p_expires_at)::NUMERIC(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION requirement_change_set_approval_decision_hash(
    p_decision_id UUID,
    p_approval_id UUID,
    p_request_hash VARCHAR,
    p_decision VARCHAR,
    p_decided_by VARCHAR,
    p_reason_hash VARCHAR,
    p_idempotency_key VARCHAR,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j1-change-set-approval-decision-v1', p_decision_id::TEXT,
        p_approval_id::TEXT, LOWER(p_request_hash), UPPER(BTRIM(p_decision)),
        BTRIM(p_decided_by), LOWER(p_reason_hash), BTRIM(p_idempotency_key),
        (EXTRACT(EPOCH FROM p_decided_at)::NUMERIC(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION append_requirement_change_set_approval_request(
    p_approval_id UUID,
    p_workspace_id UUID,
    p_journey_id UUID,
    p_change_set_id UUID,
    p_change_set_hash VARCHAR,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_requirement_change_set_approval_requests
LANGUAGE plpgsql
AS $$
DECLARE
    journey_record agent_requirement_journeys%ROWTYPE;
    change_record agent_requirement_change_sets%ROWTYPE;
    existing_record agent_requirement_change_set_approval_requests%ROWTYPE;
    latest_state VARCHAR;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    expiry TIMESTAMP WITH TIME ZONE;
    digest_value CHAR(64);
BEGIN
    IF p_approval_id IS NULL OR p_workspace_id IS NULL OR p_journey_id IS NULL
       OR p_change_set_id IS NULL OR p_project_id IS NULL OR p_session_id IS NULL
       OR p_change_set_hash IS NULL OR p_change_set_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_requested_by), '') IS NULL OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J1 change-set approval request is incomplete' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_change_set_id::TEXT, 411));
    SELECT * INTO existing_record
    FROM agent_requirement_change_set_approval_requests request
    WHERE request.workspace_id = p_workspace_id
      AND request.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing_record.approval_id <> p_approval_id
           OR existing_record.workspace_id <> p_workspace_id
           OR existing_record.journey_id <> p_journey_id
           OR existing_record.change_set_id <> p_change_set_id
           OR existing_record.change_set_hash <> LOWER(p_change_set_hash)
           OR existing_record.tenant_id <> BTRIM(p_tenant_id)
           OR existing_record.project_id <> p_project_id
           OR existing_record.session_id <> p_session_id
           OR existing_record.requested_by <> BTRIM(p_requested_by)
           OR existing_record.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J1 change-set approval key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing_record;
        RETURN;
    END IF;

    SELECT * INTO journey_record FROM agent_requirement_journeys WHERE id = p_journey_id;
    SELECT * INTO change_record FROM agent_requirement_change_sets
    WHERE id = p_change_set_id AND journey_id = p_journey_id;
    SELECT state INTO latest_state FROM agent_requirement_journey_events
    WHERE journey_id = p_journey_id ORDER BY sequence_no DESC LIMIT 1;
    IF journey_record.id IS NULL OR change_record.id IS NULL
       OR latest_state <> 'READY_FOR_APPROVAL'
       OR journey_record.workspace_id <> p_workspace_id
       OR journey_record.tenant_id <> BTRIM(p_tenant_id)
       OR journey_record.project_id <> p_project_id
       OR journey_record.session_id <> p_session_id
       OR change_record.change_set_hash <> LOWER(p_change_set_hash) THEN
        RAISE EXCEPTION 'J1 exact change-set is absent or not ready for approval'
            USING ERRCODE = '55001';
    END IF;

    expiry := database_now + INTERVAL '30 minutes';
    digest_value := requirement_change_set_approval_request_hash(
        p_approval_id, p_workspace_id, p_journey_id, p_change_set_id,
        LOWER(p_change_set_hash), BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), database_now, expiry);
    INSERT INTO agent_requirement_change_set_approval_requests(
        approval_id, workspace_id, journey_id, change_set_id, change_set_hash,
        tenant_id, project_id, session_id, requested_by, idempotency_key,
        requested_at, expires_at, request_hash
    ) VALUES (
        p_approval_id, p_workspace_id, p_journey_id, p_change_set_id,
        LOWER(p_change_set_hash), BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), database_now, expiry,
        digest_value
    ) RETURNING * INTO existing_record;
    RETURN NEXT existing_record;
END;
$$;

CREATE OR REPLACE FUNCTION decide_requirement_change_set_approval(
    p_decision_id UUID,
    p_approval_id UUID,
    p_decision VARCHAR,
    p_decided_by VARCHAR,
    p_reason_hash VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_requirement_change_set_approval_decisions
LANGUAGE plpgsql
AS $$
DECLARE
    request_record agent_requirement_change_set_approval_requests%ROWTYPE;
    existing_record agent_requirement_change_set_approval_decisions%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    digest_value CHAR(64);
BEGIN
    IF p_decision_id IS NULL OR p_approval_id IS NULL
       OR UPPER(BTRIM(p_decision)) NOT IN ('APPROVED', 'REJECTED')
       OR NULLIF(BTRIM(p_decided_by), '') IS NULL OR LENGTH(BTRIM(p_decided_by)) > 160
       OR p_reason_hash IS NULL OR p_reason_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J1 change-set approval decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_approval_id::TEXT, 412));
    SELECT * INTO request_record FROM agent_requirement_change_set_approval_requests
    WHERE approval_id = p_approval_id;
    IF request_record.approval_id IS NULL OR request_record.expires_at <= database_now
       OR request_record.requested_by = BTRIM(p_decided_by) THEN
        RAISE EXCEPTION 'J1 change-set approval decision is forbidden or expired'
            USING ERRCODE = '42501';
    END IF;
    SELECT * INTO existing_record FROM agent_requirement_change_set_approval_decisions
    WHERE approval_id = p_approval_id;
    IF FOUND THEN
        IF existing_record.decision_id <> p_decision_id
           OR existing_record.decision <> UPPER(BTRIM(p_decision))
           OR existing_record.decided_by <> BTRIM(p_decided_by)
           OR existing_record.reason_hash <> LOWER(p_reason_hash)
           OR existing_record.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J1 change-set approval already has a different decision'
                USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing_record;
        RETURN;
    END IF;
    digest_value := requirement_change_set_approval_decision_hash(
        p_decision_id, p_approval_id, request_record.request_hash,
        UPPER(BTRIM(p_decision)), BTRIM(p_decided_by), LOWER(p_reason_hash),
        BTRIM(p_idempotency_key), database_now);
    INSERT INTO agent_requirement_change_set_approval_decisions(
        decision_id, approval_id, decision, decided_by, reason_hash,
        idempotency_key, decided_at, decision_hash
    ) VALUES (
        p_decision_id, p_approval_id, UPPER(BTRIM(p_decision)), BTRIM(p_decided_by),
        LOWER(p_reason_hash), BTRIM(p_idempotency_key), database_now, digest_value
    ) RETURNING * INTO existing_record;
    RETURN NEXT existing_record;
END;
$$;

CREATE OR REPLACE FUNCTION reject_requirement_change_set_approval_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_requirement_change_set_approval_request_append_only
    ON agent_requirement_change_set_approval_requests;
CREATE TRIGGER trg_requirement_change_set_approval_request_append_only
    BEFORE UPDATE OR DELETE ON agent_requirement_change_set_approval_requests
    FOR EACH ROW EXECUTE FUNCTION reject_requirement_change_set_approval_mutation();

DROP TRIGGER IF EXISTS trg_requirement_change_set_approval_decision_append_only
    ON agent_requirement_change_set_approval_decisions;
CREATE TRIGGER trg_requirement_change_set_approval_decision_append_only
    BEFORE UPDATE OR DELETE ON agent_requirement_change_set_approval_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_requirement_change_set_approval_mutation();

COMMENT ON COLUMN agent_qa_assistant_run_bindings.verified_context_json IS
    'Exact verified J8 context references copied into the immutable workspace run authority.';
COMMENT ON TABLE agent_requirement_change_set_approval_requests IS
    'Post-generation J1 approval requests bound to one exact prepared change set and scope.';
COMMENT ON TABLE agent_requirement_change_set_approval_decisions IS
    'Independent immutable decisions for exact J1 change-set approval requests.';
