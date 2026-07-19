ALTER TABLE agent_runtime_tasks
    DROP CONSTRAINT IF EXISTS chk_agent_runtime_tasks_status;

ALTER TABLE agent_runtime_tasks
    ADD CONSTRAINT chk_agent_runtime_tasks_status
        CHECK (status IN (
            'QUEUED', 'CLAIMED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'BLOCKED',
            'CANCELLED', 'TIMED_OUT', 'SKIPPED'
        )) NOT VALID;

CREATE TABLE IF NOT EXISTS agent_task_workspace_runs
(
    id               UUID PRIMARY KEY,
    workspace_id     UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id         UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    route_id         UUID                     NOT NULL,
    route_journey    VARCHAR(80)              NOT NULL,
    route_schema_version INTEGER              NOT NULL,
    route_definition_id VARCHAR(160)           NOT NULL,
    route_definition_version INTEGER          NOT NULL,
    route_definition_hash CHAR(64)             NOT NULL,
    route_snapshot_hash CHAR(64)               NOT NULL,
    route_snapshot_json TEXT                   NOT NULL,
    runtime_mode_id VARCHAR(80)                NOT NULL,
    runtime_mode_fingerprint VARCHAR(120)      NOT NULL,
    runtime_profile_hash CHAR(64)              NOT NULL,
    runtime_profile_json TEXT                  NOT NULL,
    idempotency_key  VARCHAR(160)             NOT NULL,
    plan_hash        CHAR(64)                 NOT NULL,
    plan_json        TEXT                     NOT NULL,
    tenant_id        VARCHAR(120)             NOT NULL,
    project_id       UUID                     NOT NULL,
    session_id       UUID                     NOT NULL,
    created_by       VARCHAR(160)             NOT NULL,
    deadline_at      TIMESTAMP WITH TIME ZONE,
    started_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_task_workspace_runs_request UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_task_workspace_runs_hashes CHECK (
        plan_hash ~ '^[0-9a-f]{64}$'
        AND route_definition_hash ~ '^[0-9a-f]{64}$'
        AND route_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND runtime_profile_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_task_workspace_runs_route_versions CHECK (
        route_schema_version > 0 AND route_definition_version > 0
    ),
    CONSTRAINT chk_agent_task_workspace_runs_idempotency CHECK (NULLIF(BTRIM(idempotency_key), '') IS NOT NULL),
    CONSTRAINT chk_agent_task_workspace_runs_actor CHECK (NULLIF(BTRIM(created_by), '') IS NOT NULL),
    CONSTRAINT chk_agent_task_workspace_runs_deadline CHECK (deadline_at IS NULL OR deadline_at > started_at)
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_run_steps
(
    id                    UUID PRIMARY KEY,
    run_id                UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_key              VARCHAR(120)             NOT NULL,
    queue_task_id         UUID                     NOT NULL UNIQUE,
    capability_id         VARCHAR(160)             NOT NULL,
    capability_version    VARCHAR(80)              NOT NULL,
    capability_type       VARCHAR(40)              NOT NULL,
    assigned_agent        VARCHAR(160)             NOT NULL,
    capability_profile    VARCHAR(40)              NOT NULL,
    input_payload_json    TEXT                     NOT NULL,
    input_hash            CHAR(64)                 NOT NULL,
    trace_id              VARCHAR(160),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_task_workspace_run_steps_key UNIQUE (run_id, step_key),
    CONSTRAINT uq_agent_task_workspace_run_steps_identity UNIQUE (run_id, id),
    CONSTRAINT chk_agent_task_workspace_run_steps_input_hash CHECK (input_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_task_workspace_run_steps_key CHECK (step_key ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,119}$'),
    CONSTRAINT chk_agent_task_workspace_run_steps_capability CHECK (NULLIF(BTRIM(capability_id), '') IS NOT NULL),
    CONSTRAINT chk_agent_task_workspace_run_steps_version CHECK (NULLIF(BTRIM(capability_version), '') IS NOT NULL),
    CONSTRAINT chk_agent_task_workspace_run_steps_type CHECK (
        capability_type IN ('RUNTIME_ACTION', 'SYSTEM_AGENT', 'TOOL_AGENT', 'CUSTOM_AGENT', 'SKILL', 'PIPELINE', 'RAG')
    ),
    CONSTRAINT chk_agent_task_workspace_run_steps_profile CHECK (
        capability_profile IN ('CHAT', 'AGENT', 'TMS', 'CI_CD', 'ADMIN', 'TASK_WORKER', 'WEBHOOK_SAFE')
    )
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_run_step_dependencies
(
    run_id                UUID                     NOT NULL,
    step_id               UUID                     NOT NULL,
    depends_on_step_id    UUID                     NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (run_id, step_id, depends_on_step_id),
    CONSTRAINT fk_workspace_step_dependency_child
        FOREIGN KEY (run_id, step_id)
            REFERENCES agent_task_workspace_run_steps(run_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_workspace_step_dependency_parent
        FOREIGN KEY (run_id, depends_on_step_id)
            REFERENCES agent_task_workspace_run_steps(run_id, id) ON DELETE RESTRICT,
    CONSTRAINT chk_workspace_step_dependency_not_self CHECK (step_id <> depends_on_step_id)
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_execution_artifacts
(
    artifact_id      UUID PRIMARY KEY,
    workspace_id     UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id         UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    run_id           UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id          UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id          UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id        VARCHAR(120)             NOT NULL,
    project_id       UUID                     NOT NULL,
    session_id       UUID                     NOT NULL,
    artifact_type    VARCHAR(160)             NOT NULL,
    content_hash     CHAR(64)                 NOT NULL,
    content_size     BIGINT                   NOT NULL,
    payload_json     TEXT                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_execution_artifact_content UNIQUE (task_id, artifact_type, content_hash),
    CONSTRAINT chk_workspace_execution_artifact_hash CHECK (
        content_hash ~ '^[0-9a-f]{64}$'
        AND content_hash = encode(digest(convert_to(payload_json, 'UTF8'), 'sha256'), 'hex')
        AND jsonb_typeof(payload_json::JSONB) = 'object'
    ),
    CONSTRAINT chk_workspace_execution_artifact_size CHECK (
        content_size >= 0
        AND content_size = octet_length(convert_to(payload_json, 'UTF8'))
        AND content_size <= 1048576
    ),
    CONSTRAINT chk_workspace_execution_artifact_type CHECK (
        artifact_type ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_step_receipts
(
    receipt_id                 UUID PRIMARY KEY,
    run_id                     UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id                    UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    task_id                    UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    board_id                   UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    worker_id                  VARCHAR(160)             NOT NULL,
    fencing_token              BIGINT                   NOT NULL,
    capability_id              VARCHAR(160)             NOT NULL,
    capability_version         VARCHAR(80)              NOT NULL,
    input_hash                 CHAR(64)                 NOT NULL,
    output_hash                CHAR(64)                 NOT NULL,
    outcome                    VARCHAR(40)              NOT NULL,
    exit_code                  INTEGER                  NOT NULL,
    artifacts_json             TEXT                     NOT NULL,
    verifier_id                VARCHAR(160)             NOT NULL,
    verification_evidence_hash CHAR(64)                 NOT NULL,
    verified_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    receipt_digest             CHAR(64)                 NOT NULL,
    receipt_json               TEXT                     NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_task_workspace_step_receipts_step UNIQUE (step_id),
    CONSTRAINT chk_agent_task_workspace_step_receipts_hashes CHECK (
        input_hash ~ '^[0-9a-f]{64}$'
        AND output_hash ~ '^[0-9a-f]{64}$'
        AND verification_evidence_hash ~ '^[0-9a-f]{64}$'
        AND receipt_digest ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_task_workspace_step_receipts_outcome CHECK (
        outcome IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
    ),
    CONSTRAINT chk_agent_task_workspace_step_receipts_success_exit CHECK (
        (outcome = 'SUCCEEDED' AND exit_code = 0) OR outcome <> 'SUCCEEDED'
    )
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_step_events
(
    sequence_no     BIGSERIAL PRIMARY KEY,
    event_id        UUID                     NOT NULL UNIQUE,
    run_id          UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    step_id         UUID REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    event_type      VARCHAR(80)              NOT NULL,
    run_status      VARCHAR(40),
    step_status     VARCHAR(40),
    receipt_id      UUID REFERENCES agent_task_workspace_step_receipts(receipt_id) ON DELETE RESTRICT,
    details_json    TEXT                     NOT NULL DEFAULT '{}',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_task_workspace_step_events_target CHECK (
        (step_id IS NULL AND run_status IS NOT NULL AND step_status IS NULL)
        OR (step_id IS NOT NULL AND run_status IS NULL AND step_status IS NOT NULL)
    ),
    CONSTRAINT chk_agent_task_workspace_step_events_run_status CHECK (
        run_status IS NULL OR run_status IN (
            'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED'
        )
    ),
    CONSTRAINT chk_agent_task_workspace_step_events_step_status CHECK (
        step_status IS NULL OR step_status IN (
            'BLOCKED', 'QUEUED', 'CLAIMED', 'RUNNING', 'SUCCEEDED', 'FAILED',
            'CANCELLED', 'TIMED_OUT', 'SKIPPED'
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_task_workspace_step_terminal_event
    ON agent_task_workspace_step_events(step_id)
    WHERE step_id IS NOT NULL
      AND step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED');

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_task_workspace_run_terminal_event
    ON agent_task_workspace_step_events(run_id)
    WHERE step_id IS NULL
      AND run_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED');

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_step_events_run_sequence
    ON agent_task_workspace_step_events(run_id, sequence_no);

CREATE TABLE IF NOT EXISTS agent_task_workspace_completion_outbox
(
    event_id        UUID PRIMARY KEY,
    run_id          UUID                     NOT NULL UNIQUE REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    workspace_id    UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id        UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    event_type      VARCHAR(80)              NOT NULL,
    payload_hash    CHAR(64)                 NOT NULL,
    payload_json    TEXT                     NOT NULL,
    available_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    dispatched_at   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_task_workspace_completion_outbox_hash CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_task_workspace_completion_outbox_type CHECK (event_type = 'WORKSPACE_RUN_COMPLETED')
);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_completion_outbox_pending
    ON agent_task_workspace_completion_outbox(available_at, created_at)
    WHERE dispatched_at IS NULL;

CREATE TABLE IF NOT EXISTS agent_task_workspace_completion_inbox
(
    event_id        UUID PRIMARY KEY,
    run_id          UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    workspace_id    UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    board_id        UUID                     NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    event_type      VARCHAR(80)              NOT NULL,
    payload_hash    CHAR(64)                 NOT NULL,
    payload_json    TEXT                     NOT NULL,
    received_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    available_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    claim_owner     VARCHAR(160),
    claim_token     UUID,
    claim_until     TIMESTAMP WITH TIME ZONE,
    attempt_count   INTEGER                  NOT NULL DEFAULT 0,
    last_error      TEXT,
    processed_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_task_workspace_completion_inbox_hash CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_task_workspace_completion_inbox_claim CHECK (
        (claim_owner IS NULL AND claim_token IS NULL AND claim_until IS NULL)
        OR (claim_owner IS NOT NULL AND claim_token IS NOT NULL AND claim_until IS NOT NULL)
    ),
    CONSTRAINT chk_agent_task_workspace_completion_inbox_attempt CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_completion_inbox_recovery
    ON agent_task_workspace_completion_inbox(available_at, received_at)
    WHERE processed_at IS NULL;

CREATE OR REPLACE FUNCTION reject_agent_task_workspace_execution_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DO $$
DECLARE
    table_name TEXT;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'agent_task_workspace_runs',
        'agent_task_workspace_run_steps',
        'agent_task_workspace_run_step_dependencies',
        'agent_task_workspace_execution_artifacts',
        'agent_task_workspace_step_receipts',
        'agent_task_workspace_step_events'
    ]
    LOOP
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS trg_workspace_execution_append_only_update ON %I', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER trg_workspace_execution_append_only_update BEFORE UPDATE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation()',
            table_name
        );
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS trg_workspace_execution_append_only_delete ON %I', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER trg_workspace_execution_append_only_delete BEFORE DELETE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_agent_task_workspace_execution_mutation()',
            table_name
        );
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION guard_agent_task_workspace_outbox_payload()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'workspace completion outbox cannot be deleted' USING ERRCODE = '23514';
    END IF;
    IF OLD.event_id <> NEW.event_id
       OR OLD.run_id <> NEW.run_id
       OR OLD.workspace_id <> NEW.workspace_id
       OR OLD.board_id <> NEW.board_id
       OR OLD.event_type <> NEW.event_type
       OR OLD.payload_hash <> NEW.payload_hash
       OR OLD.payload_json <> NEW.payload_json
       OR OLD.created_at <> NEW.created_at THEN
        RAISE EXCEPTION 'workspace completion outbox payload is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_task_workspace_completion_outbox_guard
    ON agent_task_workspace_completion_outbox;
CREATE TRIGGER trg_agent_task_workspace_completion_outbox_guard
    BEFORE UPDATE OR DELETE ON agent_task_workspace_completion_outbox
    FOR EACH ROW EXECUTE FUNCTION guard_agent_task_workspace_outbox_payload();

CREATE OR REPLACE FUNCTION guard_agent_task_workspace_inbox_payload()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'workspace completion inbox cannot be deleted' USING ERRCODE = '23514';
    END IF;
    IF OLD.event_id <> NEW.event_id
       OR OLD.run_id <> NEW.run_id
       OR OLD.workspace_id <> NEW.workspace_id
       OR OLD.board_id <> NEW.board_id
       OR OLD.event_type <> NEW.event_type
       OR OLD.payload_hash <> NEW.payload_hash
       OR OLD.payload_json <> NEW.payload_json
       OR OLD.received_at <> NEW.received_at THEN
        RAISE EXCEPTION 'workspace completion inbox payload is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_task_workspace_completion_inbox_guard
    ON agent_task_workspace_completion_inbox;
CREATE TRIGGER trg_agent_task_workspace_completion_inbox_guard
    BEFORE UPDATE OR DELETE ON agent_task_workspace_completion_inbox
    FOR EACH ROW EXECUTE FUNCTION guard_agent_task_workspace_inbox_payload();

CREATE OR REPLACE FUNCTION start_agent_task_workspace_run(
    p_run_id UUID,
    p_workspace_id UUID,
    p_route_id UUID,
    p_route_journey VARCHAR,
    p_route_schema_version INTEGER,
    p_route_definition_id VARCHAR,
    p_route_definition_version INTEGER,
    p_route_definition_hash VARCHAR,
    p_route_snapshot_hash VARCHAR,
    p_runtime_mode_id VARCHAR,
    p_runtime_mode_fingerprint VARCHAR,
    p_runtime_profile_hash VARCHAR,
    p_idempotency_key VARCHAR,
    p_plan_hash VARCHAR,
    p_plan_json TEXT,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_created_by VARCHAR,
    p_deadline_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(run_id UUID, created_new BOOLEAN, queued_task_ids JSONB)
LANGUAGE plpgsql
AS $$
DECLARE
    workspace_record agent_task_workspaces%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    existing_record agent_task_workspace_runs%ROWTYPE;
    plan JSONB;
    route_snapshot JSONB;
    runtime_profile JSONB;
    affected_rows INTEGER;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_run_id IS NULL OR p_workspace_id IS NULL OR p_route_id IS NULL
       OR p_project_id IS NULL OR p_session_id IS NULL
       OR p_run_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_workspace_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_route_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_project_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR p_session_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR NULLIF(BTRIM(p_route_journey), '') IS NULL OR LENGTH(BTRIM(p_route_journey)) > 80
       OR p_route_schema_version IS NULL OR p_route_schema_version < 1
       OR NULLIF(BTRIM(p_route_definition_id), '') IS NULL OR LENGTH(BTRIM(p_route_definition_id)) > 160
       OR p_route_definition_version IS NULL OR p_route_definition_version < 1
       OR p_route_definition_hash IS NULL OR p_route_definition_hash !~ '^[0-9a-f]{64}$'
       OR p_route_snapshot_hash IS NULL OR p_route_snapshot_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_runtime_mode_id), '') IS NULL OR LENGTH(BTRIM(p_runtime_mode_id)) > 80
       OR NULLIF(BTRIM(p_runtime_mode_fingerprint), '') IS NULL
       OR LENGTH(BTRIM(p_runtime_mode_fingerprint)) > 120
       OR p_runtime_profile_hash IS NULL OR p_runtime_profile_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120
       OR NULLIF(BTRIM(p_created_by), '') IS NULL OR LENGTH(BTRIM(p_created_by)) > 160
       OR p_plan_hash IS NULL OR p_plan_hash !~ '^[0-9a-f]{64}$'
       OR p_plan_json IS NULL OR octet_length(p_plan_json) > 1048576
       OR encode(digest(convert_to(p_plan_json, 'UTF8'), 'sha256'), 'hex') <> p_plan_hash
       OR (p_deadline_at IS NOT NULL AND p_deadline_at <= database_now) THEN
        RAISE EXCEPTION 'Workspace run command is incomplete or has an invalid digest/deadline'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_workspace_id::TEXT || ':' || p_idempotency_key, 359));

    SELECT * INTO existing_record
    FROM agent_task_workspace_runs existing
    WHERE existing.workspace_id = p_workspace_id
      AND existing.idempotency_key = BTRIM(p_idempotency_key);

    IF FOUND THEN
        IF existing_record.route_id <> p_route_id
           OR existing_record.route_journey <> BTRIM(p_route_journey)
           OR existing_record.route_schema_version <> p_route_schema_version
           OR existing_record.route_definition_id <> BTRIM(p_route_definition_id)
           OR existing_record.route_definition_version <> p_route_definition_version
           OR existing_record.route_definition_hash <> p_route_definition_hash
           OR existing_record.route_snapshot_hash <> p_route_snapshot_hash
           OR existing_record.runtime_mode_id <> BTRIM(p_runtime_mode_id)
           OR existing_record.runtime_mode_fingerprint <> BTRIM(p_runtime_mode_fingerprint)
           OR existing_record.runtime_profile_hash <> p_runtime_profile_hash
           OR existing_record.plan_hash <> p_plan_hash
           OR existing_record.tenant_id <> BTRIM(p_tenant_id)
           OR existing_record.project_id <> p_project_id
           OR existing_record.session_id <> p_session_id
           OR existing_record.created_by <> BTRIM(p_created_by)
           OR existing_record.deadline_at IS DISTINCT FROM p_deadline_at THEN
            RAISE EXCEPTION 'Workspace run idempotency key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY
        SELECT existing_record.id,
               FALSE,
               COALESCE(jsonb_agg(step.queue_task_id::TEXT ORDER BY step.step_key), '[]'::JSONB)
        FROM agent_task_workspace_run_steps step
        JOIN agent_runtime_tasks task ON task.id = step.queue_task_id
        WHERE step.run_id = existing_record.id
          AND NOT EXISTS (
              SELECT 1
              FROM agent_task_workspace_run_step_dependencies dependency
              WHERE dependency.run_id = existing_record.id
                AND dependency.step_id = step.id
          );
        RETURN;
    END IF;

    SELECT * INTO workspace_record
    FROM agent_task_workspaces workspace
    WHERE workspace.id = p_workspace_id
    FOR UPDATE;
    IF NOT FOUND OR workspace_record.task_board_id IS NULL
       OR workspace_record.status <> 'READY' THEN
        RAISE EXCEPTION 'Workspace is unavailable or has no bound task board'
            USING ERRCODE = '55000';
    END IF;

    IF workspace_record.agent_route_id IS DISTINCT FROM p_route_id
       OR workspace_record.route_integrity_status <> 'VERIFIED'
       OR workspace_record.route_status IS NULL
       OR workspace_record.route_status NOT IN ('RECOMMENDED', 'FROZEN')
       OR workspace_record.route_journey IS DISTINCT FROM BTRIM(p_route_journey)
       OR workspace_record.route_schema_version IS DISTINCT FROM p_route_schema_version
       OR workspace_record.route_definition_id IS DISTINCT FROM BTRIM(p_route_definition_id)
       OR workspace_record.route_definition_version IS DISTINCT FROM p_route_definition_version
       OR workspace_record.route_definition_hash IS DISTINCT FROM p_route_definition_hash
       OR NULLIF(BTRIM(workspace_record.agent_route_json), '') IS NULL
       OR octet_length(workspace_record.agent_route_json) > 1048576
       OR encode(digest(convert_to(workspace_record.agent_route_json, 'UTF8'), 'sha256'), 'hex')
            <> p_route_snapshot_hash THEN
        RAISE EXCEPTION 'Workspace route is unverified, changed, or not launchable'
            USING ERRCODE = 'P4201';
    END IF;

    BEGIN
        route_snapshot := workspace_record.agent_route_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace route snapshot is not valid JSON'
            USING ERRCODE = 'P4201';
    END;
    IF jsonb_typeof(route_snapshot) IS DISTINCT FROM 'object'
       OR route_snapshot->>'routeId' IS DISTINCT FROM p_route_id::TEXT
       OR route_snapshot->>'workspaceId' IS DISTINCT FROM p_workspace_id::TEXT
       OR UPPER(coalesce(route_snapshot->>'status', '')) IS DISTINCT FROM workspace_record.route_status
       OR jsonb_typeof(route_snapshot->'definition') IS DISTINCT FROM 'object'
       OR route_snapshot->'definition'->>'integrity' IS DISTINCT FROM 'VERIFIED'
       OR route_snapshot->'definition'->>'journey' IS DISTINCT FROM BTRIM(p_route_journey)
       OR route_snapshot->'definition'->>'schemaVersion' IS DISTINCT FROM p_route_schema_version::TEXT
       OR route_snapshot->'definition'->>'definitionId' IS DISTINCT FROM BTRIM(p_route_definition_id)
       OR route_snapshot->'definition'->>'definitionVersion' IS DISTINCT FROM p_route_definition_version::TEXT
       OR route_snapshot->'definition'->>'definitionHash' IS DISTINCT FROM p_route_definition_hash
       OR jsonb_typeof(route_snapshot->'steps') IS DISTINCT FROM 'array'
       OR jsonb_array_length(route_snapshot->'steps') NOT BETWEEN 1 AND 256
       OR route_snapshot->'environment'->'profileCompatible' IS DISTINCT FROM 'true'::JSONB
       OR route_snapshot->'completionGate'->'profileCompatible' IS DISTINCT FROM 'true'::JSONB THEN
        RAISE EXCEPTION 'Workspace route snapshot identity or compatibility gate differs'
            USING ERRCODE = 'P4201';
    END IF;

    IF workspace_record.runtime_profile_status <> 'FROZEN'
       OR workspace_record.runtime_mode_id IS DISTINCT FROM BTRIM(p_runtime_mode_id)
       OR workspace_record.runtime_mode_fingerprint IS DISTINCT FROM BTRIM(p_runtime_mode_fingerprint)
       OR NULLIF(BTRIM(workspace_record.runtime_profile_json), '') IS NULL
       OR octet_length(workspace_record.runtime_profile_json) > 1048576
       OR encode(digest(convert_to(workspace_record.runtime_profile_json, 'UTF8'), 'sha256'), 'hex')
            <> p_runtime_profile_hash THEN
        RAISE EXCEPTION 'Workspace frozen runtime profile differs from the requested profile'
            USING ERRCODE = 'P4202';
    END IF;

    BEGIN
        runtime_profile := workspace_record.runtime_profile_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace frozen runtime profile is not valid JSON'
            USING ERRCODE = 'P4202';
    END;
    IF jsonb_typeof(runtime_profile) IS DISTINCT FROM 'object'
       OR runtime_profile->>'runtimeModeId' IS DISTINCT FROM BTRIM(p_runtime_mode_id)
       OR runtime_profile->>'fingerprint' IS DISTINCT FROM BTRIM(p_runtime_mode_fingerprint)
       OR jsonb_typeof(runtime_profile->'allowedAgentIds') IS DISTINCT FROM 'array'
       OR jsonb_typeof(runtime_profile->'allowedCapabilityTypes') IS DISTINCT FROM 'array' THEN
        RAISE EXCEPTION 'Workspace frozen runtime profile has an unsupported shape'
            USING ERRCODE = 'P4202';
    END IF;

    SELECT * INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = workspace_record.task_board_id
    FOR SHARE;
    IF NOT FOUND
       OR NULLIF(BTRIM(board_record.tenant_id), '') IS NULL
       OR board_record.project_id IS NULL
       OR board_record.session_id IS NULL
       OR NULLIF(BTRIM(board_record.workspace_id), '') IS NULL
       OR board_record.workspace_id <> p_workspace_id::TEXT
       OR board_record.tenant_id <> BTRIM(p_tenant_id)
       OR board_record.project_id <> p_project_id
       OR board_record.session_id <> p_session_id THEN
        RAISE EXCEPTION 'Workspace task board scope is absent or different'
            USING ERRCODE = '42501';
    END IF;

    BEGIN
        plan := p_plan_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace execution plan is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(plan) IS DISTINCT FROM 'object'
       OR plan->>'schemaVersion' <> '1.0'
       OR jsonb_typeof(plan->'route') IS DISTINCT FROM 'object'
       OR jsonb_typeof(plan->'frozenProfile') IS DISTINCT FROM 'object'
       OR jsonb_typeof(plan->'steps') IS DISTINCT FROM 'array'
       OR jsonb_array_length(plan->'steps') NOT BETWEEN 1 AND 256
       OR EXISTS (
            SELECT 1 FROM jsonb_object_keys(plan) AS field(name)
            WHERE field.name NOT IN ('schemaVersion', 'route', 'frozenProfile', 'steps')
       ) THEN
        RAISE EXCEPTION 'Workspace execution plan has an unsupported shape'
            USING ERRCODE = '22023';
    END IF;

    IF NOT (plan->'route' ?& ARRAY[
            'routeId', 'journey', 'schemaVersion', 'definitionId', 'definitionVersion',
            'definitionHash', 'snapshotHash'
       ])
       OR EXISTS (
            SELECT 1 FROM jsonb_object_keys(plan->'route') AS field(name)
            WHERE field.name NOT IN (
                'routeId', 'journey', 'schemaVersion', 'definitionId', 'definitionVersion',
                'definitionHash', 'snapshotHash'
            )
       )
       OR plan->'route'->>'routeId' IS DISTINCT FROM p_route_id::TEXT
       OR plan->'route'->>'journey' IS DISTINCT FROM BTRIM(p_route_journey)
       OR plan->'route'->>'schemaVersion' IS DISTINCT FROM p_route_schema_version::TEXT
       OR plan->'route'->>'definitionId' IS DISTINCT FROM BTRIM(p_route_definition_id)
       OR plan->'route'->>'definitionVersion' IS DISTINCT FROM p_route_definition_version::TEXT
       OR plan->'route'->>'definitionHash' IS DISTINCT FROM p_route_definition_hash
       OR plan->'route'->>'snapshotHash' IS DISTINCT FROM p_route_snapshot_hash THEN
        RAISE EXCEPTION 'Workspace execution plan route binding differs from the frozen route'
            USING ERRCODE = 'P4201';
    END IF;

    IF NOT (plan->'frozenProfile' ?& ARRAY[
            'runtimeModeId', 'runtimeModeFingerprint', 'profileHash'
       ])
       OR EXISTS (
            SELECT 1 FROM jsonb_object_keys(plan->'frozenProfile') AS field(name)
            WHERE field.name NOT IN ('runtimeModeId', 'runtimeModeFingerprint', 'profileHash')
       )
       OR plan->'frozenProfile'->>'runtimeModeId' IS DISTINCT FROM BTRIM(p_runtime_mode_id)
       OR plan->'frozenProfile'->>'runtimeModeFingerprint' IS DISTINCT FROM BTRIM(p_runtime_mode_fingerprint)
       OR plan->'frozenProfile'->>'profileHash' IS DISTINCT FROM p_runtime_profile_hash THEN
        RAISE EXCEPTION 'Workspace execution plan profile binding differs from the frozen profile'
            USING ERRCODE = 'P4202';
    END IF;

    BEGIN
        IF EXISTS (
            SELECT 1
            FROM jsonb_array_elements(plan->'steps') step(value)
            WHERE jsonb_typeof(step.value) IS DISTINCT FROM 'object'
               OR NOT (step.value ?& ARRAY[
                    'stepId', 'stepKey', 'queueTaskId', 'dependsOnStepIds',
                    'capabilityId', 'capabilityVersion', 'capabilityType', 'assignedAgent',
                    'capabilityProfile', 'inputJson', 'inputHash', 'traceId'
               ])
               OR jsonb_typeof(step.value->'dependsOnStepIds') IS DISTINCT FROM 'array'
               OR step.value->>'inputJson' IS NULL
               OR jsonb_typeof((step.value->>'inputJson')::JSONB) IS DISTINCT FROM 'object'
               OR step.value->>'inputHash' IS NULL
               OR LOWER(step.value->>'inputHash') !~ '^[0-9a-f]{64}$'
               OR encode(digest(convert_to(step.value->>'inputJson', 'UTF8'), 'sha256'), 'hex')
                    <> LOWER(step.value->>'inputHash')
               OR EXISTS (
                    SELECT 1 FROM jsonb_object_keys(step.value) AS field(name)
                    WHERE field.name NOT IN (
                        'stepId', 'stepKey', 'queueTaskId', 'dependsOnStepIds',
                        'capabilityId', 'capabilityVersion', 'capabilityType', 'assignedAgent',
                        'capabilityProfile', 'inputJson', 'inputHash', 'traceId'
                    )
               )
        ) THEN
            RAISE EXCEPTION 'Workspace execution step is incomplete, unknown, or has invalid input hash'
                USING ERRCODE = '22023';
        END IF;
    EXCEPTION
        WHEN SQLSTATE '22023' THEN
            RAISE;
        WHEN OTHERS THEN
            RAISE EXCEPTION 'Workspace execution step contains invalid nested JSON'
                USING ERRCODE = '22023';
    END;

    IF (SELECT COUNT(*) FROM jsonb_array_elements(plan->'steps')) <>
       (SELECT COUNT(DISTINCT value->>'stepId') FROM jsonb_array_elements(plan->'steps') step(value))
       OR (SELECT COUNT(*) FROM jsonb_array_elements(plan->'steps')) <>
          (SELECT COUNT(DISTINCT value->>'stepKey') FROM jsonb_array_elements(plan->'steps') step(value))
       OR (SELECT COUNT(*) FROM jsonb_array_elements(plan->'steps')) <>
          (SELECT COUNT(DISTINCT value->>'queueTaskId') FROM jsonb_array_elements(plan->'steps') step(value)) THEN
        RAISE EXCEPTION 'Workspace execution plan contains duplicate step or task identities'
            USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(plan->'steps') step(value)
        WHERE value->>'stepId' IS NULL
           OR value->>'stepId' !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
           OR value->>'queueTaskId' IS NULL
           OR value->>'queueTaskId' !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
           OR value->>'stepId' = '00000000-0000-0000-0000-000000000000'
           OR value->>'queueTaskId' = '00000000-0000-0000-0000-000000000000'
           OR value->>'stepKey' IS NULL
           OR value->>'stepKey' !~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,119}$'
           OR NULLIF(BTRIM(value->>'capabilityId'), '') IS NULL
           OR LENGTH(value->>'capabilityId') > 160
           OR NULLIF(BTRIM(value->>'capabilityVersion'), '') IS NULL
           OR LENGTH(value->>'capabilityVersion') > 80
           OR value->>'capabilityType' IS NULL
           OR value->>'capabilityType' NOT IN (
                'RUNTIME_ACTION', 'SYSTEM_AGENT', 'TOOL_AGENT', 'CUSTOM_AGENT', 'SKILL', 'PIPELINE', 'RAG'
           )
           OR NULLIF(BTRIM(value->>'assignedAgent'), '') IS NULL
           OR LENGTH(value->>'assignedAgent') > 160
           OR value->>'capabilityProfile' IS NULL
           OR value->>'capabilityProfile' NOT IN (
                'CHAT', 'AGENT', 'TMS', 'CI_CD', 'ADMIN', 'TASK_WORKER', 'WEBHOOK_SAFE'
           )
           OR EXISTS (
                SELECT 1
                FROM jsonb_array_elements_text(value->'dependsOnStepIds') dependency(id)
                WHERE dependency.id !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                   OR dependency.id = '00000000-0000-0000-0000-000000000000'
           )
           OR value->'dependsOnStepIds' ? (value->>'stepId')
           OR jsonb_array_length(value->'dependsOnStepIds') <>
                (SELECT COUNT(DISTINCT dependency.id)
                 FROM jsonb_array_elements_text(value->'dependsOnStepIds') dependency(id))
    ) THEN
        RAISE EXCEPTION 'Workspace execution plan contains an invalid typed step'
            USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(plan->'steps') step(value)
        CROSS JOIN LATERAL jsonb_array_elements_text(step.value->'dependsOnStepIds') dependency(id)
        WHERE NOT EXISTS (
            SELECT 1
            FROM jsonb_array_elements(plan->'steps') parent(value)
            WHERE parent.value->>'stepId' = dependency.id
        )
    ) THEN
        RAISE EXCEPTION 'Workspace execution plan dependency is outside the plan'
            USING ERRCODE = '22023';
    END IF;

    IF jsonb_array_length(route_snapshot->'steps') <> jsonb_array_length(plan->'steps')
       OR (SELECT COUNT(DISTINCT value->>'stepId')
           FROM jsonb_array_elements(route_snapshot->'steps') route_step(value))
          <> jsonb_array_length(route_snapshot->'steps')
       OR EXISTS (
            SELECT 1
            FROM jsonb_array_elements(plan->'steps') plan_step(value)
            LEFT JOIN LATERAL (
                SELECT route_step.value
                FROM jsonb_array_elements(route_snapshot->'steps') route_step(value)
                WHERE route_step.value->>'stepId' = plan_step.value->>'stepKey'
            ) frozen_step ON TRUE
            WHERE frozen_step.value IS NULL
               OR frozen_step.value->>'agentId' IS DISTINCT FROM plan_step.value->>'assignedAgent'
               OR frozen_step.value->>'status' IS DISTINCT FROM 'PENDING'
               OR frozen_step.value->>'runtimeModeId' IS DISTINCT FROM BTRIM(p_runtime_mode_id)
               OR frozen_step.value->>'runtimeModeFingerprint'
                    IS DISTINCT FROM BTRIM(p_runtime_mode_fingerprint)
               OR frozen_step.value->'workerScope'->>'workspaceId' IS DISTINCT FROM p_workspace_id::TEXT
               OR frozen_step.value->'workerScope'->>'routeId' IS DISTINCT FROM p_route_id::TEXT
               OR frozen_step.value->'workerScope'->>'routeStepId'
                    IS DISTINCT FROM plan_step.value->>'stepKey'
               OR frozen_step.value->'workerScope'->>'assignedAgentId'
                    IS DISTINCT FROM plan_step.value->>'assignedAgent'
               OR frozen_step.value->'capabilitySnapshot'->'allowedByProfile' IS DISTINCT FROM 'true'::JSONB
               OR jsonb_typeof(frozen_step.value->'capabilitySnapshot'->'requiredCapabilities')
                    IS DISTINCT FROM 'array'
               OR jsonb_array_length(frozen_step.value->'capabilitySnapshot'->'requiredCapabilities') <> 1
               OR frozen_step.value->'capabilitySnapshot'->'requiredCapabilities'->0->>'id'
                    IS DISTINCT FROM plan_step.value->>'capabilityId'
               OR frozen_step.value->'capabilitySnapshot'->'requiredCapabilities'->0->>'version'
                    IS DISTINCT FROM plan_step.value->>'capabilityVersion'
               OR frozen_step.value->'capabilitySnapshot'->'requiredCapabilities'->0->>'type'
                    IS DISTINCT FROM plan_step.value->>'capabilityType'
               OR (
                    NULLIF(frozen_step.value->>'parentStepId', '') IS NULL
                    AND jsonb_array_length(plan_step.value->'dependsOnStepIds') <> 0
               )
               OR (
                    NULLIF(frozen_step.value->>'parentStepId', '') IS NOT NULL
                    AND NOT EXISTS (
                        SELECT 1
                        FROM jsonb_array_elements(plan->'steps') parent_step(value)
                        WHERE parent_step.value->>'stepKey' = frozen_step.value->>'parentStepId'
                          AND plan_step.value->'dependsOnStepIds' ? (parent_step.value->>'stepId')
                    )
               )
       ) THEN
        RAISE EXCEPTION 'Workspace execution plan differs from the frozen route steps'
            USING ERRCODE = 'P4201';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(plan->'steps') step(value)
        WHERE NOT (runtime_profile->'allowedAgentIds' ? (value->>'assignedAgent'))
           OR NOT (runtime_profile->'allowedCapabilityTypes' ? (value->>'capabilityType'))
    ) THEN
        RAISE EXCEPTION 'Workspace frozen runtime profile forbids a plan step'
            USING ERRCODE = 'P4202';
    END IF;

    INSERT INTO agent_task_workspace_runs(
        id, workspace_id, board_id, route_id,
        route_journey, route_schema_version, route_definition_id, route_definition_version,
        route_definition_hash, route_snapshot_hash, route_snapshot_json,
        runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
        idempotency_key, plan_hash, plan_json,
        tenant_id, project_id, session_id, created_by, deadline_at, started_at
    ) VALUES (
        p_run_id, p_workspace_id, board_record.id, p_route_id,
        BTRIM(p_route_journey), p_route_schema_version, BTRIM(p_route_definition_id),
        p_route_definition_version, p_route_definition_hash, p_route_snapshot_hash,
        workspace_record.agent_route_json,
        BTRIM(p_runtime_mode_id), BTRIM(p_runtime_mode_fingerprint), p_runtime_profile_hash,
        workspace_record.runtime_profile_json,
        BTRIM(p_idempotency_key),
        p_plan_hash, p_plan_json, BTRIM(p_tenant_id), p_project_id, p_session_id,
        BTRIM(p_created_by), p_deadline_at, database_now
    );

    INSERT INTO agent_task_workspace_run_steps(
        id, run_id, step_key, queue_task_id, capability_id, capability_version, capability_type,
        assigned_agent, capability_profile, input_payload_json, input_hash, trace_id, created_at
    )
    SELECT (value->>'stepId')::UUID,
           p_run_id,
           value->>'stepKey',
           (value->>'queueTaskId')::UUID,
           value->>'capabilityId',
           value->>'capabilityVersion',
           value->>'capabilityType',
           value->>'assignedAgent',
           value->>'capabilityProfile',
           value->>'inputJson',
           LOWER(value->>'inputHash'),
           NULLIF(value->>'traceId', ''),
           database_now
    FROM jsonb_array_elements(plan->'steps') step(value);

    INSERT INTO agent_task_workspace_run_step_dependencies(
        run_id, step_id, depends_on_step_id, created_at
    )
    SELECT p_run_id,
           (step.value->>'stepId')::UUID,
           dependency.value::UUID,
           database_now
    FROM jsonb_array_elements(plan->'steps') step(value)
    CROSS JOIN LATERAL jsonb_array_elements_text(step.value->'dependsOnStepIds') dependency(value);

    IF EXISTS (
        WITH RECURSIVE reach(origin_step_id, current_step_id) AS (
            SELECT dependency.step_id, dependency.depends_on_step_id
            FROM agent_task_workspace_run_step_dependencies dependency
            WHERE dependency.run_id = p_run_id
            UNION
            SELECT reach.origin_step_id, dependency.depends_on_step_id
            FROM reach
            JOIN agent_task_workspace_run_step_dependencies dependency
              ON dependency.run_id = p_run_id
             AND dependency.step_id = reach.current_step_id
        )
        SELECT 1 FROM reach WHERE origin_step_id = current_step_id
    ) THEN
        RAISE EXCEPTION 'Workspace execution plan contains a dependency cycle'
            USING ERRCODE = '22023';
    END IF;

    INSERT INTO agent_runtime_tasks(
        id, board_id, parent_task_id, status, assigned_agent, capability_profile,
        input_payload, failure_count, claim_version, trace_id, created_at, updated_at
    )
    SELECT step.queue_task_id,
           board_record.id,
           NULL,
           'QUEUED',
           step.assigned_agent,
           step.capability_profile,
           jsonb_build_object(
               'schemaVersion', 'workspace-step-task-v1',
               'workspaceId', p_workspace_id,
               'runId', p_run_id,
               'stepId', step.id,
               'stepKey', step.step_key,
               'capabilityId', step.capability_id,
               'capabilityVersion', step.capability_version,
               'capabilityType', step.capability_type,
               'inputHash', step.input_hash,
               'input', step.input_payload_json::JSONB
           )::TEXT,
           0,
           0,
           step.trace_id,
           database_now,
           database_now
    FROM agent_task_workspace_run_steps step
    WHERE step.run_id = p_run_id
      AND NOT EXISTS (
          SELECT 1 FROM agent_task_workspace_run_step_dependencies dependency
          WHERE dependency.run_id = p_run_id AND dependency.step_id = step.id
      );

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    ) VALUES (
        gen_random_uuid(), p_run_id, NULL, 'RUN_STARTED', 'RUNNING', NULL,
        NULL, jsonb_build_object(
            'planHash', p_plan_hash,
            'routeId', p_route_id,
            'routeDefinitionHash', p_route_definition_hash,
            'routeSnapshotHash', p_route_snapshot_hash,
            'runtimeProfileHash', p_runtime_profile_hash
        )::TEXT, database_now
    );

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, run_status, step_status,
        receipt_id, details_json, created_at
    )
    SELECT gen_random_uuid(),
           p_run_id,
           step.id,
           CASE WHEN task.id IS NULL THEN 'STEP_BLOCKED' ELSE 'STEP_QUEUED' END,
           NULL,
           CASE WHEN task.id IS NULL THEN 'BLOCKED' ELSE 'QUEUED' END,
           NULL,
           jsonb_build_object(
               'queueTaskId', step.queue_task_id,
               'dependencyCount', (
                   SELECT COUNT(*)
                   FROM agent_task_workspace_run_step_dependencies dependency
                   WHERE dependency.run_id = p_run_id AND dependency.step_id = step.id
               )
           )::TEXT,
           database_now
    FROM agent_task_workspace_run_steps step
    LEFT JOIN agent_runtime_tasks task ON task.id = step.queue_task_id
    WHERE step.run_id = p_run_id;

    UPDATE agent_task_workspaces
    SET last_run_id = p_run_id,
        status = 'RUNNING',
        route_status = 'RUNNING',
        updated_at = database_now
    WHERE id = p_workspace_id
      AND status = 'READY'
      AND task_board_id = board_record.id
      AND agent_route_id = p_route_id
      AND route_integrity_status = 'VERIFIED'
      AND route_status IN ('RECOMMENDED', 'FROZEN')
      AND route_journey = BTRIM(p_route_journey)
      AND route_schema_version = p_route_schema_version
      AND route_definition_id = BTRIM(p_route_definition_id)
      AND route_definition_version = p_route_definition_version
      AND route_definition_hash = p_route_definition_hash
      AND runtime_profile_status = 'FROZEN'
      AND runtime_mode_id = BTRIM(p_runtime_mode_id)
      AND runtime_mode_fingerprint = BTRIM(p_runtime_mode_fingerprint)
      AND encode(digest(convert_to(agent_route_json, 'UTF8'), 'sha256'), 'hex') = p_route_snapshot_hash
      AND encode(digest(convert_to(runtime_profile_json, 'UTF8'), 'sha256'), 'hex') = p_runtime_profile_hash;
    GET DIAGNOSTICS affected_rows = ROW_COUNT;
    IF affected_rows <> 1 THEN
        RAISE EXCEPTION 'Workspace route changed while the run was being started'
            USING ERRCODE = 'P4201';
    END IF;

    RETURN QUERY
    SELECT p_run_id,
           TRUE,
           COALESCE(jsonb_agg(step.queue_task_id::TEXT ORDER BY step.step_key), '[]'::JSONB)
    FROM agent_task_workspace_run_steps step
    JOIN agent_runtime_tasks task ON task.id = step.queue_task_id
    WHERE step.run_id = p_run_id
      AND NOT EXISTS (
          SELECT 1
          FROM agent_task_workspace_run_step_dependencies dependency
          WHERE dependency.run_id = p_run_id
            AND dependency.step_id = step.id
      );
END;
$$;

CREATE OR REPLACE FUNCTION complete_agent_task_workspace_step(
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
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    existing_receipt agent_task_workspace_step_receipts%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    board_record agent_runtime_task_boards%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    lease_record agent_runtime_task_leases%ROWTYPE;
    child_record RECORD;
    inserted_rows INTEGER;
    v_opened_task_ids JSONB := '[]'::JSONB;
    v_run_status VARCHAR;
    v_outbox_event_id UUID;
    v_outbox_payload TEXT;
BEGIN
    IF p_receipt_json IS NULL OR octet_length(p_receipt_json) > 262144
       OR p_receipt_digest IS NULL OR p_receipt_digest !~ '^[0-9a-f]{64}$'
       OR encode(digest(convert_to(p_receipt_json, 'UTF8'), 'sha256'), 'hex') <> p_receipt_digest THEN
        RAISE EXCEPTION 'Workspace step receipt digest is invalid' USING ERRCODE = '22023';
    END IF;
    BEGIN
        receipt := p_receipt_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Workspace step receipt is not JSON' USING ERRCODE = '22023';
    END;
    IF jsonb_typeof(receipt) <> 'object'
       OR receipt->>'schemaVersion' <> '1.0'
       OR NOT (receipt ?& ARRAY[
            'schemaVersion', 'receiptId', 'workspaceId', 'boardId', 'runId', 'stepId', 'taskId',
            'tenantId', 'projectId', 'sessionId', 'workerId', 'fencingToken',
            'capabilityId', 'capabilityVersion', 'inputHash', 'outputHash', 'outcome', 'exitCode',
            'artifacts', 'verifierId', 'verificationEvidenceHash', 'verifiedAt'
       ])
       OR jsonb_typeof(receipt->'artifacts') <> 'array'
       OR jsonb_array_length(receipt->'artifacts') < 1
       OR jsonb_array_length(receipt->'artifacts') > 256
       OR EXISTS (
            SELECT 1 FROM jsonb_object_keys(receipt) AS field(name)
            WHERE field.name NOT IN (
                'schemaVersion', 'receiptId', 'workspaceId', 'boardId', 'runId', 'stepId', 'taskId',
                'tenantId', 'projectId', 'sessionId', 'workerId', 'fencingToken',
                'capabilityId', 'capabilityVersion', 'inputHash', 'outputHash', 'outcome', 'exitCode',
                'artifacts', 'verifierId', 'verificationEvidenceHash', 'verifiedAt'
            )
       ) THEN
        RAISE EXCEPTION 'Workspace step receipt has an unsupported shape' USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
        WHERE jsonb_typeof(artifact.value) <> 'object'
           OR NOT (artifact.value ?& ARRAY[
                'artifactId', 'artifactType', 'contentHash', 'size', 'verificationId'
           ])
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
           OR EXISTS (
                SELECT 1 FROM jsonb_object_keys(artifact.value) AS field(name)
                WHERE field.name NOT IN (
                    'artifactId', 'artifactType', 'contentHash', 'size', 'verificationId'
                )
           )
    ) THEN
        RAISE EXCEPTION 'Workspace receipt contains an unverifiable artifact reference'
            USING ERRCODE = '22023';
    END IF;

    IF jsonb_array_length(receipt->'artifacts') <>
       (SELECT COUNT(DISTINCT artifact.value->>'artifactId')
        FROM jsonb_array_elements(receipt->'artifacts') artifact(value)) THEN
        RAISE EXCEPTION 'Workspace receipt contains duplicate artifact references'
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
        RAISE EXCEPTION 'Workspace step receipt contains an invalid typed value'
            USING ERRCODE = '22023';
    END;

    IF v_receipt_id IS NULL OR v_workspace_id IS NULL OR v_board_id IS NULL
       OR v_run_id IS NULL OR v_step_id IS NULL OR v_task_id IS NULL
       OR v_project_id IS NULL OR v_session_id IS NULL
       OR v_receipt_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_workspace_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_board_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_run_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_step_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_task_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_project_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_session_id = '00000000-0000-0000-0000-000000000000'::UUID
       OR v_fencing_token IS NULL OR v_fencing_token < 0
       OR v_exit_code IS NULL OR v_verified_at IS NULL
       OR v_input_hash IS NULL OR v_input_hash !~ '^[0-9a-f]{64}$'
       OR v_output_hash IS NULL OR v_output_hash !~ '^[0-9a-f]{64}$'
       OR v_verification_evidence_hash IS NULL
       OR v_verification_evidence_hash !~ '^[0-9a-f]{64}$'
       OR v_outcome IS NULL
       OR v_outcome NOT IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
       OR (v_outcome = 'SUCCEEDED' AND v_exit_code <> 0)
       OR NULLIF(v_worker_id, '') IS NULL
       OR LENGTH(v_worker_id) > 160
       OR NULLIF(v_capability_id, '') IS NULL
       OR LENGTH(v_capability_id) > 160
       OR NULLIF(v_capability_version, '') IS NULL
       OR LENGTH(v_capability_version) > 80
       OR NULLIF(v_tenant_id, '') IS NULL
       OR LENGTH(v_tenant_id) > 120
       OR NULLIF(v_verifier_id, '') IS NULL
       OR LENGTH(v_verifier_id) > 160
       OR v_verified_at > database_now + INTERVAL '30 seconds' THEN
        RAISE EXCEPTION 'Workspace step receipt failed typed validation'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_run_id::TEXT, 359));

    SELECT * INTO step_record
    FROM agent_task_workspace_run_steps step
    WHERE step.id = v_step_id AND step.run_id = v_run_id;
    SELECT * INTO run_record
    FROM agent_task_workspace_runs run
    WHERE run.id = v_run_id AND run.workspace_id = v_workspace_id;
    SELECT * INTO board_record
    FROM agent_runtime_task_boards board
    WHERE board.id = v_board_id;

    IF step_record.id IS NULL OR run_record.id IS NULL OR board_record.id IS NULL
       OR run_record.board_id <> v_board_id
       OR step_record.queue_task_id <> v_task_id
       OR run_record.tenant_id <> v_tenant_id
       OR run_record.project_id <> v_project_id
       OR run_record.session_id <> v_session_id
       OR board_record.tenant_id IS DISTINCT FROM v_tenant_id
       OR board_record.project_id IS DISTINCT FROM v_project_id
       OR board_record.session_id IS DISTINCT FROM v_session_id
       OR NULLIF(BTRIM(board_record.workspace_id), '') IS NULL
       OR board_record.workspace_id <> v_workspace_id::TEXT
       OR step_record.capability_id <> v_capability_id
       OR step_record.capability_version <> v_capability_version
       OR step_record.input_hash <> v_input_hash THEN
        RAISE EXCEPTION 'Workspace receipt task, board, scope, run, step, or capability differs'
            USING ERRCODE = '42501';
    END IF;

    IF NOT EXISTS (
           SELECT 1
           FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
           WHERE artifact.value->>'contentHash' = v_output_hash
       )
       OR EXISTS (
           SELECT 1
           FROM jsonb_array_elements(receipt->'artifacts') artifact(value)
           WHERE NOT EXISTS (
               SELECT 1
               FROM agent_task_workspace_execution_artifacts stored
               WHERE stored.artifact_id = (artifact.value->>'artifactId')::UUID
                 AND stored.workspace_id = v_workspace_id
                 AND stored.board_id = v_board_id
                 AND stored.run_id = v_run_id
                 AND stored.step_id = v_step_id
                 AND stored.task_id = v_task_id
                 AND stored.tenant_id = v_tenant_id
                 AND stored.project_id = v_project_id
                 AND stored.session_id = v_session_id
                 AND stored.artifact_type = artifact.value->>'artifactType'
                 AND stored.content_hash = artifact.value->>'contentHash'
                 AND stored.content_size = (artifact.value->>'size')::BIGINT
                 AND stored.content_size = octet_length(convert_to(stored.payload_json, 'UTF8'))
           )
       ) THEN
        RAISE EXCEPTION 'Workspace receipt artifact is absent or differs from the durable artifact store'
            USING ERRCODE = '42501';
    END IF;

    SELECT * INTO existing_receipt
    FROM agent_task_workspace_step_receipts stored
    WHERE stored.step_id = v_step_id;
    IF FOUND THEN
        IF existing_receipt.receipt_digest <> p_receipt_digest
           OR existing_receipt.receipt_id <> v_receipt_id THEN
            RAISE EXCEPTION 'Workspace step already has a different receipt'
                USING ERRCODE = '23505';
        END IF;
        SELECT terminal.run_status INTO v_run_status
        FROM agent_task_workspace_step_events terminal
        WHERE terminal.run_id = v_run_id AND terminal.step_id IS NULL
          AND terminal.run_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
        ORDER BY terminal.sequence_no DESC LIMIT 1;
        SELECT outbox.event_id INTO v_outbox_event_id
        FROM agent_task_workspace_completion_outbox outbox WHERE outbox.run_id = v_run_id;
        RETURN QUERY SELECT v_receipt_id, FALSE, existing_receipt.outcome,
            '[]'::JSONB, v_run_status, v_outbox_event_id;
        RETURN;
    END IF;

    SELECT * INTO task_record
    FROM agent_runtime_tasks task
    WHERE task.id = v_task_id
    FOR UPDATE;
    SELECT * INTO lease_record
    FROM agent_runtime_task_leases lease
    WHERE lease.task_id = v_task_id
    FOR UPDATE;

    IF task_record.id IS NULL OR lease_record.task_id IS NULL
       OR task_record.board_id <> v_board_id
       OR task_record.assigned_agent IS DISTINCT FROM step_record.assigned_agent
       OR task_record.capability_profile IS DISTINCT FROM step_record.capability_profile
       OR task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR task_record.claim_version <> v_fencing_token
       OR lease_record.worker_id <> v_worker_id
       OR lease_record.fencing_token <> v_fencing_token
       OR lease_record.expires_at <= database_now
       OR task_record.input_payload::JSONB->>'schemaVersion' <> 'workspace-step-task-v1'
       OR task_record.input_payload::JSONB->>'workspaceId' <> v_workspace_id::TEXT
       OR task_record.input_payload::JSONB->>'runId' <> v_run_id::TEXT
       OR task_record.input_payload::JSONB->>'stepId' <> v_step_id::TEXT
       OR task_record.input_payload::JSONB->>'stepKey' <> step_record.step_key
       OR task_record.input_payload::JSONB->>'capabilityId' <> step_record.capability_id
       OR task_record.input_payload::JSONB->>'capabilityVersion' <> step_record.capability_version
       OR task_record.input_payload::JSONB->>'capabilityType' <> step_record.capability_type
       OR task_record.input_payload::JSONB->>'inputHash' <> step_record.input_hash
       OR task_record.input_payload::JSONB->'input' IS DISTINCT FROM step_record.input_payload_json::JSONB
       OR (SELECT COUNT(*) FROM jsonb_object_keys(task_record.input_payload::JSONB)) <> 10 THEN
        RAISE EXCEPTION 'Workspace worker lease is absent, expired, or fenced'
            USING ERRCODE = '55000';
    END IF;

    UPDATE agent_runtime_tasks
    SET status = v_outcome,
        result_payload = p_receipt_json,
        blocked_reason = CASE WHEN v_outcome = 'FAILED' THEN 'VERIFIED_WORKSPACE_STEP_FAILED' ELSE NULL END,
        updated_at = database_now
    WHERE id = v_task_id
      AND board_id = v_board_id
      AND status IN ('CLAIMED', 'RUNNING')
      AND claim_version = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Workspace task terminal transition lost fencing ownership'
            USING ERRCODE = '55000';
    END IF;

    DELETE FROM agent_runtime_task_leases
    WHERE task_id = v_task_id
      AND worker_id = v_worker_id
      AND fencing_token = v_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Workspace lease disappeared during terminal transition'
            USING ERRCODE = '55000';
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
        gen_random_uuid(), v_run_id, v_step_id, 'STEP_' || v_outcome, NULL, v_outcome,
        v_receipt_id,
        jsonb_build_object('taskId', v_task_id, 'receiptDigest', p_receipt_digest)::TEXT,
        database_now
    );

    IF v_outcome = 'SUCCEEDED' THEN
        FOR child_record IN
            SELECT child.*
            FROM agent_task_workspace_run_steps child
            WHERE child.run_id = v_run_id
              AND EXISTS (
                  SELECT 1 FROM agent_task_workspace_run_step_dependencies direct_dependency
                  WHERE direct_dependency.run_id = v_run_id
                    AND direct_dependency.step_id = child.id
                    AND direct_dependency.depends_on_step_id = v_step_id
              )
              AND NOT EXISTS (
                  SELECT 1
                  FROM agent_task_workspace_run_step_dependencies required_dependency
                  WHERE required_dependency.run_id = v_run_id
                    AND required_dependency.step_id = child.id
                    AND NOT EXISTS (
                        SELECT 1
                        FROM agent_task_workspace_step_events parent_terminal
                        WHERE parent_terminal.run_id = v_run_id
                          AND parent_terminal.step_id = required_dependency.depends_on_step_id
                          AND parent_terminal.step_status = 'SUCCEEDED'
                    )
              )
              AND NOT EXISTS (
                  SELECT 1 FROM agent_task_workspace_step_events terminal
                  WHERE terminal.step_id = child.id
                    AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
              )
            ORDER BY child.step_key
        LOOP
            INSERT INTO agent_runtime_tasks(
                id, board_id, parent_task_id, status, assigned_agent, capability_profile,
                input_payload, failure_count, claim_version, trace_id, created_at, updated_at
            ) VALUES (
                child_record.queue_task_id,
                v_board_id,
                (
                    SELECT parent.queue_task_id
                    FROM agent_task_workspace_run_step_dependencies dependency
                    JOIN agent_task_workspace_run_steps parent
                      ON parent.run_id = dependency.run_id
                     AND parent.id = dependency.depends_on_step_id
                    WHERE dependency.run_id = v_run_id AND dependency.step_id = child_record.id
                    ORDER BY parent.step_key LIMIT 1
                ),
                'QUEUED',
                child_record.assigned_agent,
                child_record.capability_profile,
                jsonb_build_object(
                    'schemaVersion', 'workspace-step-task-v1',
                    'workspaceId', v_workspace_id,
                    'runId', v_run_id,
                    'stepId', child_record.id,
                    'stepKey', child_record.step_key,
                    'capabilityId', child_record.capability_id,
                    'capabilityVersion', child_record.capability_version,
                    'capabilityType', child_record.capability_type,
                    'inputHash', child_record.input_hash,
                    'input', child_record.input_payload_json::JSONB
                )::TEXT,
                0,
                0,
                child_record.trace_id,
                database_now,
                database_now
            ) ON CONFLICT (id) DO NOTHING;
            GET DIAGNOSTICS inserted_rows = ROW_COUNT;
            IF inserted_rows = 1 THEN
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, run_status, step_status,
                    receipt_id, details_json, created_at
                ) VALUES (
                    gen_random_uuid(), v_run_id, child_record.id, 'STEP_QUEUED', NULL, 'QUEUED',
                    NULL, jsonb_build_object('queueTaskId', child_record.queue_task_id)::TEXT, database_now
                );
                v_opened_task_ids := v_opened_task_ids || jsonb_build_array(child_record.queue_task_id::TEXT);
            END IF;
        END LOOP;
    ELSE
        WITH RECURSIVE descendants(step_id) AS (
            SELECT dependency.step_id
            FROM agent_task_workspace_run_step_dependencies dependency
            WHERE dependency.run_id = v_run_id
              AND dependency.depends_on_step_id = v_step_id
            UNION
            SELECT dependency.step_id
            FROM descendants current
            JOIN agent_task_workspace_run_step_dependencies dependency
              ON dependency.run_id = v_run_id
             AND dependency.depends_on_step_id = current.step_id
        )
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, run_status, step_status,
            receipt_id, details_json, created_at
        )
        SELECT gen_random_uuid(), v_run_id, descendant.step_id, 'STEP_SKIPPED', NULL, 'SKIPPED',
               NULL,
               jsonb_build_object('blockedByStepId', v_step_id, 'blockedByOutcome', v_outcome)::TEXT,
               database_now
        FROM descendants descendant
        WHERE NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_step_events terminal
            WHERE terminal.step_id = descendant.step_id
              AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
        )
        ON CONFLICT DO NOTHING;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM agent_task_workspace_run_steps pending_step
        WHERE pending_step.run_id = v_run_id
          AND NOT EXISTS (
              SELECT 1 FROM agent_task_workspace_step_events terminal
              WHERE terminal.step_id = pending_step.id
                AND terminal.step_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
          )
    ) THEN
        SELECT CASE
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'FAILED'
            ) THEN 'FAILED'
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'TIMED_OUT'
            ) THEN 'TIMED_OUT'
            WHEN EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'CANCELLED'
            ) THEN 'CANCELLED'
            WHEN NOT EXISTS (
                SELECT 1 FROM agent_task_workspace_step_events event
                WHERE event.run_id = v_run_id AND event.step_status = 'SUCCEEDED'
            ) THEN 'SKIPPED'
            ELSE 'SUCCEEDED'
        END INTO v_run_status;

        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, run_status, step_status,
            receipt_id, details_json, created_at
        ) VALUES (
            gen_random_uuid(), v_run_id, NULL, 'RUN_' || v_run_status, v_run_status, NULL,
            NULL, jsonb_build_object('terminal', TRUE)::TEXT, database_now
        ) ON CONFLICT DO NOTHING;

        v_outbox_event_id := gen_random_uuid();
        v_outbox_payload := jsonb_build_object(
            'schemaVersion', 'workspace-completion-v1',
            'eventId', v_outbox_event_id,
            'runId', v_run_id,
            'workspaceId', v_workspace_id,
            'boardId', v_board_id,
            'status', v_run_status,
            'completedAt', database_now
        )::TEXT;
        INSERT INTO agent_task_workspace_completion_outbox(
            event_id, run_id, workspace_id, board_id, event_type,
            payload_hash, payload_json, available_at, created_at
        ) VALUES (
            v_outbox_event_id, v_run_id, v_workspace_id, v_board_id, 'WORKSPACE_RUN_COMPLETED',
            encode(digest(convert_to(v_outbox_payload, 'UTF8'), 'sha256'), 'hex'),
            v_outbox_payload, database_now, database_now
        ) ON CONFLICT (run_id) DO NOTHING;
        SELECT outbox.event_id INTO v_outbox_event_id
        FROM agent_task_workspace_completion_outbox outbox WHERE outbox.run_id = v_run_id;
    ELSE
        v_run_status := NULL;
        v_outbox_event_id := NULL;
    END IF;

    RETURN QUERY SELECT v_receipt_id, TRUE, v_outcome,
        v_opened_task_ids, v_run_status, v_outbox_event_id;
