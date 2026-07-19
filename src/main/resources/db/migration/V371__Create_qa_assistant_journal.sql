CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_qa_assistant_journal
(
    session_id             UUID                     NOT NULL,
    sequence               BIGINT                   NOT NULL,
    tenant_id              VARCHAR(120)             NOT NULL,
    project_id             UUID                     NOT NULL,
    workspace_id           UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash             CHAR(64)                 NOT NULL,
    intent                 VARCHAR(48)              NOT NULL,
    state                  VARCHAR(40)              NOT NULL,
    event_type             VARCHAR(48)              NOT NULL,
    previous_snapshot_hash CHAR(64)                 NOT NULL,
    plan_hash              CHAR(64),
    plan_status            VARCHAR(32),
    action_risk            VARCHAR(32),
    run_id                 UUID,
    run_status             VARCHAR(32),
    run_outcome            VARCHAR(32),
    run_hash               CHAR(64),
    idempotency_key        VARCHAR(160)             NOT NULL,
    command_hash           CHAR(64)                 NOT NULL,
    snapshot_hash          CHAR(64)                 NOT NULL UNIQUE,
    document_hash          CHAR(64)                 NOT NULL,
    snapshot_json          TEXT                     NOT NULL,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (session_id, sequence),
    CONSTRAINT uq_agent_qa_assistant_idempotency
        UNIQUE (scope_hash, idempotency_key),
    CONSTRAINT chk_agent_qa_assistant_sequence CHECK (sequence > 0),
    CONSTRAINT chk_agent_qa_assistant_intent CHECK (intent IN (
        'J1_REQUIREMENTS_TO_TESTS',
        'J2_CHANGE_TO_REGRESSION',
        'J3_FAILURE_TO_DEFECT',
        'J4_EXPLORATORY_UI',
        'J5_API_ACCESS_SECURITY',
        'J6_SAFE_TEST_DATA',
        'J7_RELEASE_READINESS'
    )),
    CONSTRAINT chk_agent_qa_assistant_state CHECK (state IN (
        'PLANNING', 'AWAITING_CLARIFICATION', 'READY_TO_RUN', 'RUNNING', 'FINISHED'
    )),
    CONSTRAINT chk_agent_qa_assistant_event CHECK (event_type IN (
        'SESSION_CREATED', 'PLAN_SHOWN', 'CLARIFICATION_ANSWERED',
        'RUN_STARTED', 'RUN_SYNCHRONIZED'
    )),
    CONSTRAINT chk_agent_qa_assistant_plan_status
        CHECK (plan_status IS NULL OR plan_status IN ('NEEDS_CLARIFICATION', 'READY')),
    CONSTRAINT chk_agent_qa_assistant_risk
        CHECK (action_risk IS NULL OR action_risk IN ('READ_ONLY', 'CONTROLLED_CHANGE', 'DANGEROUS')),
    CONSTRAINT chk_agent_qa_assistant_run_status
        CHECK (run_status IS NULL OR run_status IN ('RUNNING', 'FINISHED')),
    CONSTRAINT chk_agent_qa_assistant_outcome
        CHECK (run_outcome IS NULL OR run_outcome IN ('PASSED', 'FAILED', 'NOT_EVALUATED')),
    CONSTRAINT chk_agent_qa_assistant_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND previous_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND (plan_hash IS NULL OR plan_hash ~ '^[0-9a-f]{64}$')
        AND (run_hash IS NULL OR run_hash ~ '^[0-9a-f]{64}$')
        AND command_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_qa_assistant_state_shape CHECK (
        (state = 'PLANNING'
            AND event_type = 'SESSION_CREATED'
            AND plan_hash IS NULL AND plan_status IS NULL AND action_risk IS NULL
            AND run_id IS NULL AND run_status IS NULL AND run_outcome IS NULL AND run_hash IS NULL)
        OR
        (state = 'AWAITING_CLARIFICATION'
            AND event_type IN ('PLAN_SHOWN', 'CLARIFICATION_ANSWERED')
            AND plan_hash IS NOT NULL AND plan_status = 'NEEDS_CLARIFICATION'
            AND action_risk IS NOT NULL
            AND run_id IS NULL AND run_status IS NULL AND run_outcome IS NULL AND run_hash IS NULL)
        OR
        (state = 'READY_TO_RUN'
            AND event_type IN ('PLAN_SHOWN', 'CLARIFICATION_ANSWERED')
            AND plan_hash IS NOT NULL AND plan_status = 'READY'
            AND action_risk IS NOT NULL
            AND run_id IS NULL AND run_status IS NULL AND run_outcome IS NULL AND run_hash IS NULL)
        OR
        (state = 'RUNNING'
            AND event_type IN ('RUN_STARTED', 'RUN_SYNCHRONIZED')
            AND plan_hash IS NOT NULL AND plan_status = 'READY'
            AND action_risk IS NOT NULL
            AND run_id IS NOT NULL AND run_status = 'RUNNING'
            AND run_outcome IS NULL AND run_hash IS NOT NULL)
        OR
        (state = 'FINISHED'
            AND event_type = 'RUN_SYNCHRONIZED'
            AND plan_hash IS NOT NULL AND plan_status = 'READY'
            AND action_risk IS NOT NULL
            AND run_id IS NOT NULL AND run_status = 'FINISHED'
            AND run_outcome IS NOT NULL AND run_hash IS NOT NULL)
    ),
    CONSTRAINT chk_agent_qa_assistant_dangerous_approval CHECK (
        state NOT IN ('RUNNING', 'FINISHED')
        OR action_risk <> 'DANGEROUS'
        OR (
            snapshot_json::JSONB #>> '{activeRun,binding,approvalHash}' <> repeat('0', 64)
            AND snapshot_json::JSONB #>> '{activeRun,approval,approvalHash}'
                = snapshot_json::JSONB #>> '{activeRun,binding,approvalHash}'
        )
    ),
    CONSTRAINT chk_agent_qa_assistant_document_hash CHECK (
        document_hash = encode(digest(convert_to(snapshot_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_qa_assistant_document_binding CHECK (
        snapshot_json::JSONB #>> '{scope,sessionId}' = session_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,tenantId}' = tenant_id
        AND snapshot_json::JSONB #>> '{scope,projectId}' = project_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND snapshot_json::JSONB ->> 'sequence' = sequence::TEXT
        AND snapshot_json::JSONB ->> 'intent' = intent
        AND snapshot_json::JSONB ->> 'state' = state
        AND snapshot_json::JSONB ->> 'eventType' = event_type
        AND snapshot_json::JSONB ->> 'previousSnapshotHash' = previous_snapshot_hash
        AND snapshot_json::JSONB ->> 'lastIdempotencyKey' = idempotency_key
        AND snapshot_json::JSONB ->> 'lastCommandHash' = command_hash
        AND snapshot_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND (snapshot_json::JSONB #>> '{latestPlan,planHash}')
            IS NOT DISTINCT FROM plan_hash::TEXT
        AND (snapshot_json::JSONB #>> '{latestPlan,status}')
            IS NOT DISTINCT FROM plan_status
        AND (snapshot_json::JSONB #>> '{latestPlan,risk}')
            IS NOT DISTINCT FROM action_risk
        AND (snapshot_json::JSONB #>> '{activeRun,runId}')
            IS NOT DISTINCT FROM run_id::TEXT
        AND (snapshot_json::JSONB #>> '{activeRun,status}')
            IS NOT DISTINCT FROM run_status
        AND (snapshot_json::JSONB #>> '{activeRun,outcome}')
            IS NOT DISTINCT FROM run_outcome
        AND (snapshot_json::JSONB #>> '{activeRun,runHash}')
            IS NOT DISTINCT FROM run_hash::TEXT
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_qa_assistant_scope_time
    ON agent_qa_assistant_journal(scope_hash, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_qa_assistant_workspace_state
    ON agent_qa_assistant_journal(workspace_id, state, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_qa_assistant_session_idempotency
    ON agent_qa_assistant_journal(session_id, idempotency_key);

CREATE OR REPLACE FUNCTION agent_qa_assistant_transition_allowed(
    p_from_state VARCHAR,
    p_to_state VARCHAR,
    p_event_type VARCHAR
)
RETURNS BOOLEAN
LANGUAGE SQL
IMMUTABLE
AS $$
    SELECT CASE p_from_state
        WHEN 'PLANNING' THEN
            p_event_type = 'PLAN_SHOWN'
            AND p_to_state IN ('AWAITING_CLARIFICATION', 'READY_TO_RUN')
        WHEN 'AWAITING_CLARIFICATION' THEN
            p_event_type IN ('PLAN_SHOWN', 'CLARIFICATION_ANSWERED')
            AND p_to_state IN ('AWAITING_CLARIFICATION', 'READY_TO_RUN')
        WHEN 'READY_TO_RUN' THEN
            (p_event_type = 'PLAN_SHOWN'
                AND p_to_state IN ('AWAITING_CLARIFICATION', 'READY_TO_RUN'))
            OR (p_event_type = 'RUN_STARTED' AND p_to_state = 'RUNNING')
        WHEN 'RUNNING' THEN
            p_event_type = 'RUN_SYNCHRONIZED'
            AND p_to_state IN ('RUNNING', 'FINISHED')
        ELSE FALSE
    END
$$;

CREATE OR REPLACE FUNCTION append_agent_qa_assistant_journal(
    p_session_id UUID,
    p_sequence BIGINT,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_workspace_id UUID,
    p_scope_hash CHAR(64),
    p_intent VARCHAR,
    p_state VARCHAR,
    p_event_type VARCHAR,
    p_previous_hash CHAR(64),
    p_plan_hash CHAR(64),
    p_plan_status VARCHAR,
    p_action_risk VARCHAR,
    p_run_id UUID,
    p_run_status VARCHAR,
    p_run_outcome VARCHAR,
    p_run_hash CHAR(64),
    p_idempotency_key VARCHAR,
    p_command_hash CHAR(64),
    p_snapshot_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), stored_sequence BIGINT, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_qa_assistant_journal%ROWTYPE;
    current_state agent_qa_assistant_journal%ROWTYPE;
BEGIN
    IF p_session_id IS NULL OR p_sequence IS NULL OR p_project_id IS NULL
       OR p_workspace_id IS NULL OR p_scope_hash IS NULL OR p_intent IS NULL
       OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'QA assistant command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_session_id::TEXT, 371));

    SELECT item.* INTO existing
    FROM agent_qa_assistant_journal item
    WHERE item.session_id = p_session_id
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.session_id IS NOT NULL THEN
        IF existing.sequence <> p_sequence
           OR existing.tenant_id <> BTRIM(p_tenant_id)
           OR existing.project_id <> p_project_id
           OR existing.workspace_id <> p_workspace_id
           OR existing.scope_hash <> p_scope_hash
           OR existing.intent <> p_intent
           OR existing.command_hash <> p_command_hash
           OR existing.snapshot_hash <> p_snapshot_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'QA assistant idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.snapshot_hash, existing.sequence, FALSE;
        RETURN;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM agent_task_workspaces workspace
        JOIN agent_runtime_task_boards board ON board.id = workspace.task_board_id
        WHERE workspace.id = p_workspace_id
          AND board.tenant_id = BTRIM(p_tenant_id)
          AND board.project_id = p_project_id
          AND board.session_id = p_session_id
    ) THEN
        RAISE EXCEPTION 'QA assistant workspace scope is invalid' USING ERRCODE = '23514';
    END IF;

    SELECT item.* INTO current_state
    FROM agent_qa_assistant_journal item
    WHERE item.session_id = p_session_id
    ORDER BY item.sequence DESC
    LIMIT 1
    FOR SHARE;

    IF current_state.session_id IS NULL THEN
        IF p_sequence <> 1 OR p_state <> 'PLANNING'
           OR p_event_type <> 'SESSION_CREATED'
           OR p_previous_hash <> repeat('0', 64) THEN
            RAISE EXCEPTION 'QA assistant session must start from SESSION_CREATED'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        IF p_sequence <> current_state.sequence + 1
           OR p_previous_hash <> current_state.snapshot_hash
           OR p_scope_hash <> current_state.scope_hash
           OR p_tenant_id <> current_state.tenant_id
           OR p_project_id <> current_state.project_id
           OR p_workspace_id <> current_state.workspace_id
           OR p_intent <> current_state.intent
           OR p_created_at < current_state.created_at
           OR NOT agent_qa_assistant_transition_allowed(
                current_state.state, p_state, p_event_type) THEN
            RAISE EXCEPTION 'QA assistant transition, scope or predecessor is invalid'
                USING ERRCODE = '23514';
        END IF;
        IF p_event_type = 'RUN_STARTED'
           AND p_plan_hash IS DISTINCT FROM current_state.plan_hash THEN
            RAISE EXCEPTION 'QA assistant cannot run a different plan' USING ERRCODE = '23514';
        END IF;
        IF p_event_type = 'RUN_SYNCHRONIZED'
           AND (p_plan_hash IS DISTINCT FROM current_state.plan_hash
                OR p_run_id IS DISTINCT FROM current_state.run_id) THEN
            RAISE EXCEPTION 'QA assistant cannot replace an active run' USING ERRCODE = '23514';
        END IF;
    END IF;

    INSERT INTO agent_qa_assistant_journal(
        session_id, sequence, tenant_id, project_id, workspace_id, scope_hash,
        intent, state, event_type, previous_snapshot_hash,
        plan_hash, plan_status, action_risk,
        run_id, run_status, run_outcome, run_hash,
        idempotency_key, command_hash, snapshot_hash,
        document_hash, snapshot_json, created_at
    ) VALUES (
        p_session_id, p_sequence, BTRIM(p_tenant_id), p_project_id, p_workspace_id, p_scope_hash,
        p_intent, p_state, p_event_type, p_previous_hash,
        p_plan_hash, p_plan_status, p_action_risk,
        p_run_id, p_run_status, p_run_outcome, p_run_hash,
        BTRIM(p_idempotency_key), p_command_hash, p_snapshot_hash,
        p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_snapshot_hash, p_sequence, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_qa_assistant_journal_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_qa_assistant_journal_update
    ON agent_qa_assistant_journal;
CREATE TRIGGER trg_agent_qa_assistant_journal_update
    BEFORE UPDATE ON agent_qa_assistant_journal
    FOR EACH ROW EXECUTE FUNCTION reject_agent_qa_assistant_journal_mutation();

DROP TRIGGER IF EXISTS trg_agent_qa_assistant_journal_delete
    ON agent_qa_assistant_journal;
CREATE TRIGGER trg_agent_qa_assistant_journal_delete
    BEFORE DELETE ON agent_qa_assistant_journal
    FOR EACH ROW EXECUTE FUNCTION reject_agent_qa_assistant_journal_mutation();

COMMENT ON TABLE agent_qa_assistant_journal IS
    'Неизменяемый J8-журнал: область диалога, выбранное QA-намерение, показанный план и официальный ход настоящего запуска.';
