-- J4 durable human-review boundary.  Every row is append-only; the runtime
-- task resumes only after an authenticated user other than the run creator
-- has made one exact decision for every finding in the immutable package.

CREATE TABLE IF NOT EXISTS agent_exploratory_review_pauses
(
    pause_id          UUID PRIMARY KEY,
    review_id         UUID                     NOT NULL UNIQUE,
    package_id        UUID                     NOT NULL UNIQUE
        REFERENCES agent_exploratory_findings(package_id) ON DELETE RESTRICT,
    journey_id        UUID                     NOT NULL
        REFERENCES agent_exploratory_plans(journey_id) ON DELETE RESTRICT,
    browser_run_id    UUID                     NOT NULL
        REFERENCES agent_exploratory_runs(run_id) ON DELETE RESTRICT,
    workspace_id      UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    workspace_run_id  UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    assistant_run_id  UUID                     NOT NULL UNIQUE
        REFERENCES agent_qa_assistant_run_bindings(assistant_run_id) ON DELETE RESTRICT,
    review_step_id    UUID                     NOT NULL UNIQUE
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    review_task_id    UUID                     NOT NULL UNIQUE
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    package_hash      CHAR(64)                 NOT NULL,
    run_hash          CHAR(64)                 NOT NULL,
    requested_by      VARCHAR(160)             NOT NULL,
    idempotency_key   VARCHAR(200)             NOT NULL UNIQUE,
    requested_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    pause_hash        CHAR(64)                 NOT NULL UNIQUE,
    recorded_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_exploratory_review_pause_hashes CHECK (
        package_hash ~ '^[0-9a-f]{64}$'
        AND run_hash ~ '^[0-9a-f]{64}$'
        AND pause_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_review_pause_text CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND LENGTH(BTRIM(requested_by)) <= 160
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(idempotency_key)) <= 200
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_review_pause_scope
    ON agent_exploratory_review_pauses(workspace_id, assistant_run_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS agent_exploratory_finding_review_decisions
(
    decision_id        UUID PRIMARY KEY,
    pause_id           UUID                     NOT NULL
        REFERENCES agent_exploratory_review_pauses(pause_id) ON DELETE RESTRICT,
    package_id         UUID                     NOT NULL
        REFERENCES agent_exploratory_findings(package_id) ON DELETE RESTRICT,
    finding_id         UUID                     NOT NULL,
    verdict            VARCHAR(32)              NOT NULL,
    reproduced_by_human BOOLEAN                 NOT NULL,
    reviewer_subject   VARCHAR(160)             NOT NULL,
    note_hash          CHAR(64)                 NOT NULL,
    idempotency_key    VARCHAR(200)             NOT NULL UNIQUE,
    decided_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash      CHAR(64)                 NOT NULL UNIQUE,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_exploratory_finding_review_once UNIQUE (pause_id, finding_id),
    CONSTRAINT chk_agent_exploratory_finding_review_verdict CHECK (
        verdict IN ('CONFIRMED', 'REJECTED', 'NEEDS_MORE_EVIDENCE')
        AND (verdict <> 'CONFIRMED' OR reproduced_by_human)
    ),
    CONSTRAINT chk_agent_exploratory_finding_review_hashes CHECK (
        note_hash ~ '^[0-9a-f]{64}$' AND decision_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_finding_review_text CHECK (
        NULLIF(BTRIM(reviewer_subject), '') IS NOT NULL
        AND LENGTH(BTRIM(reviewer_subject)) <= 160
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(idempotency_key)) <= 200
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_finding_review_pause
    ON agent_exploratory_finding_review_decisions(pause_id, decided_at, finding_id);

CREATE OR REPLACE FUNCTION reject_agent_exploratory_review_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'J4 finding-review evidence is append-only' USING ERRCODE = '42501';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_exploratory_review_pause_append_only
    ON agent_exploratory_review_pauses;
CREATE TRIGGER trg_agent_exploratory_review_pause_append_only
    BEFORE UPDATE OR DELETE ON agent_exploratory_review_pauses
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_review_mutation();

DROP TRIGGER IF EXISTS trg_agent_exploratory_finding_review_append_only
    ON agent_exploratory_finding_review_decisions;
CREATE TRIGGER trg_agent_exploratory_finding_review_append_only
    BEFORE UPDATE OR DELETE ON agent_exploratory_finding_review_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_review_mutation();

CREATE OR REPLACE FUNCTION agent_exploratory_review_pause_hash(
    p_pause_id UUID, p_review_id UUID, p_package_id UUID,
    p_journey_id UUID, p_browser_run_id UUID, p_workspace_id UUID,
    p_workspace_run_id UUID, p_assistant_run_id UUID, p_review_step_id UUID,
    p_review_task_id UUID, p_package_hash VARCHAR, p_run_hash VARCHAR,
    p_requested_by VARCHAR, p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        'j4-finding-review-pause-v1' || chr(10)
        || p_pause_id || chr(0) || p_review_id || chr(0) || p_package_id || chr(0)
        || p_journey_id || chr(0) || p_browser_run_id || chr(0) || p_workspace_id || chr(0)
        || p_workspace_run_id || chr(0) || p_assistant_run_id || chr(0)
        || p_review_step_id || chr(0) || p_review_task_id || chr(0)
        || lower(p_package_hash) || chr(0) || lower(p_run_hash) || chr(0)
        || BTRIM(p_requested_by) || chr(0) || BTRIM(p_idempotency_key) || chr(0)
        || p_requested_at,
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_exploratory_finding_review_decision_hash(
    p_decision_id UUID, p_pause_id UUID, p_package_id UUID, p_finding_id UUID,
    p_verdict VARCHAR, p_reproduced_by_human BOOLEAN, p_reviewer_subject VARCHAR,
    p_note_hash VARCHAR, p_idempotency_key VARCHAR,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        'j4-finding-review-decision-v1' || chr(10)
        || p_decision_id || chr(0) || p_pause_id || chr(0) || p_package_id || chr(0)
        || p_finding_id || chr(0) || UPPER(BTRIM(p_verdict)) || chr(0)
        || p_reproduced_by_human || chr(0) || BTRIM(p_reviewer_subject) || chr(0)
        || lower(p_note_hash) || chr(0) || BTRIM(p_idempotency_key) || chr(0)
        || p_decided_at,
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION agent_exploratory_finding_review_receipt_hash(p_pause_id UUID)
RETURNS CHAR(64)
LANGUAGE SQL
STABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        'j4-finding-review-receipt-v1' || chr(10) || pause.pause_hash || chr(10)
        || COALESCE(string_agg(
            decision.finding_id || chr(0) || decision.verdict || chr(0)
            || decision.reproduced_by_human || chr(0) || decision.reviewer_subject || chr(0)
            || decision.note_hash || chr(0) || decision.decision_hash,
            chr(10) ORDER BY decision.finding_id::TEXT), ''),
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
    FROM agent_exploratory_review_pauses pause
    LEFT JOIN agent_exploratory_finding_review_decisions decision
      ON decision.pause_id = pause.pause_id
    WHERE pause.pause_id = p_pause_id
    GROUP BY pause.pause_hash
$$;

CREATE OR REPLACE FUNCTION register_agent_exploratory_review_pause(
    p_pause_id UUID, p_review_id UUID, p_package_id UUID,
    p_workspace_run_id UUID, p_review_step_id UUID, p_idempotency_key VARCHAR
)
RETURNS TABLE(
    pause_id UUID, review_id UUID, assistant_run_id UUID, review_task_id UUID,
    package_hash CHAR(64), run_hash CHAR(64), requested_by VARCHAR,
    requested_at TIMESTAMP WITH TIME ZONE, pause_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_exploratory_review_pauses%ROWTYPE;
    finding_record agent_exploratory_findings%ROWTYPE;
    run_record agent_task_workspace_runs%ROWTYPE;
    step_record agent_task_workspace_run_steps%ROWTYPE;
    binding_record agent_qa_assistant_run_bindings%ROWTYPE;
    v_requested_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_pause_hash CHAR(64);
    exact_key TEXT;
BEGIN
    IF p_pause_id IS NULL OR p_review_id IS NULL OR p_package_id IS NULL
       OR p_workspace_run_id IS NULL OR p_review_step_id IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 200 THEN
        RAISE EXCEPTION 'J4 review pause coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_package_id::TEXT, 398));
    SELECT * INTO existing FROM agent_exploratory_review_pauses item
    WHERE item.pause_id = p_pause_id OR item.package_id = p_package_id
       OR item.workspace_run_id = p_workspace_run_id OR item.review_step_id = p_review_step_id
       OR item.idempotency_key = BTRIM(p_idempotency_key)
    LIMIT 1;
    IF existing.pause_id IS NOT NULL THEN
        IF existing.pause_id <> p_pause_id OR existing.review_id <> p_review_id
           OR existing.package_id <> p_package_id
           OR existing.workspace_run_id <> p_workspace_run_id
           OR existing.review_step_id <> p_review_step_id
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J4 review pause replay has different coordinates' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.pause_id, existing.review_id, existing.assistant_run_id,
            existing.review_task_id, existing.package_hash, existing.run_hash,
            existing.requested_by, existing.requested_at, existing.pause_hash, FALSE;
        RETURN;
    END IF;
    SELECT * INTO finding_record FROM agent_exploratory_findings item
    WHERE item.package_id = p_package_id FOR SHARE;
    SELECT * INTO run_record FROM agent_task_workspace_runs item
    WHERE item.id = p_workspace_run_id FOR SHARE;
    SELECT * INTO step_record FROM agent_task_workspace_run_steps item
    WHERE item.id = p_review_step_id AND item.run_id = p_workspace_run_id FOR SHARE;
    SELECT * INTO binding_record FROM agent_qa_assistant_run_bindings item
    WHERE item.workspace_run_id = p_workspace_run_id FOR SHARE;
    IF finding_record.package_id IS NULL OR run_record.id IS NULL OR step_record.id IS NULL
       OR binding_record.assistant_run_id IS NULL
       OR finding_record.workspace_id <> run_record.workspace_id
       OR binding_record.workspace_id <> run_record.workspace_id
       OR binding_record.intent <> 'J4_EXPLORATORY_UI'
       OR run_record.route_journey <> 'J4_EXPLORATORY_UI'
       OR step_record.step_key <> 'finding-review'
       OR step_record.capability_id <> 'qa.ui.finding-review'
       OR NOT EXISTS (SELECT 1 FROM agent_runtime_tasks task
           WHERE task.id = step_record.queue_task_id AND task.board_id = run_record.board_id)
       OR jsonb_array_length(finding_record.findings_json::JSONB -> 'findings') < 1 THEN
        RAISE EXCEPTION 'J4 review pause is not bound to the exact finding step' USING ERRCODE = '23514';
    END IF;
    exact_key := 'j4-finding-review:' || p_workspace_run_id || ':' || p_review_step_id
        || ':' || p_package_id || ':' || substring(finding_record.package_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'J4 review pause idempotency key is not exact' USING ERRCODE = '23514';
    END IF;
    v_pause_hash := agent_exploratory_review_pause_hash(
        p_pause_id, p_review_id, p_package_id, finding_record.journey_id,
        finding_record.run_id, finding_record.workspace_id, p_workspace_run_id,
        binding_record.assistant_run_id, p_review_step_id, step_record.queue_task_id,
        finding_record.package_hash, finding_record.run_hash, run_record.created_by,
        p_idempotency_key, v_requested_at);
    INSERT INTO agent_exploratory_review_pauses(
        pause_id, review_id, package_id, journey_id, browser_run_id, workspace_id,
        workspace_run_id, assistant_run_id, review_step_id, review_task_id,
        package_hash, run_hash, requested_by, idempotency_key, requested_at, pause_hash
    ) VALUES (
        p_pause_id, p_review_id, p_package_id, finding_record.journey_id,
        finding_record.run_id, finding_record.workspace_id, p_workspace_run_id,
        binding_record.assistant_run_id, p_review_step_id, step_record.queue_task_id,
        finding_record.package_hash, finding_record.run_hash, BTRIM(run_record.created_by),
        BTRIM(p_idempotency_key), v_requested_at, v_pause_hash
    );
    RETURN QUERY SELECT p_pause_id, p_review_id, binding_record.assistant_run_id,
        step_record.queue_task_id, finding_record.package_hash, finding_record.run_hash,
        BTRIM(run_record.created_by)::VARCHAR, v_requested_at, v_pause_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION wait_agent_exploratory_finding_review(
    p_pause_id UUID, p_review_task_id UUID, p_worker_id VARCHAR, p_fencing_token BIGINT
)
RETURNS TABLE(task_status VARCHAR, review_complete BOOLEAN, receipt_hash CHAR(64))
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_exploratory_review_pauses%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    expected_count INTEGER;
    decision_count INTEGER;
BEGIN
    IF p_pause_id IS NULL OR p_review_task_id IS NULL
       OR NULLIF(BTRIM(p_worker_id), '') IS NULL
       OR p_fencing_token IS NULL OR p_fencing_token < 1 THEN
        RAISE EXCEPTION 'J4 review wait coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 399));
    SELECT * INTO pause_record FROM agent_exploratory_review_pauses item
    WHERE item.pause_id = p_pause_id;
    SELECT * INTO task_record FROM agent_runtime_tasks item
    WHERE item.id = p_review_task_id FOR UPDATE;
    SELECT jsonb_array_length(item.findings_json::JSONB -> 'findings') INTO expected_count
    FROM agent_exploratory_findings item WHERE item.package_id = pause_record.package_id;
    SELECT count(*) INTO decision_count FROM agent_exploratory_finding_review_decisions item
    WHERE item.pause_id = p_pause_id;
    IF pause_record.pause_id IS NULL OR task_record.id IS NULL
       OR pause_record.review_task_id <> p_review_task_id
       OR expected_count IS NULL OR decision_count > expected_count THEN
        RAISE EXCEPTION 'J4 exact finding-review pause is absent' USING ERRCODE = '55001';
    END IF;
    IF task_record.status = 'WAITING_APPROVAL' THEN
        RETURN QUERY SELECT task_record.status, decision_count = expected_count,
            agent_exploratory_finding_review_receipt_hash(p_pause_id);
        RETURN;
    END IF;
    IF decision_count = expected_count THEN
        RETURN QUERY SELECT task_record.status, TRUE,
            agent_exploratory_finding_review_receipt_hash(p_pause_id);
        RETURN;
    END IF;
    IF task_record.status NOT IN ('CLAIMED', 'RUNNING')
       OR NOT EXISTS (SELECT 1 FROM agent_runtime_task_leases lease
          WHERE lease.task_id = p_review_task_id AND lease.worker_id = BTRIM(p_worker_id)
            AND lease.fencing_token = p_fencing_token AND lease.expires_at > database_now) THEN
        RAISE EXCEPTION 'J4 review task has no active exact lease' USING ERRCODE = '55000';
    END IF;
    PERFORM set_config('app.j4_approval_transition_task', p_review_task_id::TEXT, TRUE);
    UPDATE agent_runtime_tasks SET status = 'WAITING_APPROVAL',
        blocked_reason = 'J4_FINDING_REVIEW_PENDING', updated_at = database_now
    WHERE id = p_review_task_id;
    DELETE FROM agent_runtime_task_leases WHERE task_id = p_review_task_id;
    INSERT INTO agent_task_workspace_step_events(
        event_id, run_id, step_id, event_type, step_status, details_json, created_at
    ) VALUES (
        gen_random_uuid(), pause_record.workspace_run_id, pause_record.review_step_id,
        'J4_FINDING_REVIEW_WAIT_STARTED', 'WAITING_APPROVAL',
        jsonb_build_object('pauseId', p_pause_id, 'packageId', pause_record.package_id,
            'packageHash', pause_record.package_hash, 'pendingFindings', expected_count - decision_count)::TEXT,
        database_now
    );
    RETURN QUERY SELECT 'WAITING_APPROVAL'::VARCHAR, FALSE,
        agent_exploratory_finding_review_receipt_hash(p_pause_id);
END;
$$;

CREATE OR REPLACE FUNCTION decide_agent_exploratory_finding_review(
    p_decision_id UUID, p_pause_id UUID, p_finding_id UUID,
    p_verdict VARCHAR, p_reproduced_by_human BOOLEAN, p_reviewer_subject VARCHAR,
    p_note_hash VARCHAR, p_idempotency_key VARCHAR
)
RETURNS TABLE(
    decision_id UUID, decision_hash CHAR(64), review_complete BOOLEAN,
    task_status VARCHAR, receipt_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_exploratory_review_pauses%ROWTYPE;
    existing agent_exploratory_finding_review_decisions%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_verdict VARCHAR := UPPER(BTRIM(p_verdict));
    v_decision_hash CHAR(64);
    expected_count INTEGER;
    decision_count INTEGER;
    current_status VARCHAR;
    complete BOOLEAN;
BEGIN
    IF p_decision_id IS NULL OR p_pause_id IS NULL OR p_finding_id IS NULL
       OR p_verdict IS NULL
       OR v_verdict NOT IN ('CONFIRMED', 'REJECTED', 'NEEDS_MORE_EVIDENCE')
       OR p_reproduced_by_human IS NULL
       OR (v_verdict = 'CONFIRMED' AND NOT p_reproduced_by_human)
       OR NULLIF(BTRIM(p_reviewer_subject), '') IS NULL
       OR LENGTH(BTRIM(p_reviewer_subject)) > 160
       OR p_note_hash IS NULL OR p_note_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR LENGTH(BTRIM(p_idempotency_key)) > 200 THEN
        RAISE EXCEPTION 'J4 finding decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 400));
    SELECT * INTO pause_record FROM agent_exploratory_review_pauses item
    WHERE item.pause_id = p_pause_id;
    SELECT * INTO existing FROM agent_exploratory_finding_review_decisions item
    WHERE item.decision_id = p_decision_id OR item.idempotency_key = BTRIM(p_idempotency_key)
       OR (item.pause_id = p_pause_id AND item.finding_id = p_finding_id)
    LIMIT 1;
    IF existing.decision_id IS NOT NULL THEN
        IF existing.decision_id <> p_decision_id OR existing.pause_id <> p_pause_id
           OR existing.finding_id <> p_finding_id OR existing.verdict <> v_verdict
           OR existing.reproduced_by_human <> p_reproduced_by_human
           OR existing.reviewer_subject <> BTRIM(p_reviewer_subject)
           OR existing.note_hash <> lower(p_note_hash)
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J4 finding decision replay has different content' USING ERRCODE = '23505';
        END IF;
        SELECT jsonb_array_length(item.findings_json::JSONB -> 'findings') INTO expected_count
        FROM agent_exploratory_findings item WHERE item.package_id = existing.package_id;
        SELECT count(*) INTO decision_count FROM agent_exploratory_finding_review_decisions item
        WHERE item.pause_id = p_pause_id;
        SELECT status INTO current_status FROM agent_runtime_tasks WHERE id = pause_record.review_task_id;
        RETURN QUERY SELECT existing.decision_id, existing.decision_hash,
            decision_count = expected_count, current_status,
            agent_exploratory_finding_review_receipt_hash(p_pause_id), FALSE;
        RETURN;
    END IF;
    SELECT status INTO current_status FROM agent_runtime_tasks
    WHERE id = pause_record.review_task_id FOR UPDATE;
    IF pause_record.pause_id IS NULL OR current_status <> 'WAITING_APPROVAL'
       OR BTRIM(p_reviewer_subject) = pause_record.requested_by
       OR EXISTS (SELECT 1 FROM agent_exploratory_finding_review_decisions prior
           WHERE prior.pause_id = p_pause_id
             AND prior.reviewer_subject <> BTRIM(p_reviewer_subject))
       OR NOT EXISTS (
           SELECT 1 FROM agent_exploratory_findings package,
               jsonb_array_elements(package.findings_json::JSONB -> 'findings') finding
           WHERE package.package_id = pause_record.package_id
             AND finding ->> 'findingId' = p_finding_id::TEXT
       ) THEN
        RAISE EXCEPTION 'J4 decision requires another user and an exact pending finding'
            USING ERRCODE = '42501';
    END IF;
    v_decision_hash := agent_exploratory_finding_review_decision_hash(
        p_decision_id, p_pause_id, pause_record.package_id, p_finding_id,
        v_verdict, p_reproduced_by_human, p_reviewer_subject,
        p_note_hash, p_idempotency_key, database_now);
    INSERT INTO agent_exploratory_finding_review_decisions(
        decision_id, pause_id, package_id, finding_id, verdict, reproduced_by_human,
        reviewer_subject, note_hash, idempotency_key, decided_at, decision_hash
    ) VALUES (
        p_decision_id, p_pause_id, pause_record.package_id, p_finding_id, v_verdict,
        p_reproduced_by_human, BTRIM(p_reviewer_subject), lower(p_note_hash),
        BTRIM(p_idempotency_key), database_now, v_decision_hash
    );
    SELECT jsonb_array_length(item.findings_json::JSONB -> 'findings') INTO expected_count
    FROM agent_exploratory_findings item WHERE item.package_id = pause_record.package_id;
    SELECT count(*) INTO decision_count FROM agent_exploratory_finding_review_decisions item
    WHERE item.pause_id = p_pause_id;
    complete := decision_count = expected_count;
    IF complete THEN
        PERFORM set_config('app.j4_approval_transition_task', pause_record.review_task_id::TEXT, TRUE);
        UPDATE agent_runtime_tasks SET status = 'QUEUED', blocked_reason = NULL, updated_at = database_now
        WHERE id = pause_record.review_task_id AND status = 'WAITING_APPROVAL';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J4 completed review lost its waiting task' USING ERRCODE = '55000';
        END IF;
        current_status := 'QUEUED';
        INSERT INTO agent_task_workspace_step_events(
            event_id, run_id, step_id, event_type, step_status, details_json, created_at
        ) VALUES (
            gen_random_uuid(), pause_record.workspace_run_id, pause_record.review_step_id,
            'J4_FINDING_REVIEW_COMPLETED_REQUEUED', 'QUEUED',
            jsonb_build_object('pauseId', p_pause_id, 'packageId', pause_record.package_id,
                'receiptHash', agent_exploratory_finding_review_receipt_hash(p_pause_id))::TEXT,
            database_now
        );
    END IF;
    RETURN QUERY SELECT p_decision_id, v_decision_hash, complete, current_status,
        agent_exploratory_finding_review_receipt_hash(p_pause_id), TRUE;
END;
$$;

-- Extend the existing task-state guard without weakening J1 or J2.
CREATE OR REPLACE FUNCTION guard_workspace_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    trusted_j1_task TEXT := current_setting('app.j1_approval_transition_task', TRUE);
    trusted_j2_task TEXT := current_setting('app.j2_approval_transition_task', TRUE);
    trusted_j3_task TEXT := current_setting('app.j3_approval_transition_task', TRUE);
    trusted_j4_task TEXT := current_setting('app.j4_approval_transition_task', TRUE);
    trusted BOOLEAN;
BEGIN
    IF NEW.status = OLD.status THEN RETURN NEW; END IF;
    trusted := trusted_j1_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j2_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j3_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j4_task IS NOT DISTINCT FROM NEW.id::TEXT;
    IF NEW.status = 'WAITING_APPROVAL' AND NOT trusted THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only be entered by an exact approval pause transition'
            USING ERRCODE = '42501';
    END IF;
    IF OLD.status = 'WAITING_APPROVAL'
       AND NEW.status NOT IN ('WAITING_APPROVAL', 'BLOCKED', 'CANCELLED')
       AND NOT trusted THEN
        RAISE EXCEPTION 'WAITING_APPROVAL can only resume through an exact approval'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON TABLE agent_exploratory_review_pauses IS
    'Immutable J4 pause bound to one exact assistant run, workspace step and finding package.';
COMMENT ON TABLE agent_exploratory_finding_review_decisions IS
    'One immutable authenticated human decision per exact J4 finding.';