END;
$$;

CREATE OR REPLACE FUNCTION heartbeat_agent_task_workspace_step(
    p_run_id UUID,
    p_step_id UUID,
    p_task_id UUID,
    p_board_id UUID,
    p_worker_id VARCHAR,
    p_fencing_token BIGINT,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID,
    p_lease_seconds INTEGER
)
RETURNS TIMESTAMP WITH TIME ZONE
LANGUAGE plpgsql
AS $$
DECLARE
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    next_expiry TIMESTAMP WITH TIME ZONE;
BEGIN
    IF p_lease_seconds NOT BETWEEN 5 AND 3600 THEN
        RAISE EXCEPTION 'Workspace heartbeat lease duration is invalid' USING ERRCODE = '22023';
    END IF;
    UPDATE agent_runtime_task_leases lease
    SET heartbeat_at = database_now,
        expires_at = database_now + make_interval(secs => p_lease_seconds)
    WHERE lease.task_id = p_task_id
      AND lease.worker_id = p_worker_id
      AND lease.fencing_token = p_fencing_token
      AND lease.expires_at > database_now
      AND EXISTS (
          SELECT 1
          FROM agent_runtime_tasks task
          JOIN agent_task_workspace_run_steps step ON step.queue_task_id = task.id
          JOIN agent_task_workspace_runs run ON run.id = step.run_id
          JOIN agent_runtime_task_boards board ON board.id = run.board_id
          WHERE task.id = p_task_id
            AND task.board_id = p_board_id
            AND task.status IN ('CLAIMED', 'RUNNING')
            AND task.claim_version = p_fencing_token
            AND step.id = p_step_id
            AND step.run_id = p_run_id
            AND run.board_id = p_board_id
            AND run.tenant_id = p_tenant_id
            AND run.project_id = p_project_id
            AND run.session_id = p_session_id
            AND board.tenant_id = p_tenant_id
            AND board.project_id = p_project_id
            AND board.session_id = p_session_id
      )
    RETURNING lease.expires_at INTO next_expiry;
    IF next_expiry IS NULL THEN
        RAISE EXCEPTION 'Workspace heartbeat lost task, board, scope, worker, lease, or fencing ownership'
            USING ERRCODE = '55000';
    END IF;
    RETURN next_expiry;
