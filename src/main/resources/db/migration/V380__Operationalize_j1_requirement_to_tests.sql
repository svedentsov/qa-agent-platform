ALTER TABLE agent_runtime_tasks
    DROP CONSTRAINT IF EXISTS chk_agent_runtime_tasks_status;

ALTER TABLE agent_runtime_tasks
    ADD CONSTRAINT chk_agent_runtime_tasks_status
        CHECK (status IN (
            'QUEUED', 'CLAIMED', 'RUNNING', 'WAITING_APPROVAL',
            'SUCCEEDED', 'FAILED', 'BLOCKED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED'
        )) NOT VALID;

ALTER TABLE agent_task_workspace_step_events
    DROP CONSTRAINT IF EXISTS chk_agent_task_workspace_step_events_step_status;

ALTER TABLE agent_task_workspace_step_events
    ADD CONSTRAINT chk_agent_task_workspace_step_events_step_status CHECK (
        step_status IS NULL OR step_status IN (
            'BLOCKED', 'QUEUED', 'CLAIMED', 'RUNNING', 'WAITING_APPROVAL',
            'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED'
        )
    );

ALTER TABLE test_cases
    ADD COLUMN IF NOT EXISTS j1_revision BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS agent_requirement_publish_pauses
(
    pause_id          UUID PRIMARY KEY,
    workspace_id      UUID                     NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id            UUID                     NOT NULL REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    review_step_id    UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    review_task_id    UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    publish_step_id   UUID                     NOT NULL REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    publish_task_id   UUID                     NOT NULL REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    journey_id        UUID                     NOT NULL REFERENCES agent_requirement_journeys(id) ON DELETE RESTRICT,
    change_set_id     UUID                     NOT NULL REFERENCES agent_requirement_change_sets(id) ON DELETE RESTRICT,
    change_set_hash   CHAR(64)                 NOT NULL,
    tenant_id         VARCHAR(120)             NOT NULL,
    project_id        UUID                     NOT NULL,
    session_id        UUID                     NOT NULL,
    publication_id    UUID                     NOT NULL UNIQUE,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_requirement_publish_pause_step UNIQUE (run_id, publish_step_id),
    CONSTRAINT uq_requirement_publish_pause_task UNIQUE (publish_task_id),
    CONSTRAINT uq_requirement_publish_pause_change_set UNIQUE (change_set_id),
    CONSTRAINT chk_requirement_publish_pause_hash CHECK (change_set_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_requirement_publish_pause_actor_scope CHECK (
        NULLIF(BTRIM(tenant_id), '') IS NOT NULL AND LENGTH(BTRIM(tenant_id)) <= 120
    )
);

CREATE TABLE IF NOT EXISTS agent_requirement_publish_pause_approvals
(
    pause_id        UUID                     NOT NULL REFERENCES agent_requirement_publish_pauses(pause_id) ON DELETE RESTRICT,
    sequence_no     INTEGER                  NOT NULL,
    approval_id     UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_change_set_approval_requests(approval_id) ON DELETE RESTRICT,
    linked_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    link_hash       CHAR(64)                 NOT NULL,
    PRIMARY KEY (pause_id, sequence_no),
    CONSTRAINT chk_requirement_publish_pause_approval_sequence CHECK (sequence_no > 0),
    CONSTRAINT chk_requirement_publish_pause_approval_hash CHECK (link_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE IF NOT EXISTS agent_requirement_publish_resume_events
(
    resume_id       UUID PRIMARY KEY,
    pause_id        UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_publish_pauses(pause_id) ON DELETE RESTRICT,
    approval_id     UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_change_set_approval_requests(approval_id) ON DELETE RESTRICT,
    publish_task_id UUID                     NOT NULL UNIQUE REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    decision_hash   CHAR(64)                 NOT NULL,
    resumed_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    resume_hash     CHAR(64)                 NOT NULL UNIQUE,
    CONSTRAINT chk_requirement_publish_resume_hashes CHECK (
        decision_hash ~ '^[0-9a-f]{64}$' AND resume_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_requirement_local_tms_receipts
(
    receipt_id        UUID PRIMARY KEY,
    publication_id    UUID                     NOT NULL UNIQUE
        REFERENCES agent_requirement_tms_publications(publication_id) ON DELETE RESTRICT,
    request_hash      CHAR(64)                 NOT NULL,
    server_id         VARCHAR(160)             NOT NULL,
    server_receipt_id VARCHAR(200)             NOT NULL UNIQUE,
    confirmation_hash CHAR(64)                NOT NULL UNIQUE,
    confirmation_json TEXT                    NOT NULL,
    confirmed_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_requirement_local_tms_receipt_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$' AND confirmation_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_requirement_local_tms_receipt_content CHECK (
        confirmation_hash = encode(
            digest(convert_to(confirmation_json, 'UTF8'), 'sha256'), 'hex')
        AND jsonb_typeof(confirmation_json::JSONB) = 'object'
    )
);

CREATE TABLE IF NOT EXISTS agent_requirement_local_tms_case_results
(
    publication_id    UUID        NOT NULL
        REFERENCES agent_requirement_tms_publications(publication_id) ON DELETE RESTRICT,
    operation_order   INTEGER     NOT NULL,
    candidate_case_id UUID        NOT NULL,
    action            VARCHAR(20) NOT NULL,
    remote_case_id    UUID        NOT NULL,
    remote_revision   BIGINT      NOT NULL,
    PRIMARY KEY (publication_id, candidate_case_id),
    CONSTRAINT uq_requirement_local_tms_result_order UNIQUE (publication_id, operation_order),
    CONSTRAINT uq_requirement_local_tms_result_remote UNIQUE (publication_id, remote_case_id),
    CONSTRAINT chk_requirement_local_tms_result_action CHECK (action IN ('CREATE', 'UPDATE')),
    CONSTRAINT chk_requirement_local_tms_result_order CHECK (operation_order > 0),
    CONSTRAINT chk_requirement_local_tms_result_revision CHECK (remote_revision > 0)
);

CREATE INDEX IF NOT EXISTS idx_requirement_publish_pause_scope
    ON agent_requirement_publish_pauses(tenant_id, project_id, session_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_requirement_publish_pause_approval_latest
    ON agent_requirement_publish_pause_approvals(pause_id, sequence_no DESC);

CREATE OR REPLACE FUNCTION requirement_publish_pause_link_hash(
    p_pause_id UUID,
    p_sequence_no INTEGER,
    p_approval_id UUID,
    p_linked_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j1-publish-pause-approval-v1', p_pause_id::TEXT, p_sequence_no::TEXT,
        p_approval_id::TEXT,
        (EXTRACT(EPOCH FROM p_linked_at)::NUMERIC(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION requirement_publish_resume_hash(
    p_resume_id UUID,
    p_pause_id UUID,
    p_approval_id UUID,
    p_publish_task_id UUID,
    p_decision_hash VARCHAR,
    p_resumed_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j1-publish-resume-v1', p_resume_id::TEXT, p_pause_id::TEXT,
        p_approval_id::TEXT, p_publish_task_id::TEXT, LOWER(p_decision_hash),
        (EXTRACT(EPOCH FROM p_resumed_at)::NUMERIC(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

ALTER TABLE agent_requirement_publish_pause_approvals
    DROP CONSTRAINT IF EXISTS chk_requirement_publish_pause_approval_exact_hash;
ALTER TABLE agent_requirement_publish_pause_approvals
    ADD CONSTRAINT chk_requirement_publish_pause_approval_exact_hash CHECK (
        link_hash = requirement_publish_pause_link_hash(
            pause_id, sequence_no, approval_id, linked_at)
    );

ALTER TABLE agent_requirement_publish_resume_events
    DROP CONSTRAINT IF EXISTS chk_requirement_publish_resume_exact_hash;
ALTER TABLE agent_requirement_publish_resume_events
    ADD CONSTRAINT chk_requirement_publish_resume_exact_hash CHECK (
        resume_hash = requirement_publish_resume_hash(
            resume_id, pause_id, approval_id, publish_task_id,
            decision_hash, resumed_at)
    );

CREATE OR REPLACE FUNCTION reject_j1_operational_ledger_mutation()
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
        'agent_requirement_publish_pauses',
        'agent_requirement_publish_pause_approvals',
        'agent_requirement_publish_resume_events',
        'agent_requirement_local_tms_receipts',
        'agent_requirement_local_tms_case_results'
    ]
    LOOP
        EXECUTE FORMAT('DROP TRIGGER IF EXISTS trg_j1_operational_append_only ON %I', table_name);
        EXECUTE FORMAT(
            'CREATE TRIGGER trg_j1_operational_append_only BEFORE UPDATE OR DELETE ON %I '
            'FOR EACH ROW EXECUTE FUNCTION reject_j1_operational_ledger_mutation()', table_name);
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION guard_j1_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    trusted_task TEXT;
BEGIN
    IF NEW.status = OLD.status THEN
        RETURN NEW;
    END IF;
    trusted_task := current_setting('app.j1_approval_transition_task', TRUE);
    IF NEW.status = 'WAITING_APPROVAL'
       AND trusted_task IS DISTINCT FROM NEW.id::TEXT THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only be entered by the exact J1 pause transition'
            USING ERRCODE = '42501';
    END IF;
    IF OLD.status = 'WAITING_APPROVAL'
       AND NEW.status NOT IN ('WAITING_APPROVAL', 'BLOCKED', 'CANCELLED')
       AND trusted_task IS DISTINCT FROM NEW.id::TEXT THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only resume through exact approval'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_task_j1_waiting_approval ON agent_runtime_tasks;
CREATE TRIGGER trg_agent_runtime_task_j1_waiting_approval
    BEFORE UPDATE OF status ON agent_runtime_tasks
    FOR EACH ROW EXECUTE FUNCTION guard_j1_waiting_approval_task_transition();

CREATE OR REPLACE FUNCTION register_requirement_publish_pause(
    p_workspace_id UUID,
    p_run_id UUID,
    p_review_step_id UUID,
    p_journey_id UUID,
    p_change_set_id UUID,
    p_change_set_hash VARCHAR,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID
)
RETURNS TABLE(
    pause_id UUID,
    publication_id UUID,
    publish_step_id UUID,
    publish_task_id UUID,
    approval_id UUID,
    approval_expires_at TIMESTAMP WITH TIME ZONE
)
LANGUAGE plpgsql
AS $$
DECLARE
    run_record agent_task_workspace_runs%ROWTYPE;
    review_record agent_task_workspace_run_steps%ROWTYPE;
    publish_record agent_task_workspace_run_steps%ROWTYPE;
    journey_record agent_requirement_journeys%ROWTYPE;
    change_record agent_requirement_change_sets%ROWTYPE;
    existing_pause agent_requirement_publish_pauses%ROWTYPE;
    approval_record agent_requirement_change_set_approval_requests%ROWTYPE;
    v_pause_id UUID;
    v_publication_id UUID;
    v_approval_id UUID;
    v_linked_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_key VARCHAR;
BEGIN
    IF p_workspace_id IS NULL OR p_run_id IS NULL OR p_review_step_id IS NULL
       OR p_journey_id IS NULL OR p_change_set_id IS NULL OR p_project_id IS NULL
       OR p_session_id IS NULL OR p_change_set_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL OR LENGTH(BTRIM(p_tenant_id)) > 120 THEN
        RAISE EXCEPTION 'J1 publish pause registration is incomplete' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_change_set_id::TEXT, 411));
    SELECT * INTO run_record FROM agent_task_workspace_runs run WHERE run.id = p_run_id;
    SELECT * INTO review_record FROM agent_task_workspace_run_steps step
    WHERE step.id = p_review_step_id AND step.run_id = p_run_id;
    SELECT child.* INTO publish_record
    FROM agent_task_workspace_run_steps child
    JOIN agent_task_workspace_run_step_dependencies dependency
      ON dependency.run_id = child.run_id
     AND dependency.step_id = child.id
     AND dependency.depends_on_step_id = p_review_step_id
    WHERE child.run_id = p_run_id AND child.capability_id = 'qa.tms.publish';
    SELECT * INTO journey_record FROM agent_requirement_journeys journey WHERE journey.id = p_journey_id;
    SELECT * INTO change_record FROM agent_requirement_change_sets change_set
    WHERE change_set.id = p_change_set_id AND change_set.journey_id = p_journey_id;

    IF run_record.id IS NULL OR review_record.id IS NULL OR publish_record.id IS NULL
       OR journey_record.id IS NULL OR change_record.id IS NULL
       OR run_record.workspace_id <> p_workspace_id
       OR run_record.route_journey <> 'J1_REQUIREMENTS_TO_TESTS'
       OR run_record.tenant_id <> BTRIM(p_tenant_id)
       OR run_record.project_id <> p_project_id OR run_record.session_id <> p_session_id
       OR review_record.capability_id <> 'qa.tests.review'
       OR journey_record.workspace_id <> p_workspace_id
       OR journey_record.tenant_id <> BTRIM(p_tenant_id)
       OR journey_record.project_id <> p_project_id OR journey_record.session_id <> p_session_id
       OR change_record.change_set_hash <> LOWER(p_change_set_hash) THEN
        RAISE EXCEPTION 'J1 exact review, change set, or publish child is unavailable'
            USING ERRCODE = '55001';
    END IF;

    SELECT * INTO existing_pause FROM agent_requirement_publish_pauses pause
    WHERE pause.change_set_id = p_change_set_id OR pause.publish_task_id = publish_record.queue_task_id;
    IF FOUND THEN
        IF existing_pause.workspace_id <> p_workspace_id OR existing_pause.run_id <> p_run_id
           OR existing_pause.review_step_id <> p_review_step_id
           OR existing_pause.review_task_id <> review_record.queue_task_id
           OR existing_pause.publish_step_id <> publish_record.id
           OR existing_pause.publish_task_id <> publish_record.queue_task_id
           OR existing_pause.journey_id <> p_journey_id
           OR existing_pause.change_set_id <> p_change_set_id
           OR existing_pause.change_set_hash <> LOWER(p_change_set_hash)
           OR existing_pause.tenant_id <> BTRIM(p_tenant_id)
           OR existing_pause.project_id <> p_project_id
           OR existing_pause.session_id <> p_session_id THEN
            RAISE EXCEPTION 'J1 publish pause is bound to different input' USING ERRCODE = '23505';
        END IF;
        SELECT request.* INTO approval_record
        FROM agent_requirement_publish_pause_approvals link
        JOIN agent_requirement_change_set_approval_requests request
          ON request.approval_id = link.approval_id
        WHERE link.pause_id = existing_pause.pause_id AND link.sequence_no = 1;
        RETURN QUERY SELECT existing_pause.pause_id, existing_pause.publication_id,
            existing_pause.publish_step_id, existing_pause.publish_task_id,
            approval_record.approval_id, approval_record.expires_at;
        RETURN;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM agent_runtime_tasks task
        WHERE task.id = review_record.queue_task_id
          AND task.board_id = run_record.board_id
          AND task.status IN ('CLAIMED', 'RUNNING')
    ) THEN
        RAISE EXCEPTION 'A new J1 publish pause requires the active exact review task'
            USING ERRCODE = '55001';
    END IF;

    v_pause_id := gen_random_uuid();
    v_publication_id := gen_random_uuid();
    v_approval_id := gen_random_uuid();
    v_key := 'j1-auto:' || p_run_id::TEXT || ':' || substring(LOWER(p_change_set_hash), 1, 16);

    INSERT INTO agent_requirement_publish_pauses(
        pause_id, workspace_id, run_id, review_step_id, review_task_id,
        publish_step_id, publish_task_id, journey_id, change_set_id,
        change_set_hash, tenant_id, project_id, session_id, publication_id, created_at
    ) VALUES (
        v_pause_id, p_workspace_id, p_run_id, p_review_step_id, review_record.queue_task_id,
        publish_record.id, publish_record.queue_task_id, p_journey_id, p_change_set_id,
        LOWER(p_change_set_hash), BTRIM(p_tenant_id), p_project_id, p_session_id,
        v_publication_id, v_linked_at
    );

    SELECT request.* INTO approval_record
    FROM append_requirement_change_set_approval_request(
        v_approval_id, p_workspace_id, p_journey_id, p_change_set_id,
        LOWER(p_change_set_hash), BTRIM(p_tenant_id), p_project_id, p_session_id,
        'workspace-run:' || p_run_id::TEXT, v_key
    ) request;

    INSERT INTO agent_requirement_publish_pause_approvals(
        pause_id, sequence_no, approval_id, linked_at, link_hash
    ) VALUES (
        v_pause_id, 1, v_approval_id, v_linked_at,
        requirement_publish_pause_link_hash(v_pause_id, 1, v_approval_id, v_linked_at)
    );

    RETURN QUERY SELECT v_pause_id, v_publication_id, publish_record.id,
        publish_record.queue_task_id, v_approval_id, approval_record.expires_at;
END;
$$;

CREATE OR REPLACE FUNCTION renew_requirement_publish_pause(
    p_pause_id UUID,
    p_requested_by VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS SETOF agent_requirement_change_set_approval_requests
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_requirement_publish_pauses%ROWTYPE;
    latest_request agent_requirement_change_set_approval_requests%ROWTYPE;
    latest_decision agent_requirement_change_set_approval_decisions%ROWTYPE;
    new_request agent_requirement_change_set_approval_requests%ROWTYPE;
    existing_request agent_requirement_change_set_approval_requests%ROWTYPE;
    next_sequence INTEGER;
    next_approval UUID;
    linked_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    expires_at TIMESTAMP WITH TIME ZONE;
    request_hash CHAR(64);
    latest_journey_state VARCHAR;
BEGIN
    IF p_pause_id IS NULL OR NULLIF(BTRIM(p_requested_by), '') IS NULL
       OR LENGTH(BTRIM(p_requested_by)) > 160
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J1 publish approval renewal is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 413));
    SELECT * INTO pause_record FROM agent_requirement_publish_pauses pause
    WHERE pause.pause_id = p_pause_id;
    SELECT request.* INTO latest_request
    FROM agent_requirement_publish_pause_approvals link
    JOIN agent_requirement_change_set_approval_requests request
      ON request.approval_id = link.approval_id
    WHERE link.pause_id = p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT MAX(link.sequence_no) INTO next_sequence
    FROM agent_requirement_publish_pause_approvals link
    WHERE link.pause_id = p_pause_id;
    IF pause_record.pause_id IS NULL OR latest_request.approval_id IS NULL THEN
        RAISE EXCEPTION 'J1 publish pause is absent' USING ERRCODE = '55001';
    END IF;
    SELECT * INTO existing_request
    FROM agent_requirement_change_set_approval_requests request
    WHERE request.workspace_id = pause_record.workspace_id
      AND request.idempotency_key = BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing_request.journey_id <> pause_record.journey_id
           OR existing_request.change_set_id <> pause_record.change_set_id
           OR existing_request.change_set_hash <> pause_record.change_set_hash
           OR existing_request.tenant_id <> pause_record.tenant_id
           OR existing_request.project_id <> pause_record.project_id
           OR existing_request.session_id <> pause_record.session_id
           OR existing_request.requested_by <> BTRIM(p_requested_by)
           OR NOT EXISTS (
                SELECT 1 FROM agent_requirement_publish_pause_approvals link
                WHERE link.pause_id = p_pause_id
                  AND link.approval_id = existing_request.approval_id
           ) THEN
            RAISE EXCEPTION 'J1 publish renewal key is bound to different input'
                USING ERRCODE = '23505';
        END IF;
        RETURN NEXT existing_request;
        RETURN;
    END IF;
    SELECT * INTO latest_decision FROM agent_requirement_change_set_approval_decisions decision
    WHERE decision.approval_id = latest_request.approval_id;
    IF latest_decision.decision = 'APPROVED' AND latest_request.expires_at > linked_at THEN
        RAISE EXCEPTION 'Current J1 publish approval is already approved'
            USING ERRCODE = '55000';
    END IF;
    IF EXISTS (
        SELECT 1 FROM agent_requirement_publish_resume_events resume
        WHERE resume.pause_id = p_pause_id
    ) THEN
        RAISE EXCEPTION 'J1 publish task has already resumed' USING ERRCODE = '55000';
    END IF;
    SELECT event.state INTO latest_journey_state
    FROM agent_requirement_journey_events event
    WHERE event.journey_id = pause_record.journey_id
    ORDER BY event.sequence_no DESC LIMIT 1;
    IF latest_journey_state <> 'READY_FOR_APPROVAL' THEN
        RAISE EXCEPTION 'J1 publish pause can only be renewed before server approval is persisted'
            USING ERRCODE = '55000';
    END IF;
    next_sequence := next_sequence + 1;
    next_approval := gen_random_uuid();
    expires_at := linked_at + INTERVAL '30 minutes';
    request_hash := requirement_change_set_approval_request_hash(
        next_approval, pause_record.workspace_id, pause_record.journey_id,
        pause_record.change_set_id, pause_record.change_set_hash,
        pause_record.tenant_id, pause_record.project_id, pause_record.session_id,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), linked_at, expires_at);
    INSERT INTO agent_requirement_change_set_approval_requests(
        approval_id, workspace_id, journey_id, change_set_id, change_set_hash,
        tenant_id, project_id, session_id, requested_by, idempotency_key,
        requested_at, expires_at, request_hash
    ) VALUES (
        next_approval, pause_record.workspace_id, pause_record.journey_id,
        pause_record.change_set_id, pause_record.change_set_hash,
        pause_record.tenant_id, pause_record.project_id, pause_record.session_id,
        BTRIM(p_requested_by), BTRIM(p_idempotency_key), linked_at, expires_at,
        request_hash
    ) RETURNING * INTO new_request;
    INSERT INTO agent_requirement_publish_pause_approvals(
        pause_id, sequence_no, approval_id, linked_at, link_hash
    ) VALUES (
        p_pause_id, next_sequence, next_approval, linked_at,
        requirement_publish_pause_link_hash(
            p_pause_id, next_sequence, next_approval, linked_at)
    );
    RETURN NEXT new_request;
END;
$$;

CREATE OR REPLACE FUNCTION wait_requirement_publish_approval(
    p_pause_id UUID,
    p_task_id UUID,
    p_worker_id VARCHAR,
    p_fencing_token BIGINT,
    p_failure_code VARCHAR,
    p_disposition VARCHAR
)
RETURNS TABLE(task_status VARCHAR, approval_id UUID, approval_state VARCHAR)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_requirement_publish_pauses%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    lease_record agent_runtime_task_leases%ROWTYPE;
    request_record agent_requirement_change_set_approval_requests%ROWTYPE;
    decision_record agent_requirement_change_set_approval_decisions%ROWTYPE;
    resume_record agent_requirement_publish_resume_events%ROWTYPE;
    next_status VARCHAR;
    current_state VARCHAR;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    event_id UUID := gen_random_uuid();
BEGIN
    IF p_pause_id IS NULL OR p_task_id IS NULL OR p_fencing_token IS NULL
       OR NULLIF(BTRIM(p_worker_id), '') IS NULL OR LENGTH(BTRIM(p_worker_id)) > 160
       OR p_failure_code !~ '^[A-Z0-9][A-Z0-9_:-]{0,159}$'
       OR p_disposition NOT IN ('BLOCKED', 'NOT_EVALUATED') THEN
        RAISE EXCEPTION 'J1 approval wait transition is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 414));
    SELECT * INTO pause_record FROM agent_requirement_publish_pauses pause
    WHERE pause.pause_id = p_pause_id;
    SELECT * INTO task_record FROM agent_runtime_tasks task WHERE task.id = p_task_id FOR UPDATE;
    SELECT * INTO lease_record FROM agent_runtime_task_leases lease WHERE lease.task_id = p_task_id;
    SELECT request.* INTO request_record
    FROM agent_requirement_publish_pause_approvals link
    JOIN agent_requirement_change_set_approval_requests request
      ON request.approval_id = link.approval_id
    WHERE link.pause_id = p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    IF request_record.approval_id IS NOT NULL THEN
        SELECT * INTO decision_record FROM agent_requirement_change_set_approval_decisions decision
        WHERE decision.approval_id = request_record.approval_id;
    END IF;
    current_state := CASE
        WHEN request_record.approval_id IS NULL THEN 'MISSING'
        WHEN decision_record.decision = 'APPROVED' AND request_record.expires_at > database_now THEN 'APPROVED'
        WHEN decision_record.decision = 'REJECTED' THEN 'REJECTED'
        WHEN request_record.expires_at <= database_now THEN 'EXPIRED'
        ELSE 'PENDING'
    END;
    IF pause_record.pause_id IS NOT NULL
       AND pause_record.publish_task_id = p_task_id
       AND task_record.id IS NOT NULL
       AND task_record.claim_version = p_fencing_token
       AND task_record.status IN ('WAITING_APPROVAL', 'QUEUED')
       AND lease_record.task_id IS NULL
       AND NOT EXISTS (
            SELECT 1 FROM agent_task_workspace_step_receipts receipt
            WHERE receipt.step_id = pause_record.publish_step_id
       )
       AND EXISTS (
            SELECT 1 FROM agent_task_workspace_step_events event
            WHERE event.step_id = pause_record.publish_step_id
              AND event.event_type IN (
                  'J1_APPROVAL_WAIT_STARTED', 'J1_APPROVAL_RACE_REQUEUED')
       ) THEN
        RETURN QUERY SELECT task_record.status, request_record.approval_id, current_state;
        RETURN;
    END IF;
    IF pause_record.pause_id IS NULL OR pause_record.publish_task_id <> p_task_id
       OR task_record.id IS NULL OR task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR task_record.claim_version <> p_fencing_token
       OR lease_record.task_id IS NULL OR lease_record.worker_id <> BTRIM(p_worker_id)
       OR lease_record.fencing_token <> p_fencing_token OR lease_record.expires_at <= database_now
       OR EXISTS (
            SELECT 1 FROM agent_task_workspace_step_receipts receipt
            WHERE receipt.step_id = pause_record.publish_step_id
       ) THEN
        RAISE EXCEPTION 'J1 approval wait task lease is absent, stale, or already receipted'
            USING ERRCODE = '55000';
    END IF;
    next_status := CASE WHEN current_state = 'APPROVED' THEN 'QUEUED' ELSE 'WAITING_APPROVAL' END;

    PERFORM set_config('app.j1_approval_transition_task', p_task_id::TEXT, TRUE);
    UPDATE agent_runtime_tasks task
    SET status = next_status, blocked_reason = NULL, updated_at = database_now
    WHERE task.id = p_task_id AND task.status IN ('CLAIMED', 'RUNNING')
      AND task.claim_version = p_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'J1 approval wait lost the task fence' USING ERRCODE = '55000';
    END IF;
    DELETE FROM agent_runtime_task_leases lease
    WHERE lease.task_id = p_task_id AND lease.worker_id = BTRIM(p_worker_id)
      AND lease.fencing_token = p_fencing_token;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'J1 approval wait lost the lease fence' USING ERRCODE = '55000';
    END IF;

    IF current_state = 'APPROVED' THEN
        resume_record.resume_id := gen_random_uuid();
        INSERT INTO agent_requirement_publish_resume_events(
            resume_id, pause_id, approval_id, publish_task_id,
            decision_hash, resumed_at, resume_hash
        ) VALUES (
            resume_record.resume_id, p_pause_id, request_record.approval_id, p_task_id,
            decision_record.decision_hash, database_now,
            requirement_publish_resume_hash(
                resume_record.resume_id, p_pause_id, request_record.approval_id,
                p_task_id, decision_record.decision_hash, database_now)
        ) ON CONFLICT (pause_id) DO NOTHING;
        -- The exact resume row is normally written by the decision path. A race is
        -- still safe because the task is only requeued after the approved row was locked.
    END IF;

    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, step_status, details_json, created_at
    ) VALUES (
        event_id, pause_record.run_id, pause_record.publish_step_id,
        CASE WHEN next_status = 'QUEUED'
            THEN 'J1_APPROVAL_RACE_REQUEUED' ELSE 'J1_APPROVAL_WAIT_STARTED' END,
        next_status,
        jsonb_build_object(
            'pauseId', p_pause_id, 'approvalId', request_record.approval_id,
            'approvalState', current_state, 'failureCode', BTRIM(p_failure_code),
            'disposition', p_disposition
        )::TEXT,
        database_now
    );
    RETURN QUERY SELECT next_status, request_record.approval_id, current_state;
END;
$$;

CREATE OR REPLACE FUNCTION resume_requirement_publish_after_approval(
    p_pause_id UUID,
    p_approval_id UUID
)
RETURNS TABLE(task_status VARCHAR, resumed_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_requirement_publish_pauses%ROWTYPE;
    request_record agent_requirement_change_set_approval_requests%ROWTYPE;
    decision_record agent_requirement_change_set_approval_decisions%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    existing_resume agent_requirement_publish_resume_events%ROWTYPE;
    resume_id UUID := gen_random_uuid();
    resume_hash CHAR(64);
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    inserted_new BOOLEAN := FALSE;
BEGIN
    IF p_pause_id IS NULL OR p_approval_id IS NULL THEN
        RAISE EXCEPTION 'J1 approval resume coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 415));
    SELECT * INTO pause_record FROM agent_requirement_publish_pauses pause
    WHERE pause.pause_id = p_pause_id;
    SELECT * INTO existing_resume FROM agent_requirement_publish_resume_events resume
    WHERE resume.pause_id = p_pause_id;
    IF FOUND THEN
        SELECT * INTO task_record FROM agent_runtime_tasks task
        WHERE task.id = pause_record.publish_task_id FOR UPDATE;
        IF pause_record.pause_id IS NULL OR task_record.id IS NULL
           OR existing_resume.approval_id <> p_approval_id
           OR existing_resume.publish_task_id <> pause_record.publish_task_id THEN
            RAISE EXCEPTION 'J1 publish pause was resumed by a different approval'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT task_record.status, FALSE;
        RETURN;
    END IF;
    SELECT request.* INTO request_record
    FROM agent_requirement_publish_pause_approvals link
    JOIN agent_requirement_change_set_approval_requests request
      ON request.approval_id = link.approval_id
    WHERE link.pause_id = p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT * INTO decision_record FROM agent_requirement_change_set_approval_decisions decision
    WHERE decision.approval_id = p_approval_id;
    IF pause_record.pause_id IS NULL OR request_record.approval_id <> p_approval_id
       OR decision_record.decision <> 'APPROVED'
       OR request_record.expires_at <= database_now THEN
        RAISE EXCEPTION 'J1 publish resume requires the latest unexpired exact APPROVED decision'
            USING ERRCODE = '42501';
    END IF;
    SELECT * INTO task_record FROM agent_runtime_tasks task
    WHERE task.id = pause_record.publish_task_id FOR UPDATE;
    IF task_record.id IS NULL OR task_record.status IN (
        'FAILED', 'BLOCKED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED'
    ) THEN
        RAISE EXCEPTION 'J1 publish task cannot be resumed from its current status'
            USING ERRCODE = '55000';
    END IF;
    resume_hash := requirement_publish_resume_hash(
        resume_id, p_pause_id, p_approval_id, pause_record.publish_task_id,
        decision_record.decision_hash, database_now);
    INSERT INTO agent_requirement_publish_resume_events(
        resume_id, pause_id, approval_id, publish_task_id,
        decision_hash, resumed_at, resume_hash
    ) VALUES (
        resume_id, p_pause_id, p_approval_id, pause_record.publish_task_id,
        decision_record.decision_hash, database_now, resume_hash
    );
    inserted_new := TRUE;

    IF task_record.status = 'WAITING_APPROVAL' THEN
        PERFORM set_config(
            'app.j1_approval_transition_task', pause_record.publish_task_id::TEXT, TRUE);
        UPDATE agent_runtime_tasks task
        SET status = 'QUEUED', blocked_reason = NULL, updated_at = database_now
        WHERE task.id = pause_record.publish_task_id AND task.status = 'WAITING_APPROVAL';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J1 publish task lost its waiting state' USING ERRCODE = '55000';
        END IF;
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, step_status, details_json, created_at
        ) VALUES (
            gen_random_uuid(), pause_record.run_id, pause_record.publish_step_id,
            'J1_APPROVAL_RESUMED', 'QUEUED',
            jsonb_build_object(
                'pauseId', p_pause_id, 'approvalId', p_approval_id,
                'decisionHash', decision_record.decision_hash
            )::TEXT,
            database_now
        );
        task_record.status := 'QUEUED';
    END IF;
    RETURN QUERY SELECT task_record.status, inserted_new;
END;
$$;

CREATE OR REPLACE FUNCTION publish_requirement_change_set_to_local_tms(
    p_publication_id UUID,
    p_request_hash VARCHAR
)
RETURNS TEXT
LANGUAGE plpgsql
AS $$
DECLARE
    publication_record agent_requirement_tms_publications%ROWTYPE;
    approval_record agent_requirement_publication_approvals%ROWTYPE;
    existing_receipt agent_requirement_local_tms_receipts%ROWTYPE;
    project_status VARCHAR;
    request_document JSONB;
    operation JSONB;
    candidate JSONB;
    operation_index INTEGER;
    candidate_id UUID;
    target_case_id UUID;
    remote_case_id UUID;
    remote_revision BIGINT;
    mapped_type VARCHAR;
    mapped_priority VARCHAR;
    preconditions_text TEXT;
    expected_text TEXT;
    traceability JSONB;
    receipt_id UUID;
    server_receipt_id VARCHAR;
    published_cases JSONB;
    confirmation JSONB;
    confirmation_text TEXT;
    confirmation_hash CHAR(64);
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_publication_id IS NULL OR p_request_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Local TMS publication coordinates are invalid' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_publication_id::TEXT, 416));
    SELECT * INTO publication_record FROM agent_requirement_tms_publications publication
    WHERE publication.publication_id = p_publication_id FOR UPDATE;
    IF publication_record.publication_id IS NULL
       OR publication_record.request_hash <> LOWER(p_request_hash)
       OR publication_record.request_hash <> encode(
            digest(convert_to(publication_record.request_json, 'UTF8'), 'sha256'), 'hex')
       OR publication_record.claim_token IS NULL
       OR publication_record.claim_until <= database_now THEN
        RAISE EXCEPTION 'Local TMS publication is absent, substituted, or not actively claimed'
            USING ERRCODE = '55000';
    END IF;
    SELECT * INTO existing_receipt FROM agent_requirement_local_tms_receipts receipt
    WHERE receipt.publication_id = p_publication_id;
    IF FOUND THEN
        IF existing_receipt.request_hash <> LOWER(p_request_hash) THEN
            RAISE EXCEPTION 'Local TMS receipt belongs to different exact input'
                USING ERRCODE = '23505';
        END IF;
        RETURN existing_receipt.confirmation_json;
    END IF;
    SELECT * INTO approval_record FROM agent_requirement_publication_approvals approval
    WHERE approval.approval_id = publication_record.approval_id;
    SELECT project.status::TEXT INTO project_status FROM test_case_projects project
    WHERE project.id = publication_record.project_id;
    IF approval_record.approval_id IS NULL
       OR approval_record.workspace_id <> publication_record.workspace_id
       OR approval_record.journey_id <> publication_record.journey_id
       OR approval_record.change_set_id <> publication_record.change_set_id
       OR approval_record.tenant_id <> publication_record.tenant_id
       OR approval_record.project_id <> publication_record.project_id
       OR approval_record.session_id <> publication_record.session_id
       OR approval_record.expires_at <= database_now
       OR project_status IS DISTINCT FROM 'ACTIVE' THEN
        RAISE EXCEPTION 'Local TMS project or current exact approval is unavailable'
            USING ERRCODE = '55001';
    END IF;
    BEGIN
        request_document := publication_record.request_json::JSONB;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Stored exact publication request is invalid JSON' USING ERRCODE = '22023';
    END;
    IF request_document->>'publicationId' IS DISTINCT FROM p_publication_id::TEXT
       OR request_document->>'workspaceId' IS DISTINCT FROM publication_record.workspace_id::TEXT
       OR request_document->>'journeyId' IS DISTINCT FROM publication_record.journey_id::TEXT
       OR request_document->>'changeSetId' IS DISTINCT FROM publication_record.change_set_id::TEXT
       OR request_document->>'changeSetHash' IS DISTINCT FROM approval_record.change_set_hash
       OR request_document->>'tenantId' IS DISTINCT FROM publication_record.tenant_id
       OR request_document->>'projectId' IS DISTINCT FROM publication_record.project_id::TEXT
       OR request_document->>'sessionId' IS DISTINCT FROM publication_record.session_id::TEXT
       OR request_document->>'idempotencyKey' IS DISTINCT FROM publication_record.idempotency_key
       OR jsonb_typeof(request_document->'operations') IS DISTINCT FROM 'array'
       OR jsonb_typeof(request_document->'testCases') IS DISTINCT FROM 'array'
       OR jsonb_array_length(request_document->'operations') = 0
       OR jsonb_array_length(request_document->'operations')
          <> jsonb_array_length(request_document->'testCases') THEN
        RAISE EXCEPTION 'Stored exact publication request shape is invalid'
            USING ERRCODE = '22023';
    END IF;
    IF (SELECT COUNT(DISTINCT value->>'candidateCaseId')
        FROM jsonb_array_elements(request_document->'operations') item(value))
           <> jsonb_array_length(request_document->'operations')
       OR (SELECT COUNT(DISTINCT value->>'testCaseId')
           FROM jsonb_array_elements(request_document->'testCases') item(value))
           <> jsonb_array_length(request_document->'testCases')
       OR EXISTS (
            (SELECT value->>'candidateCaseId'
             FROM jsonb_array_elements(request_document->'operations') item(value)
             EXCEPT
             SELECT value->>'testCaseId'
             FROM jsonb_array_elements(request_document->'testCases') item(value))
            UNION ALL
            (SELECT value->>'testCaseId'
             FROM jsonb_array_elements(request_document->'testCases') item(value)
             EXCEPT
             SELECT value->>'candidateCaseId'
             FROM jsonb_array_elements(request_document->'operations') item(value))
       ) THEN
        RAISE EXCEPTION 'Stored exact publication operation/candidate set is invalid'
            USING ERRCODE = '22023';
    END IF;
    IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements(request_document->'operations') first_operation(value)
        JOIN jsonb_array_elements(request_document->'operations') second_operation(value)
          ON first_operation.value->>'targetTmsCaseId' = second_operation.value->>'targetTmsCaseId'
         AND first_operation.value->>'candidateCaseId' <> second_operation.value->>'candidateCaseId'
        WHERE first_operation.value->>'action' = 'UPDATE'
          AND second_operation.value->>'action' = 'UPDATE'
    ) THEN
        RAISE EXCEPTION 'One TMS case cannot be updated by multiple approved candidates'
            USING ERRCODE = '22023';
    END IF;

    FOR operation, operation_index IN
        SELECT item.value, item.ordinality::INTEGER
        FROM jsonb_array_elements(request_document->'operations')
             WITH ORDINALITY item(value, ordinality)
        ORDER BY item.ordinality
    LOOP
        BEGIN
            candidate_id := (operation->>'candidateCaseId')::UUID;
        EXCEPTION WHEN OTHERS THEN
            RAISE EXCEPTION 'Local TMS operation candidate id is invalid' USING ERRCODE = '22023';
        END;
        SELECT item.value INTO candidate
        FROM jsonb_array_elements(request_document->'testCases') item(value)
        WHERE item.value->>'testCaseId' = candidate_id::TEXT;
        IF candidate IS NULL OR operation->>'action' NOT IN ('CREATE', 'UPDATE')
           OR NULLIF(BTRIM(candidate->>'title'), '') IS NULL
           OR LENGTH(BTRIM(candidate->>'title')) > 500
           OR NULLIF(BTRIM(candidate->>'stableKey'), '') IS NULL
           OR jsonb_typeof(candidate->'steps') IS DISTINCT FROM 'array'
           OR jsonb_array_length(candidate->'steps') = 0
           OR jsonb_typeof(candidate->'preconditions') IS DISTINCT FROM 'array'
           OR jsonb_typeof(candidate->'criterionIds') IS DISTINCT FROM 'array'
           OR jsonb_typeof(candidate->'riskIds') IS DISTINCT FROM 'array'
           OR jsonb_array_length(candidate->'criterionIds')
              + jsonb_array_length(candidate->'riskIds') = 0
           OR EXISTS (
                SELECT 1 FROM jsonb_array_elements(candidate->'steps') step(value)
                WHERE NULLIF(BTRIM(step.value->>'action'), '') IS NULL
                   OR NULLIF(BTRIM(step.value->>'expectedResult'), '') IS NULL
           ) THEN
            RAISE EXCEPTION 'Local TMS candidate is invalid or has no traceability'
                USING ERRCODE = '22023';
        END IF;

        mapped_type := CASE candidate->>'kind'
            WHEN 'POSITIVE' THEN 'POSITIVE'
            WHEN 'NEGATIVE' THEN 'NEGATIVE'
            WHEN 'BOUNDARY' THEN 'EDGE_CASE'
            WHEN 'SECURITY' THEN 'SECURITY'
            WHEN 'INTEGRATION' THEN 'INTEGRATION'
            WHEN 'ACCESSIBILITY' THEN 'USABILITY'
            ELSE NULL
        END;
        mapped_priority := CASE candidate->>'priority'
            WHEN 'CRITICAL' THEN 'CRITICAL'
            WHEN 'HIGH' THEN 'HIGH'
            WHEN 'MEDIUM' THEN 'MEDIUM'
            WHEN 'LOW' THEN 'LOW'
            ELSE NULL
        END;
        IF mapped_type IS NULL OR mapped_priority IS NULL THEN
            RAISE EXCEPTION 'Local TMS candidate type or priority is unsupported'
                USING ERRCODE = '22023';
        END IF;
        SELECT COALESCE(string_agg(value, E'\n' ORDER BY ordinality), '')
        INTO preconditions_text
        FROM jsonb_array_elements_text(COALESCE(candidate->'preconditions', '[]'::JSONB))
             WITH ORDINALITY item(value, ordinality);
        SELECT string_agg(BTRIM(value->>'expectedResult'), E'\n' ORDER BY ordinality)
        INTO expected_text
        FROM jsonb_array_elements(candidate->'steps') WITH ORDINALITY item(value, ordinality);
        traceability := jsonb_build_object(
            'schemaVersion', 'j1-tms-traceability-v1',
            'publicationId', p_publication_id,
            'requestHash', publication_record.request_hash,
            'candidateCaseId', candidate_id,
            'stableKey', candidate->>'stableKey',
            'criterionIds', candidate->'criterionIds',
            'riskIds', candidate->'riskIds',
            'tags', COALESCE(candidate->'tags', '[]'::JSONB)
        );

        IF operation->>'action' = 'CREATE' THEN
            IF COALESCE(operation->>'targetTmsCaseId', '') <> '' THEN
                RAISE EXCEPTION 'Local TMS CREATE unexpectedly has a target id'
                    USING ERRCODE = '22023';
            END IF;
            INSERT INTO test_cases(
                project_id, source_id, title, description, type, priority, status,
                preconditions, steps, expected_result, test_data, automated,
                created_by, created_at, updated_by, updated_at,
                approved_by, approved_at, j1_revision
            ) VALUES (
                publication_record.project_id, NULL, BTRIM(candidate->>'title'),
                'Published from exact J1 change set ' || publication_record.change_set_id::TEXT,
                mapped_type, mapped_priority, 'ACTIVE', preconditions_text,
                candidate->'steps', expected_text, traceability, FALSE,
                approval_record.approved_by, database_now, approval_record.approved_by,
                database_now, approval_record.approved_by, approval_record.approved_at, 1
            ) RETURNING id, j1_revision INTO remote_case_id, remote_revision;
        ELSE
            BEGIN
                target_case_id := (operation->>'targetTmsCaseId')::UUID;
            EXCEPTION WHEN OTHERS THEN
                RAISE EXCEPTION 'Local TMS UPDATE target id is invalid' USING ERRCODE = '22023';
            END;
            UPDATE test_cases test_case
            SET title = BTRIM(candidate->>'title'),
                description = 'Published from exact J1 change set '
                    || publication_record.change_set_id::TEXT,
                type = mapped_type, priority = mapped_priority, status = 'ACTIVE',
                preconditions = preconditions_text, steps = candidate->'steps',
                expected_result = expected_text, test_data = traceability,
                updated_by = approval_record.approved_by, updated_at = database_now,
                approved_by = approval_record.approved_by,
                approved_at = approval_record.approved_at,
                j1_revision = test_case.j1_revision + 1
            WHERE test_case.id = target_case_id
              AND test_case.project_id = publication_record.project_id
              AND test_case.status <> 'ARCHIVED'
            RETURNING id, j1_revision INTO remote_case_id, remote_revision;
            IF remote_case_id IS NULL THEN
                RAISE EXCEPTION 'Local TMS UPDATE target is absent from the exact project'
                    USING ERRCODE = '55001';
            END IF;
        END IF;

        INSERT INTO agent_requirement_local_tms_case_results(
            publication_id, operation_order, candidate_case_id,
            action, remote_case_id, remote_revision
        ) VALUES (
            p_publication_id, operation_index, candidate_id,
            operation->>'action', remote_case_id, remote_revision
        );
        candidate := NULL;
        remote_case_id := NULL;
        remote_revision := NULL;
    END LOOP;

    IF (SELECT COUNT(*) FROM agent_requirement_local_tms_case_results result
        WHERE result.publication_id = p_publication_id)
       <> jsonb_array_length(request_document->'operations') THEN
        RAISE EXCEPTION 'Local TMS did not publish the exact operation set'
            USING ERRCODE = 'P4112';
    END IF;

    SELECT jsonb_agg(jsonb_build_object(
        'candidateCaseId', result.candidate_case_id,
        'action', result.action,
        'remoteCaseId', result.remote_case_id::TEXT,
        'remoteRevision', result.remote_revision::TEXT
    ) ORDER BY result.operation_order)
    INTO published_cases
    FROM agent_requirement_local_tms_case_results result
    WHERE result.publication_id = p_publication_id;

    receipt_id := gen_random_uuid();
    server_receipt_id := 'local-tms:' || receipt_id::TEXT;
    confirmation := jsonb_build_object(
        'receiptId', receipt_id,
        'publicationId', publication_record.publication_id,
        'workspaceId', publication_record.workspace_id,
        'journeyId', publication_record.journey_id,
        'changeSetId', publication_record.change_set_id,
        'idempotencyKey', publication_record.idempotency_key,
        'requestHash', publication_record.request_hash,
        'serverId', 'qa-agent-platform-tms-v1',
        'serverReceiptId', server_receipt_id,
        'publishedCases', published_cases,
        'confirmedAt', database_now
    );
    confirmation_text := confirmation::TEXT;
    confirmation_hash := encode(
        digest(convert_to(confirmation_text, 'UTF8'), 'sha256'), 'hex')::CHAR(64);
    INSERT INTO agent_requirement_local_tms_receipts(
        receipt_id, publication_id, request_hash, server_id, server_receipt_id,
        confirmation_hash, confirmation_json, confirmed_at
    ) VALUES (
        receipt_id, p_publication_id, publication_record.request_hash,
        'qa-agent-platform-tms-v1', server_receipt_id,
        confirmation_hash, confirmation_text, database_now
    );
    RETURN confirmation_text;
END;
$$;

COMMENT ON COLUMN test_cases.j1_revision IS
    'Monotonic local TMS revision returned by the exact J1 publication server.';
COMMENT ON TABLE agent_requirement_publish_pauses IS
    'Immutable J1 review-to-publication coordinates; the publish task waits without a success receipt.';
COMMENT ON TABLE agent_requirement_publish_pause_approvals IS
    'Append-only sequence of exact approval requests for one J1 publication pause.';
COMMENT ON TABLE agent_requirement_publish_resume_events IS
    'Exactly-once evidence that the latest current APPROVED decision released a J1 publish task.';
COMMENT ON TABLE agent_requirement_local_tms_receipts IS
    'Immutable real local TMS server confirmations backed by transactional test_cases writes.';