END;
$$;

CREATE OR REPLACE FUNCTION promote_agent_task_workspace_completion_outbox(p_limit INTEGER)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    promoted INTEGER;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    WITH candidates AS (
        SELECT outbox.event_id
        FROM agent_task_workspace_completion_outbox outbox
        WHERE outbox.dispatched_at IS NULL AND outbox.available_at <= database_now
        ORDER BY outbox.created_at, outbox.event_id
        FOR UPDATE SKIP LOCKED
        LIMIT GREATEST(1, LEAST(COALESCE(p_limit, 1), 1000))
    ), inserted AS (
        INSERT INTO agent_task_workspace_completion_inbox(
            event_id, run_id, workspace_id, board_id, event_type,
            payload_hash, payload_json, received_at, available_at
        )
        SELECT outbox.event_id, outbox.run_id, outbox.workspace_id, outbox.board_id,
               outbox.event_type, outbox.payload_hash, outbox.payload_json,
               database_now, database_now
        FROM agent_task_workspace_completion_outbox outbox
        JOIN candidates candidate ON candidate.event_id = outbox.event_id
        ON CONFLICT (event_id) DO NOTHING
        RETURNING event_id
    ), dispatched AS (
        UPDATE agent_task_workspace_completion_outbox outbox
        SET dispatched_at = database_now
        FROM candidates candidate
        WHERE outbox.event_id = candidate.event_id
        RETURNING outbox.event_id
    )
    SELECT COUNT(*)::INTEGER INTO promoted FROM dispatched;
    RETURN promoted;
END;
$$;

CREATE OR REPLACE FUNCTION claim_agent_task_workspace_completion_inbox(
    p_owner VARCHAR,
    p_limit INTEGER,
    p_lease_seconds INTEGER
)
RETURNS TABLE(
    event_id UUID,
    run_id UUID,
    workspace_id UUID,
    board_id UUID,
    event_type VARCHAR,
    payload_hash VARCHAR,
    payload_json TEXT,
    claim_token UUID
)
LANGUAGE plpgsql
AS $$
DECLARE
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF NULLIF(BTRIM(p_owner), '') IS NULL OR p_lease_seconds NOT BETWEEN 5 AND 3600 THEN
        RAISE EXCEPTION 'Workspace completion inbox claim is invalid' USING ERRCODE = '22023';
    END IF;
    RETURN QUERY
    WITH candidates AS (
        SELECT inbox.event_id
        FROM agent_task_workspace_completion_inbox inbox
        WHERE inbox.processed_at IS NULL
          AND inbox.available_at <= database_now
          AND (inbox.claim_until IS NULL OR inbox.claim_until <= database_now)
        ORDER BY inbox.received_at, inbox.event_id
        FOR UPDATE SKIP LOCKED
        LIMIT GREATEST(1, LEAST(COALESCE(p_limit, 1), 1000))
    ), claimed AS (
        UPDATE agent_task_workspace_completion_inbox inbox
        SET claim_owner = BTRIM(p_owner),
            claim_token = gen_random_uuid(),
            claim_until = database_now + make_interval(secs => p_lease_seconds),
            attempt_count = inbox.attempt_count + 1
        FROM candidates candidate
        WHERE inbox.event_id = candidate.event_id
        RETURNING inbox.*
    )
    SELECT claimed.event_id, claimed.run_id, claimed.workspace_id, claimed.board_id,
           claimed.event_type, claimed.payload_hash::VARCHAR, claimed.payload_json,
           claimed.claim_token
    FROM claimed;
END;
$$;

CREATE OR REPLACE FUNCTION acknowledge_agent_task_workspace_completion_inbox(
    p_event_id UUID,
    p_owner VARCHAR,
    p_claim_token UUID
)
RETURNS BOOLEAN
LANGUAGE plpgsql
AS $$
DECLARE
    changed INTEGER;
BEGIN
    UPDATE agent_task_workspace_completion_inbox inbox
    SET processed_at = clock_timestamp(),
        claim_owner = NULL,
        claim_token = NULL,
        claim_until = NULL,
        last_error = NULL
    WHERE inbox.event_id = p_event_id
      AND inbox.processed_at IS NULL
      AND inbox.claim_owner = BTRIM(p_owner)
      AND inbox.claim_token = p_claim_token
      AND inbox.claim_until > clock_timestamp();
    GET DIAGNOSTICS changed = ROW_COUNT;
    RETURN changed = 1;
END;
$$;

CREATE OR REPLACE FUNCTION fail_agent_task_workspace_completion_inbox(
    p_event_id UUID,
    p_owner VARCHAR,
    p_claim_token UUID,
    p_error TEXT,
    p_retry_seconds INTEGER
)
RETURNS BOOLEAN
LANGUAGE plpgsql
AS $$
DECLARE
    changed INTEGER;
BEGIN
    UPDATE agent_task_workspace_completion_inbox inbox
    SET available_at = clock_timestamp() + make_interval(secs => GREATEST(1, LEAST(p_retry_seconds, 3600))),
        claim_owner = NULL,
        claim_token = NULL,
        claim_until = NULL,
        last_error = LEFT(COALESCE(p_error, 'workspace completion consumer failed'), 2000)
    WHERE inbox.event_id = p_event_id
      AND inbox.processed_at IS NULL
      AND inbox.claim_owner = BTRIM(p_owner)
      AND inbox.claim_token = p_claim_token;
    GET DIAGNOSTICS changed = ROW_COUNT;
    RETURN changed = 1;
END;
$$;

COMMENT ON TABLE agent_task_workspace_runs IS
    'Immutable workspace execution run definitions; state is derived only from append-only events.';
COMMENT ON TABLE agent_task_workspace_run_steps IS
    'Immutable workspace execution step definitions with preallocated task identities.';
COMMENT ON TABLE agent_task_workspace_run_step_dependencies IS
    'Immutable normalized dependency graph; a step is queued only after every parent succeeds.';
COMMENT ON TABLE agent_task_workspace_step_receipts IS
    'One immutable, verifier-backed worker receipt per executed workspace step.';
COMMENT ON TABLE agent_task_workspace_step_events IS
    'Append-only state history for workspace runs and steps.';
COMMENT ON TABLE agent_task_workspace_completion_outbox IS
    'Transactional completion messages created with the terminal run event.';
COMMENT ON TABLE agent_task_workspace_completion_inbox IS
    'Recoverable local delivery inbox with fencing claims and deterministic event identities.';
