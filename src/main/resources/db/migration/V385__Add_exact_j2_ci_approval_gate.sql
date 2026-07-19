CREATE OR REPLACE FUNCTION j2_regression_canonical_part(p_value TEXT)
RETURNS TEXT
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT char_length(p_value)::TEXT || ':' || p_value || ';'
$$;

CREATE OR REPLACE FUNCTION j2_regression_instant_text(p_value TIMESTAMP WITH TIME ZONE)
RETURNS TEXT
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    utc_value TIMESTAMP := p_value AT TIME ZONE 'UTC';
    micros INTEGER := (EXTRACT(MICROSECONDS FROM p_value)::BIGINT % 1000000)::INTEGER;
    base_value TEXT := to_char(utc_value, 'YYYY-MM-DD"T"HH24:MI:SS');
BEGIN
    IF micros = 0 THEN
        RETURN base_value || 'Z';
    ELSIF micros % 1000 = 0 THEN
        RETURN base_value || '.' || lpad((micros / 1000)::TEXT, 3, '0') || 'Z';
    END IF;
    RETURN base_value || '.' || lpad(micros::TEXT, 6, '0') || 'Z';
END;
$$;

CREATE OR REPLACE FUNCTION workspace_regression_ci_approval_target_hash(
    p_scope_hash VARCHAR,
    p_workspace_id UUID,
    p_journey_id UUID,
    p_ci_step_id UUID,
    p_ci_request_id UUID,
    p_ci_idempotency_key VARCHAR,
    p_assessment_hash VARCHAR,
    p_plan_hash VARCHAR,
    p_selected_test_set_hash VARCHAR,
    p_ci_configuration_hash VARCHAR
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        j2_regression_canonical_part('j2-ci-approval-target-v1')
        || j2_regression_canonical_part(lower(p_scope_hash))
        || j2_regression_canonical_part(p_workspace_id::TEXT)
        || j2_regression_canonical_part(p_journey_id::TEXT)
        || j2_regression_canonical_part(p_ci_step_id::TEXT)
        || j2_regression_canonical_part(p_ci_request_id::TEXT)
        || j2_regression_canonical_part(btrim(p_ci_idempotency_key))
        || j2_regression_canonical_part(lower(p_assessment_hash))
        || j2_regression_canonical_part(lower(p_plan_hash))
        || j2_regression_canonical_part(lower(p_selected_test_set_hash))
        || j2_regression_canonical_part(lower(p_ci_configuration_hash)),
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION j2_regression_nonempty_unique_text_array(p_value TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    document JSONB;
BEGIN
    document := p_value::JSONB;
    IF jsonb_typeof(document) <> 'array' OR jsonb_array_length(document) = 0 THEN
        RETURN FALSE;
    END IF;
    IF EXISTS (SELECT 1 FROM jsonb_array_elements(document) item(value)
               WHERE jsonb_typeof(item.value) <> 'string'
                  OR NULLIF(BTRIM(item.value #>> '{}'), '') IS NULL) THEN
        RETURN FALSE;
    END IF;
    RETURN (SELECT COUNT(DISTINCT value) FROM jsonb_array_elements_text(document) item(value))
        = jsonb_array_length(document);
EXCEPTION WHEN OTHERS THEN
    RETURN FALSE;
END;
$$;

CREATE OR REPLACE FUNCTION workspace_regression_ci_approval_request_hash(
    p_approval_id UUID, p_pause_id UUID, p_target_hash VARCHAR,
    p_requested_by VARCHAR, p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE, p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j2-ci-approval-request-v1', p_approval_id::TEXT, p_pause_id::TEXT,
        lower(p_target_hash), btrim(p_requested_by), btrim(p_idempotency_key),
        (extract(epoch from p_requested_at)::numeric(20,6))::TEXT,
        (extract(epoch from p_expires_at)::numeric(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE TABLE agent_workspace_regression_ci_approval_pauses
(
    pause_id                  UUID PRIMARY KEY,
    workspace_id              UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                    UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    plan_step_id              UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    plan_task_id              UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    ci_step_id                UUID                     NOT NULL
        REFERENCES agent_task_workspace_run_steps(id) ON DELETE RESTRICT,
    ci_task_id                UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    ci_request_id             UUID                     NOT NULL,
    ci_idempotency_key        VARCHAR(160)             NOT NULL,
    journey_id                UUID                     NOT NULL
        REFERENCES agent_workspace_regression_assessments(journey_id) ON DELETE RESTRICT,
    scope_hash                CHAR(64)                 NOT NULL,
    assessment_hash           CHAR(64)                 NOT NULL,
    plan_hash                 CHAR(64)                 NOT NULL,
    selected_test_set_hash    CHAR(64)                 NOT NULL,
    ci_configuration_hash     CHAR(64)                 NOT NULL,
    target_hash               CHAR(64)                 NOT NULL,
    ordered_test_ids_json     TEXT                     NOT NULL,
    requested_by              VARCHAR(160)             NOT NULL,
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_workspace_regression_ci_pause_run UNIQUE (run_id, ci_step_id),
    CONSTRAINT uq_workspace_regression_ci_pause_task UNIQUE (ci_task_id),
    CONSTRAINT uq_workspace_regression_ci_pause_journey UNIQUE (journey_id),
    CONSTRAINT uq_workspace_regression_ci_pause_target UNIQUE (target_hash),
    CONSTRAINT chk_workspace_regression_ci_pause_hashes CHECK ((
        scope_hash ~ '^[0-9a-f]{64}$'
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND selected_test_set_hash ~ '^[0-9a-f]{64}$'
        AND ci_configuration_hash ~ '^[0-9a-f]{64}$'
        AND target_hash ~ '^[0-9a-f]{64}$'
        AND target_hash = workspace_regression_ci_approval_target_hash(
            scope_hash, workspace_id, journey_id, ci_step_id, ci_request_id,
            ci_idempotency_key, assessment_hash, plan_hash,
            selected_test_set_hash, ci_configuration_hash)
    ) IS TRUE),
    CONSTRAINT chk_workspace_regression_ci_pause_tests CHECK ((
        j2_regression_nonempty_unique_text_array(ordered_test_ids_json)
    ) IS TRUE),
    CONSTRAINT chk_workspace_regression_ci_pause_requester CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL AND LENGTH(BTRIM(requested_by)) <= 160
        AND NULLIF(BTRIM(ci_idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(ci_idempotency_key)) <= 160)
);

CREATE TABLE agent_workspace_regression_ci_approval_requests
(
    approval_id               UUID PRIMARY KEY,
    pause_id                  UUID                     NOT NULL
        REFERENCES agent_workspace_regression_ci_approval_pauses(pause_id) ON DELETE RESTRICT,
    workspace_id              UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    run_id                    UUID                     NOT NULL
        REFERENCES agent_task_workspace_runs(id) ON DELETE RESTRICT,
    plan_step_id              UUID                     NOT NULL,
    plan_task_id              UUID                     NOT NULL,
    ci_step_id                UUID                     NOT NULL,
    ci_task_id                UUID                     NOT NULL,
    ci_request_id             UUID                     NOT NULL,
    ci_idempotency_key        VARCHAR(160)             NOT NULL,
    journey_id                UUID                     NOT NULL,
    scope_hash                CHAR(64)                 NOT NULL,
    assessment_hash           CHAR(64)                 NOT NULL,
    plan_hash                 CHAR(64)                 NOT NULL,
    selected_test_set_hash    CHAR(64)                 NOT NULL,
    ci_configuration_hash     CHAR(64)                 NOT NULL,
    target_hash               CHAR(64)                 NOT NULL,
    ordered_test_ids_json     TEXT                     NOT NULL,
    requested_by              VARCHAR(160)             NOT NULL,
    idempotency_key           VARCHAR(160)             NOT NULL,
    requested_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    request_hash              CHAR(64)                 NOT NULL UNIQUE,
    CONSTRAINT uq_workspace_regression_ci_approval_request_key
        UNIQUE (pause_id, idempotency_key),
    CONSTRAINT chk_workspace_regression_ci_approval_request_time CHECK (expires_at > requested_at),
    CONSTRAINT chk_workspace_regression_ci_approval_request_text CHECK (
        NULLIF(BTRIM(requested_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND NULLIF(BTRIM(ci_idempotency_key), '') IS NOT NULL
        AND LENGTH(BTRIM(requested_by)) <= 160
        AND LENGTH(BTRIM(ci_idempotency_key)) <= 160
        AND LENGTH(BTRIM(idempotency_key)) <= 160),
    CONSTRAINT chk_workspace_regression_ci_approval_request_hashes CHECK ((
        scope_hash ~ '^[0-9a-f]{64}$'
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND selected_test_set_hash ~ '^[0-9a-f]{64}$'
        AND ci_configuration_hash ~ '^[0-9a-f]{64}$'
        AND target_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND target_hash = workspace_regression_ci_approval_target_hash(
            scope_hash,workspace_id,journey_id,ci_step_id,ci_request_id,
            ci_idempotency_key,assessment_hash,plan_hash,
            selected_test_set_hash,ci_configuration_hash)
        AND request_hash = workspace_regression_ci_approval_request_hash(
            approval_id,pause_id,target_hash,requested_by,idempotency_key,
            requested_at,expires_at)
        AND j2_regression_nonempty_unique_text_array(ordered_test_ids_json)
    ) IS TRUE)
);

CREATE TABLE agent_workspace_regression_ci_approval_decisions
(
    decision_id               UUID PRIMARY KEY,
    approval_id               UUID                     NOT NULL UNIQUE
        REFERENCES agent_workspace_regression_ci_approval_requests(approval_id) ON DELETE RESTRICT,
    decision                  VARCHAR(16)              NOT NULL,
    decided_by                VARCHAR(160)             NOT NULL,
    reason_hash               CHAR(64)                 NOT NULL,
    idempotency_key           VARCHAR(160)             NOT NULL,
    decided_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    decision_hash             CHAR(64)                 NOT NULL UNIQUE,
    authority_id              VARCHAR(160)             NOT NULL,
    approval_token_hash       CHAR(64)                 NOT NULL,
    evidence_id               UUID                     NOT NULL UNIQUE,
    evidence_content_hash     CHAR(64)                 NOT NULL UNIQUE,
    evidence_source           VARCHAR(160)             NOT NULL,
    verifier_id               VARCHAR(160)             NOT NULL,
    verified_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    approval_hash             CHAR(64)                 NOT NULL UNIQUE,
    target_hash               CHAR(64)                 NOT NULL,
    assessment_hash           CHAR(64)                 NOT NULL,
    CONSTRAINT uq_workspace_regression_ci_approval_decision_key
        UNIQUE (approval_id, idempotency_key),
    CONSTRAINT uq_workspace_regression_ci_approval_receipt_binding
        UNIQUE (approval_hash, target_hash, assessment_hash),
    CONSTRAINT chk_workspace_regression_ci_approval_decision CHECK (decision IN ('APPROVED', 'REJECTED')),
    CONSTRAINT chk_workspace_regression_ci_approval_decision_text CHECK (
        NULLIF(BTRIM(decided_by), '') IS NOT NULL
        AND NULLIF(BTRIM(idempotency_key), '') IS NOT NULL
        AND NULLIF(BTRIM(authority_id), '') IS NOT NULL
        AND NULLIF(BTRIM(evidence_source), '') IS NOT NULL
        AND NULLIF(BTRIM(verifier_id), '') IS NOT NULL),
    CONSTRAINT chk_workspace_regression_ci_approval_decision_hashes CHECK ((
        reason_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND approval_token_hash ~ '^[0-9a-f]{64}$'
        AND evidence_content_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
        AND target_hash ~ '^[0-9a-f]{64}$'
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND evidence_content_hash = target_hash
        AND evidence_id = decision_id
        AND authority_id = 'postgres-j2-ci-approval-v1'
        AND evidence_source = 'postgres:j2-ci-approval'
        AND verifier_id = 'postgres-j2-ci-approval-verifier-v1'
    ) IS TRUE),
    CONSTRAINT chk_workspace_regression_ci_approval_verified_time CHECK (verified_at = decided_at)
);

CREATE TABLE agent_workspace_regression_ci_pause_approval_links
(
    pause_id                  UUID                     NOT NULL
        REFERENCES agent_workspace_regression_ci_approval_pauses(pause_id) ON DELETE RESTRICT,
    sequence_no               INTEGER                  NOT NULL,
    approval_id               UUID                     NOT NULL UNIQUE
        REFERENCES agent_workspace_regression_ci_approval_requests(approval_id) ON DELETE RESTRICT,
    linked_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    link_hash                 CHAR(64)                 NOT NULL UNIQUE,
    PRIMARY KEY (pause_id, sequence_no),
    CONSTRAINT chk_workspace_regression_ci_pause_link_sequence CHECK (sequence_no > 0),
    CONSTRAINT chk_workspace_regression_ci_pause_link_hash CHECK (link_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE agent_workspace_regression_ci_resume_events
(
    resume_id                 UUID PRIMARY KEY,
    pause_id                  UUID                     NOT NULL UNIQUE
        REFERENCES agent_workspace_regression_ci_approval_pauses(pause_id) ON DELETE RESTRICT,
    approval_id               UUID                     NOT NULL UNIQUE
        REFERENCES agent_workspace_regression_ci_approval_requests(approval_id) ON DELETE RESTRICT,
    decision_id               UUID                     NOT NULL UNIQUE
        REFERENCES agent_workspace_regression_ci_approval_decisions(decision_id) ON DELETE RESTRICT,
    ci_task_id                UUID                     NOT NULL UNIQUE
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    approval_hash             CHAR(64)                 NOT NULL,
    approval_target_hash      CHAR(64)                 NOT NULL,
    resumed_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    resume_hash               CHAR(64)                 NOT NULL UNIQUE,
    CONSTRAINT chk_workspace_regression_ci_resume_hashes CHECK ((
        approval_hash ~ '^[0-9a-f]{64}$'
        AND approval_target_hash ~ '^[0-9a-f]{64}$'
        AND resume_hash ~ '^[0-9a-f]{64}$'
    ) IS TRUE)
);

CREATE INDEX idx_workspace_regression_ci_approval_request_pause_time
    ON agent_workspace_regression_ci_approval_requests(pause_id, requested_at DESC);
CREATE INDEX idx_workspace_regression_ci_pause_link_latest
    ON agent_workspace_regression_ci_pause_approval_links(pause_id, sequence_no DESC);

CREATE OR REPLACE FUNCTION reject_j2_ci_approval_ledger_mutation()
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
        'agent_workspace_regression_ci_approval_pauses',
        'agent_workspace_regression_ci_approval_requests',
        'agent_workspace_regression_ci_approval_decisions',
        'agent_workspace_regression_ci_pause_approval_links',
        'agent_workspace_regression_ci_resume_events'
    ]
    LOOP
        EXECUTE FORMAT('CREATE TRIGGER trg_j2_ci_approval_append_only BEFORE UPDATE OR DELETE ON %I '
            || 'FOR EACH ROW EXECUTE FUNCTION reject_j2_ci_approval_ledger_mutation()', table_name);
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION guard_workspace_waiting_approval_task_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    trusted_j1_task TEXT := current_setting('app.j1_approval_transition_task', TRUE);
    trusted_j2_task TEXT := current_setting('app.j2_approval_transition_task', TRUE);
    trusted BOOLEAN;
BEGIN
    IF NEW.status = OLD.status THEN
        RETURN NEW;
    END IF;
    trusted := trusted_j1_task IS NOT DISTINCT FROM NEW.id::TEXT
        OR trusted_j2_task IS NOT DISTINCT FROM NEW.id::TEXT;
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

DROP TRIGGER IF EXISTS trg_agent_runtime_task_j1_waiting_approval ON agent_runtime_tasks;
DROP TRIGGER IF EXISTS trg_agent_runtime_task_workspace_waiting_approval ON agent_runtime_tasks;
CREATE TRIGGER trg_agent_runtime_task_workspace_waiting_approval
    BEFORE UPDATE OF status ON agent_runtime_tasks
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_waiting_approval_task_transition();

CREATE OR REPLACE FUNCTION workspace_regression_ci_approval_request_hash(
    p_approval_id UUID, p_pause_id UUID, p_target_hash VARCHAR,
    p_requested_by VARCHAR, p_idempotency_key VARCHAR,
    p_requested_at TIMESTAMP WITH TIME ZONE, p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j2-ci-approval-request-v1', p_approval_id::TEXT, p_pause_id::TEXT,
        lower(p_target_hash), btrim(p_requested_by), btrim(p_idempotency_key),
        (extract(epoch from p_requested_at)::numeric(20,6))::TEXT,
        (extract(epoch from p_expires_at)::numeric(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION workspace_regression_ci_pause_link_hash(
    p_pause_id UUID, p_sequence_no INTEGER, p_approval_id UUID,
    p_linked_at TIMESTAMP WITH TIME ZONE
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(concat_ws('|',
        'j2-ci-pause-approval-link-v1', p_pause_id::TEXT, p_sequence_no::TEXT,
        p_approval_id::TEXT, (extract(epoch from p_linked_at)::numeric(20,6))::TEXT
    ), 'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

ALTER TABLE agent_workspace_regression_ci_pause_approval_links
    ADD CONSTRAINT chk_workspace_regression_ci_pause_link_exact_hash CHECK ((
        link_hash = workspace_regression_ci_pause_link_hash(
            pause_id, sequence_no, approval_id, linked_at)
    ) IS TRUE);

CREATE OR REPLACE FUNCTION register_workspace_regression_ci_approval(
    p_workspace_id UUID,
    p_run_id UUID,
    p_ci_step_id UUID,
    p_ci_request_id UUID,
    p_journey_id UUID,
    p_scope_hash VARCHAR,
    p_assessment_hash VARCHAR,
    p_ci_configuration_hash VARCHAR,
    p_target_hash VARCHAR,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(
    pause_id UUID, approval_id UUID, plan_step_id UUID, plan_task_id UUID,
    ci_step_id UUID, ci_task_id UUID, target_hash CHAR(64),
    expires_at TIMESTAMP WITH TIME ZONE, created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    run_record agent_task_workspace_runs%ROWTYPE;
    plan_record agent_task_workspace_run_steps%ROWTYPE;
    ci_record agent_task_workspace_run_steps%ROWTYPE;
    assessment_record agent_workspace_regression_assessments%ROWTYPE;
    existing_pause agent_workspace_regression_ci_approval_pauses%ROWTYPE;
    request_record agent_workspace_regression_ci_approval_requests%ROWTYPE;
    ordered_tests TEXT;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_pause_id UUID := gen_random_uuid();
    v_approval_id UUID := gen_random_uuid();
    v_expires_at TIMESTAMP WITH TIME ZONE;
    v_request_hash CHAR(64);
BEGIN
    IF p_workspace_id IS NULL OR p_run_id IS NULL OR p_ci_step_id IS NULL
       OR p_ci_request_id IS NULL OR p_journey_id IS NULL
       OR p_scope_hash !~ '^[0-9a-f]{64}$' OR p_assessment_hash !~ '^[0-9a-f]{64}$'
       OR p_ci_configuration_hash !~ '^[0-9a-f]{64}$' OR p_target_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J2 CI approval registration is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_run_id::TEXT || ':' || p_ci_step_id::TEXT, 385));
    SELECT * INTO run_record FROM agent_task_workspace_runs run WHERE run.id = p_run_id;
    SELECT * INTO ci_record FROM agent_task_workspace_run_steps step
    WHERE step.id = p_ci_step_id AND step.run_id = p_run_id;
    SELECT parent.* INTO plan_record
    FROM agent_task_workspace_run_step_dependencies dependency
    JOIN agent_task_workspace_run_steps parent
      ON parent.run_id = dependency.run_id AND parent.id = dependency.depends_on_step_id
    WHERE dependency.run_id = p_run_id AND dependency.step_id = p_ci_step_id
      AND parent.capability_id = 'qa.regression.plan';
    SELECT * INTO assessment_record FROM agent_workspace_regression_assessments assessment
    WHERE assessment.journey_id = p_journey_id;

    IF run_record.id IS NULL OR ci_record.id IS NULL OR plan_record.id IS NULL
       OR assessment_record.journey_id IS NULL
       OR run_record.workspace_id <> p_workspace_id
       OR run_record.id <> p_journey_id
       OR run_record.route_journey <> 'J2_IMPACT_REGRESSION'
       OR ci_record.capability_id <> 'qa.ci.run'
       OR (SELECT COUNT(*) FROM agent_task_workspace_run_step_dependencies dependency
           WHERE dependency.run_id = p_run_id AND dependency.step_id = p_ci_step_id) <> 1
       OR assessment_record.workspace_id <> p_workspace_id
       OR assessment_record.assessment_hash <> lower(p_assessment_hash)
       OR assessment_record.plan_status <> 'READY'
       OR NOT EXISTS (SELECT 1 FROM agent_task_workspace_step_receipts receipt
           WHERE receipt.run_id = p_run_id AND receipt.step_id = plan_record.id
             AND receipt.task_id = plan_record.queue_task_id
             AND receipt.outcome = 'SUCCEEDED' AND receipt.exit_code = 0)
       OR NOT EXISTS (SELECT 1 FROM agent_runtime_tasks task
           WHERE task.id = ci_record.queue_task_id AND task.board_id = run_record.board_id
             AND task.status IN ('CLAIMED', 'RUNNING')) THEN
        RAISE EXCEPTION 'J2 exact READY plan or active qa.ci.run child is unavailable'
            USING ERRCODE = '55001';
    END IF;

    BEGIN
        IF jsonb_typeof(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') <> 'array'
           OR jsonb_array_length(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') = 0
           OR EXISTS (SELECT 1
                FROM jsonb_array_elements(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') item(value)
                WHERE NULLIF(BTRIM(item.value->>'testId'), '') IS NULL
                   OR (item.value->>'rank')::INTEGER < 1)
           OR (SELECT COUNT(DISTINCT item.value->>'testId')
               FROM jsonb_array_elements(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') item(value))
              <> jsonb_array_length(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}')
           OR (SELECT COUNT(DISTINCT (item.value->>'rank')::INTEGER)
               FROM jsonb_array_elements(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') item(value))
              <> jsonb_array_length(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') THEN
            RAISE EXCEPTION 'J2 READY assessment has invalid ordered selected tests' USING ERRCODE = '22023';
        END IF;
        SELECT jsonb_agg(item.value->>'testId' ORDER BY (item.value->>'rank')::INTEGER)::TEXT
        INTO ordered_tests
        FROM jsonb_array_elements(assessment_record.assessment_json::JSONB #> '{plan,selectedTests}') item(value);
    EXCEPTION WHEN invalid_text_representation OR numeric_value_out_of_range THEN
        RAISE EXCEPTION 'J2 READY assessment has invalid selected test ranks' USING ERRCODE = '22023';
    END;

    IF assessment_record.plan_hash <> assessment_record.assessment_json::JSONB #>> '{plan,planHash}'
       OR assessment_record.selected_test_set_hash <> assessment_record.assessment_json::JSONB #>> '{plan,selectedTestSetHash}'
       OR lower(p_target_hash) <> workspace_regression_ci_approval_target_hash(
            lower(p_scope_hash), p_workspace_id, p_journey_id, p_ci_step_id,
            p_ci_request_id, BTRIM(p_idempotency_key), lower(p_assessment_hash),
            assessment_record.plan_hash, assessment_record.selected_test_set_hash,
            lower(p_ci_configuration_hash)) THEN
        RAISE EXCEPTION 'J2 approval target is substituted' USING ERRCODE = '23514';
    END IF;

    SELECT * INTO existing_pause FROM agent_workspace_regression_ci_approval_pauses pause
    WHERE pause.ci_task_id = ci_record.queue_task_id OR pause.journey_id = p_journey_id;
    IF FOUND THEN
        IF existing_pause.workspace_id <> p_workspace_id OR existing_pause.run_id <> p_run_id
           OR existing_pause.plan_step_id <> plan_record.id
           OR existing_pause.plan_task_id <> plan_record.queue_task_id
           OR existing_pause.ci_step_id <> p_ci_step_id
           OR existing_pause.ci_task_id <> ci_record.queue_task_id
           OR existing_pause.ci_request_id <> p_ci_request_id
           OR existing_pause.ci_idempotency_key <> BTRIM(p_idempotency_key)
           OR existing_pause.journey_id <> p_journey_id
           OR existing_pause.scope_hash <> lower(p_scope_hash)
           OR existing_pause.assessment_hash <> lower(p_assessment_hash)
           OR existing_pause.plan_hash <> assessment_record.plan_hash
           OR existing_pause.selected_test_set_hash <> assessment_record.selected_test_set_hash
           OR existing_pause.ci_configuration_hash <> lower(p_ci_configuration_hash)
           OR existing_pause.target_hash <> lower(p_target_hash)
           OR existing_pause.ordered_test_ids_json::JSONB <> ordered_tests::JSONB
           OR existing_pause.requested_by <> run_record.created_by THEN
            RAISE EXCEPTION 'J2 CI approval pause is bound to different input' USING ERRCODE = '23505';
        END IF;
        SELECT request.* INTO request_record
        FROM agent_workspace_regression_ci_pause_approval_links link
        JOIN agent_workspace_regression_ci_approval_requests request ON request.approval_id = link.approval_id
        WHERE link.pause_id = existing_pause.pause_id ORDER BY link.sequence_no LIMIT 1;
        IF request_record.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J2 CI approval registration key conflicts with existing pause'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_pause.pause_id, request_record.approval_id,
            existing_pause.plan_step_id, existing_pause.plan_task_id,
            existing_pause.ci_step_id, existing_pause.ci_task_id,
            existing_pause.target_hash, request_record.expires_at, FALSE;
        RETURN;
    END IF;

    v_expires_at := database_now + interval '20 minutes';
    v_request_hash := workspace_regression_ci_approval_request_hash(
        v_approval_id, v_pause_id, lower(p_target_hash), run_record.created_by,
        BTRIM(p_idempotency_key), database_now, v_expires_at);
    INSERT INTO agent_workspace_regression_ci_approval_pauses(
        pause_id,workspace_id,run_id,plan_step_id,plan_task_id,ci_step_id,ci_task_id,
        ci_request_id,ci_idempotency_key,
        journey_id,scope_hash,assessment_hash,plan_hash,selected_test_set_hash,
        ci_configuration_hash,target_hash,ordered_test_ids_json,requested_by,created_at
    ) VALUES (
        v_pause_id,p_workspace_id,p_run_id,plan_record.id,plan_record.queue_task_id,
        ci_record.id,ci_record.queue_task_id,p_ci_request_id,BTRIM(p_idempotency_key),
        p_journey_id,lower(p_scope_hash),
        lower(p_assessment_hash),assessment_record.plan_hash,assessment_record.selected_test_set_hash,
        lower(p_ci_configuration_hash),lower(p_target_hash),ordered_tests,run_record.created_by,database_now
    );
    INSERT INTO agent_workspace_regression_ci_approval_requests(
        approval_id,pause_id,workspace_id,run_id,plan_step_id,plan_task_id,ci_step_id,ci_task_id,
        ci_request_id,ci_idempotency_key,
        journey_id,scope_hash,assessment_hash,plan_hash,selected_test_set_hash,
        ci_configuration_hash,target_hash,ordered_test_ids_json,requested_by,idempotency_key,
        requested_at,expires_at,request_hash
    ) SELECT v_approval_id,v_pause_id,pause.workspace_id,pause.run_id,pause.plan_step_id,
        pause.plan_task_id,pause.ci_step_id,pause.ci_task_id,pause.ci_request_id,
        pause.ci_idempotency_key,pause.journey_id,pause.scope_hash,
        pause.assessment_hash,pause.plan_hash,pause.selected_test_set_hash,pause.ci_configuration_hash,
        pause.target_hash,pause.ordered_test_ids_json,pause.requested_by,BTRIM(p_idempotency_key),
        database_now,v_expires_at,v_request_hash
    FROM agent_workspace_regression_ci_approval_pauses pause WHERE pause.pause_id = v_pause_id;
    INSERT INTO agent_workspace_regression_ci_pause_approval_links(
        pause_id,sequence_no,approval_id,linked_at,link_hash
    ) VALUES (v_pause_id,1,v_approval_id,database_now,
        workspace_regression_ci_pause_link_hash(v_pause_id,1,v_approval_id,database_now));
    RETURN QUERY SELECT v_pause_id,v_approval_id,plan_record.id,plan_record.queue_task_id,
        ci_record.id,ci_record.queue_task_id,lower(p_target_hash)::CHAR(64),v_expires_at,TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION wait_workspace_regression_ci_approval(
    p_pause_id UUID, p_ci_task_id UUID, p_worker_id VARCHAR, p_fencing_token BIGINT
)
RETURNS TABLE(
    task_status VARCHAR, approval_id UUID, approval_state VARCHAR,
    expires_at TIMESTAMP WITH TIME ZONE, target_hash CHAR(64)
)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_workspace_regression_ci_approval_pauses%ROWTYPE;
    request_record agent_workspace_regression_ci_approval_requests%ROWTYPE;
    decision_record agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    task_record agent_runtime_tasks%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_pause_id IS NULL OR p_ci_task_id IS NULL OR NULLIF(BTRIM(p_worker_id), '') IS NULL
       OR p_fencing_token IS NULL OR p_fencing_token < 1 THEN
        RAISE EXCEPTION 'J2 approval wait coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 386));
    SELECT * INTO pause_record FROM agent_workspace_regression_ci_approval_pauses pause
    WHERE pause.pause_id = p_pause_id;
    SELECT request.* INTO request_record
    FROM agent_workspace_regression_ci_pause_approval_links link
    JOIN agent_workspace_regression_ci_approval_requests request ON request.approval_id = link.approval_id
    WHERE link.pause_id = p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT * INTO decision_record FROM agent_workspace_regression_ci_approval_decisions decision
    WHERE decision.approval_id = request_record.approval_id;
    SELECT * INTO task_record FROM agent_runtime_tasks task WHERE task.id = p_ci_task_id FOR UPDATE;
    IF pause_record.pause_id IS NULL OR request_record.approval_id IS NULL
       OR pause_record.ci_task_id <> p_ci_task_id OR task_record.id IS NULL THEN
        RAISE EXCEPTION 'J2 exact CI approval pause is absent' USING ERRCODE = '55001';
    END IF;
    IF decision_record.decision = 'REJECTED' THEN
        RETURN QUERY SELECT task_record.status,request_record.approval_id,'REJECTED'::VARCHAR,
            request_record.expires_at,pause_record.target_hash;
        RETURN;
    END IF;
    IF request_record.expires_at <= database_now THEN
        RAISE EXCEPTION 'J2 CI approval request expired and must be renewed' USING ERRCODE = '42501';
    END IF;
    IF task_record.status = 'WAITING_APPROVAL' THEN
        RETURN QUERY SELECT task_record.status,request_record.approval_id,
            COALESCE(decision_record.decision,'PENDING')::VARCHAR,
            request_record.expires_at,pause_record.target_hash;
        RETURN;
    END IF;
    IF task_record.status NOT IN ('CLAIMED','RUNNING')
       OR NOT EXISTS (SELECT 1 FROM agent_runtime_task_leases lease
           WHERE lease.task_id = p_ci_task_id AND lease.worker_id = BTRIM(p_worker_id)
             AND lease.fencing_token = p_fencing_token AND lease.expires_at > database_now) THEN
        RAISE EXCEPTION 'J2 CI task has no active exact lease for approval wait' USING ERRCODE = '55000';
    END IF;
    PERFORM set_config('app.j2_approval_transition_task',p_ci_task_id::TEXT,TRUE);
    UPDATE agent_runtime_tasks SET status='WAITING_APPROVAL',blocked_reason='J2_CI_APPROVAL_PENDING',
        updated_at=database_now WHERE id=p_ci_task_id;
    DELETE FROM agent_runtime_task_leases WHERE task_id=p_ci_task_id;
    INSERT INTO agent_task_workspace_step_events(
        event_id,run_id,step_id,event_type,step_status,details_json,created_at
    ) VALUES (gen_random_uuid(),pause_record.run_id,pause_record.ci_step_id,
        'J2_CI_APPROVAL_WAIT_STARTED','WAITING_APPROVAL',jsonb_build_object(
            'pauseId',p_pause_id,'approvalId',request_record.approval_id,
            'targetHash',pause_record.target_hash)::TEXT,database_now);
    RETURN QUERY SELECT 'WAITING_APPROVAL'::VARCHAR,request_record.approval_id,
        COALESCE(decision_record.decision,'PENDING')::VARCHAR,
        request_record.expires_at,pause_record.target_hash;
END;
$$;

CREATE OR REPLACE FUNCTION renew_workspace_regression_ci_approval(
    p_pause_id UUID, p_requested_by VARCHAR, p_idempotency_key VARCHAR
)
RETURNS TABLE(
    approval_id UUID, expires_at TIMESTAMP WITH TIME ZONE,
    request_hash CHAR(64), created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_workspace_regression_ci_approval_pauses%ROWTYPE;
    latest_request agent_workspace_regression_ci_approval_requests%ROWTYPE;
    existing_request agent_workspace_regression_ci_approval_requests%ROWTYPE;
    latest_decision agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    next_sequence INTEGER;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_approval_id UUID := gen_random_uuid();
    v_expires_at TIMESTAMP WITH TIME ZONE;
    v_request_hash CHAR(64);
BEGIN
    IF p_pause_id IS NULL OR NULLIF(BTRIM(p_requested_by),'') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key),'') IS NULL
       OR LENGTH(BTRIM(p_requested_by)) > 160 OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J2 CI approval renewal is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 387));
    SELECT * INTO pause_record FROM agent_workspace_regression_ci_approval_pauses pause
    WHERE pause.pause_id=p_pause_id;
    SELECT request.* INTO latest_request
    FROM agent_workspace_regression_ci_pause_approval_links link
    JOIN agent_workspace_regression_ci_approval_requests request ON request.approval_id=link.approval_id
    WHERE link.pause_id=p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT max(link.sequence_no) INTO next_sequence
    FROM agent_workspace_regression_ci_pause_approval_links link WHERE link.pause_id=p_pause_id;
    SELECT * INTO existing_request FROM agent_workspace_regression_ci_approval_requests request
    WHERE request.pause_id=p_pause_id AND request.idempotency_key=BTRIM(p_idempotency_key);
    IF FOUND THEN
        IF existing_request.requested_by <> BTRIM(p_requested_by)
           OR existing_request.target_hash <> pause_record.target_hash THEN
            RAISE EXCEPTION 'J2 renewal idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_request.approval_id,existing_request.expires_at,
            existing_request.request_hash,FALSE;
        RETURN;
    END IF;
    SELECT * INTO latest_decision FROM agent_workspace_regression_ci_approval_decisions decision
    WHERE decision.approval_id=latest_request.approval_id;
    IF pause_record.pause_id IS NULL OR latest_request.approval_id IS NULL
       OR pause_record.requested_by <> BTRIM(p_requested_by) THEN
        RAISE EXCEPTION 'J2 CI approval pause or requester is unavailable' USING ERRCODE = '42501';
    END IF;
    IF latest_decision.decision IS NOT NULL OR latest_request.expires_at > database_now THEN
        RAISE EXCEPTION 'Only an expired undecided J2 CI approval can be renewed' USING ERRCODE = '55000';
    END IF;
    next_sequence := next_sequence + 1;
    v_expires_at := database_now + interval '20 minutes';
    v_request_hash := workspace_regression_ci_approval_request_hash(
        v_approval_id,p_pause_id,pause_record.target_hash,BTRIM(p_requested_by),
        BTRIM(p_idempotency_key),database_now,v_expires_at);
    INSERT INTO agent_workspace_regression_ci_approval_requests(
        approval_id,pause_id,workspace_id,run_id,plan_step_id,plan_task_id,ci_step_id,ci_task_id,
        ci_request_id,ci_idempotency_key,
        journey_id,scope_hash,assessment_hash,plan_hash,selected_test_set_hash,
        ci_configuration_hash,target_hash,ordered_test_ids_json,requested_by,idempotency_key,
        requested_at,expires_at,request_hash
    ) SELECT v_approval_id,pause_id,workspace_id,run_id,plan_step_id,plan_task_id,ci_step_id,ci_task_id,
        ci_request_id,ci_idempotency_key,journey_id,scope_hash,assessment_hash,plan_hash,selected_test_set_hash,
        ci_configuration_hash,target_hash,ordered_test_ids_json,BTRIM(p_requested_by),
        BTRIM(p_idempotency_key),database_now,v_expires_at,v_request_hash
    FROM agent_workspace_regression_ci_approval_pauses WHERE pause_id=p_pause_id;
    INSERT INTO agent_workspace_regression_ci_pause_approval_links(
        pause_id,sequence_no,approval_id,linked_at,link_hash
    ) VALUES (p_pause_id,next_sequence,v_approval_id,database_now,
        workspace_regression_ci_pause_link_hash(p_pause_id,next_sequence,v_approval_id,database_now));
    RETURN QUERY SELECT v_approval_id,v_expires_at,v_request_hash,TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION workspace_regression_ci_claim_approval_hash(
    p_approval_id UUID, p_target_hash VARCHAR, p_authority_id VARCHAR,
    p_approved_by VARCHAR, p_approval_token_hash VARCHAR,
    p_approved_at TIMESTAMP WITH TIME ZONE, p_expires_at TIMESTAMP WITH TIME ZONE,
    p_evidence_id UUID, p_evidence_content_hash VARCHAR, p_evidence_source VARCHAR
)
RETURNS CHAR(64)
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT encode(digest(convert_to(
        j2_regression_canonical_part('j2-ci-approval-v1')
        || j2_regression_canonical_part(p_approval_id::TEXT)
        || j2_regression_canonical_part(lower(p_target_hash))
        || j2_regression_canonical_part(p_authority_id)
        || j2_regression_canonical_part(p_approved_by)
        || j2_regression_canonical_part(lower(p_approval_token_hash))
        || j2_regression_canonical_part(j2_regression_instant_text(p_approved_at))
        || j2_regression_canonical_part(j2_regression_instant_text(p_expires_at))
        || j2_regression_canonical_part(p_evidence_id::TEXT)
        || j2_regression_canonical_part('APPROVAL')
        || j2_regression_canonical_part(lower(p_evidence_content_hash))
        || j2_regression_canonical_part('VERIFIED')
        || j2_regression_canonical_part(p_evidence_source)
        || j2_regression_canonical_part(p_approval_id::TEXT)
        || j2_regression_canonical_part(j2_regression_instant_text(p_approved_at)),
        'UTF8'), 'sha256'), 'hex')::CHAR(64)
$$;

CREATE OR REPLACE FUNCTION decide_workspace_regression_ci_approval(
    p_decision_id UUID, p_approval_id UUID, p_decision VARCHAR,
    p_decided_by VARCHAR, p_reason_hash VARCHAR, p_idempotency_key VARCHAR
)
RETURNS TABLE(
    decision_id UUID, decision VARCHAR, decision_hash CHAR(64), approval_hash CHAR(64),
    target_hash CHAR(64), expires_at TIMESTAMP WITH TIME ZONE, created_new BOOLEAN
)
LANGUAGE plpgsql
AS $$
DECLARE
    request_record agent_workspace_regression_ci_approval_requests%ROWTYPE;
    pause_record agent_workspace_regression_ci_approval_pauses%ROWTYPE;
    existing agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    latest_approval UUID;
    current_task_status VARCHAR;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_decision VARCHAR := UPPER(BTRIM(p_decision));
    v_decision_hash CHAR(64);
    v_approval_hash CHAR(64);
BEGIN
    IF p_decision_id IS NULL OR p_approval_id IS NULL OR v_decision NOT IN ('APPROVED','REJECTED')
       OR NULLIF(BTRIM(p_decided_by),'') IS NULL OR LENGTH(BTRIM(p_decided_by)) > 160
       OR p_reason_hash !~ '^[0-9a-f]{64}$'
       OR NULLIF(BTRIM(p_idempotency_key),'') IS NULL OR LENGTH(BTRIM(p_idempotency_key)) > 160 THEN
        RAISE EXCEPTION 'J2 CI approval decision is incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_approval_id::TEXT, 388));
    SELECT * INTO request_record FROM agent_workspace_regression_ci_approval_requests request
    WHERE request.approval_id=p_approval_id;
    SELECT * INTO pause_record FROM agent_workspace_regression_ci_approval_pauses pause
    WHERE pause.pause_id=request_record.pause_id;
    SELECT status INTO current_task_status FROM agent_runtime_tasks
    WHERE id=pause_record.ci_task_id FOR UPDATE;
    SELECT link.approval_id INTO latest_approval FROM agent_workspace_regression_ci_pause_approval_links link
    WHERE link.pause_id=request_record.pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT * INTO existing FROM agent_workspace_regression_ci_approval_decisions item
    WHERE item.approval_id=p_approval_id;
    IF FOUND THEN
        IF existing.decision_id <> p_decision_id OR existing.decision <> v_decision
           OR existing.decided_by <> BTRIM(p_decided_by)
           OR existing.reason_hash <> lower(p_reason_hash)
           OR existing.idempotency_key <> BTRIM(p_idempotency_key) THEN
            RAISE EXCEPTION 'J2 decision idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.decision_id,existing.decision,existing.decision_hash,
            existing.approval_hash,existing.target_hash,request_record.expires_at,FALSE;
        RETURN;
    END IF;
    IF request_record.approval_id IS NULL OR pause_record.pause_id IS NULL
       OR latest_approval <> p_approval_id OR request_record.expires_at <= database_now THEN
        RAISE EXCEPTION 'J2 decision requires the latest unexpired exact request' USING ERRCODE = '42501';
    END IF;
    IF BTRIM(p_decided_by) = pause_record.requested_by THEN
        RAISE EXCEPTION 'J2 CI approval cannot be self-approved by the run creator' USING ERRCODE = '42501';
    END IF;
    IF current_task_status <> 'WAITING_APPROVAL' THEN
        RAISE EXCEPTION 'J2 CI approval decision requires a waiting task' USING ERRCODE = '55000';
    END IF;
    v_decision_hash := encode(digest(convert_to(concat_ws('|',
        'j2-ci-approval-decision-v1',p_decision_id::TEXT,p_approval_id::TEXT,v_decision,
        BTRIM(p_decided_by),lower(p_reason_hash),BTRIM(p_idempotency_key),
        (extract(epoch from database_now)::numeric(20,6))::TEXT
    ),'UTF8'),'sha256'),'hex')::CHAR(64);
    v_approval_hash := workspace_regression_ci_claim_approval_hash(
        p_approval_id,request_record.target_hash,'postgres-j2-ci-approval-v1',
        BTRIM(p_decided_by),request_record.request_hash,database_now,request_record.expires_at,
        p_decision_id,request_record.target_hash,'postgres:j2-ci-approval');
    INSERT INTO agent_workspace_regression_ci_approval_decisions(
        decision_id,approval_id,decision,decided_by,reason_hash,idempotency_key,decided_at,
        decision_hash,authority_id,approval_token_hash,evidence_id,evidence_content_hash,
        evidence_source,verifier_id,verified_at,approval_hash,target_hash,assessment_hash
    ) VALUES (p_decision_id,p_approval_id,v_decision,BTRIM(p_decided_by),lower(p_reason_hash),
        BTRIM(p_idempotency_key),database_now,v_decision_hash,'postgres-j2-ci-approval-v1',
        request_record.request_hash,p_decision_id,request_record.target_hash,'postgres:j2-ci-approval',
        'postgres-j2-ci-approval-verifier-v1',database_now,v_approval_hash,
        request_record.target_hash,request_record.assessment_hash);
    IF v_decision='REJECTED' THEN
        PERFORM set_config('app.j2_approval_transition_task',pause_record.ci_task_id::TEXT,TRUE);
        UPDATE agent_runtime_tasks SET status='QUEUED',blocked_reason=NULL,
            updated_at=database_now
        WHERE id=pause_record.ci_task_id AND status='WAITING_APPROVAL';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'J2 rejected CI task lost its waiting state' USING ERRCODE = '55000';
        END IF;
        DELETE FROM agent_runtime_task_leases WHERE task_id=pause_record.ci_task_id;
        INSERT INTO agent_task_workspace_step_events(
            event_id,run_id,step_id,event_type,step_status,details_json,created_at
        ) VALUES (gen_random_uuid(),pause_record.run_id,pause_record.ci_step_id,
            'J2_CI_APPROVAL_REJECTED_REQUEUED','QUEUED',jsonb_build_object(
                'pauseId',pause_record.pause_id,'approvalId',p_approval_id,
                'decisionHash',v_decision_hash)::TEXT,database_now);
    END IF;
    RETURN QUERY SELECT p_decision_id,v_decision,v_decision_hash,v_approval_hash,
        request_record.target_hash,request_record.expires_at,TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION resume_workspace_regression_ci_after_approval(
    p_pause_id UUID, p_approval_id UUID
)
RETURNS TABLE(
    task_status VARCHAR, resumed_new BOOLEAN,
    approval_hash CHAR(64), approval_target_hash CHAR(64)
)
LANGUAGE plpgsql
AS $$
DECLARE
    pause_record agent_workspace_regression_ci_approval_pauses%ROWTYPE;
    request_record agent_workspace_regression_ci_approval_requests%ROWTYPE;
    decision_record agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    existing agent_workspace_regression_ci_resume_events%ROWTYPE;
    current_status VARCHAR;
    latest_approval UUID;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
    v_resume_id UUID := gen_random_uuid();
    v_resume_hash CHAR(64);
BEGIN
    IF p_pause_id IS NULL OR p_approval_id IS NULL THEN
        RAISE EXCEPTION 'J2 CI approval resume coordinates are incomplete' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_pause_id::TEXT, 389));
    SELECT * INTO pause_record FROM agent_workspace_regression_ci_approval_pauses pause
    WHERE pause.pause_id=p_pause_id;
    SELECT * INTO existing FROM agent_workspace_regression_ci_resume_events resume
    WHERE resume.pause_id=p_pause_id;
    IF FOUND THEN
        IF existing.approval_id <> p_approval_id THEN
            RAISE EXCEPTION 'J2 CI pause was resumed by another approval' USING ERRCODE = '23505';
        END IF;
        SELECT status INTO current_status FROM agent_runtime_tasks WHERE id=existing.ci_task_id;
        RETURN QUERY SELECT current_status,FALSE,existing.approval_hash,existing.approval_target_hash;
        RETURN;
    END IF;
    SELECT * INTO request_record FROM agent_workspace_regression_ci_approval_requests request
    WHERE request.approval_id=p_approval_id AND request.pause_id=p_pause_id;
    SELECT * INTO decision_record FROM agent_workspace_regression_ci_approval_decisions decision
    WHERE decision.approval_id=p_approval_id;
    SELECT link.approval_id INTO latest_approval FROM agent_workspace_regression_ci_pause_approval_links link
    WHERE link.pause_id=p_pause_id ORDER BY link.sequence_no DESC LIMIT 1;
    SELECT status INTO current_status FROM agent_runtime_tasks
    WHERE id=pause_record.ci_task_id FOR UPDATE;
    IF pause_record.pause_id IS NULL OR request_record.approval_id IS NULL
       OR latest_approval <> p_approval_id OR decision_record.decision <> 'APPROVED'
       OR request_record.expires_at <= database_now OR current_status <> 'WAITING_APPROVAL' THEN
        RAISE EXCEPTION 'J2 resume requires latest unexpired APPROVED decision and waiting task'
            USING ERRCODE = '42501';
    END IF;
    v_resume_hash := encode(digest(convert_to(concat_ws('|',
        'j2-ci-approval-resume-v1',v_resume_id::TEXT,p_pause_id::TEXT,p_approval_id::TEXT,
        decision_record.decision_id::TEXT,pause_record.ci_task_id::TEXT,
        decision_record.approval_hash,decision_record.target_hash,
        (extract(epoch from database_now)::numeric(20,6))::TEXT
    ),'UTF8'),'sha256'),'hex')::CHAR(64);
    INSERT INTO agent_workspace_regression_ci_resume_events(
        resume_id,pause_id,approval_id,decision_id,ci_task_id,approval_hash,
        approval_target_hash,resumed_at,resume_hash
    ) VALUES (v_resume_id,p_pause_id,p_approval_id,decision_record.decision_id,
        pause_record.ci_task_id,decision_record.approval_hash,decision_record.target_hash,
        database_now,v_resume_hash);
    PERFORM set_config('app.j2_approval_transition_task',pause_record.ci_task_id::TEXT,TRUE);
    UPDATE agent_runtime_tasks SET status='QUEUED',blocked_reason=NULL,updated_at=database_now
    WHERE id=pause_record.ci_task_id AND status='WAITING_APPROVAL';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'J2 CI task lost its waiting state' USING ERRCODE = '55000';
    END IF;
    INSERT INTO agent_task_workspace_step_events(
        event_id,run_id,step_id,event_type,step_status,details_json,created_at
    ) VALUES (gen_random_uuid(),pause_record.run_id,pause_record.ci_step_id,
        'J2_CI_APPROVAL_RESUMED','QUEUED',jsonb_build_object(
            'pauseId',p_pause_id,'approvalId',p_approval_id,
            'approvalHash',decision_record.approval_hash)::TEXT,database_now);
    RETURN QUERY SELECT 'QUEUED'::VARCHAR,TRUE,decision_record.approval_hash,decision_record.target_hash;
END;
$$;

ALTER TABLE agent_workspace_regression_ci_receipts
    ADD COLUMN assessment_hash CHAR(64) NOT NULL DEFAULT repeat('0',64),
    ADD COLUMN approval_target_hash CHAR(64) NOT NULL DEFAULT repeat('0',64),
    ADD COLUMN approval_hash CHAR(64) NOT NULL DEFAULT repeat('0',64);
ALTER TABLE agent_workspace_regression_ci_receipts
    ALTER COLUMN assessment_hash DROP DEFAULT,
    ALTER COLUMN approval_target_hash DROP DEFAULT,
    ALTER COLUMN approval_hash DROP DEFAULT;
ALTER TABLE agent_workspace_regression_ci_receipts
    ADD CONSTRAINT chk_workspace_regression_ci_approval_hashes CHECK ((
        assessment_hash ~ '^[0-9a-f]{64}$'
        AND approval_target_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
    ) IS TRUE) NOT VALID;
ALTER TABLE agent_workspace_regression_ci_receipts
    ADD CONSTRAINT fk_workspace_regression_ci_receipt_approved_target
    FOREIGN KEY (approval_hash,approval_target_hash,assessment_hash)
    REFERENCES agent_workspace_regression_ci_approval_decisions(
        approval_hash,target_hash,assessment_hash) ON DELETE RESTRICT NOT VALID;

ALTER TABLE agent_workspace_regression_ci_receipts
    DROP CONSTRAINT IF EXISTS chk_workspace_regression_ci_document_binding;
ALTER TABLE agent_workspace_regression_ci_receipts
    ADD CONSTRAINT chk_workspace_regression_ci_document_binding CHECK ((
        jsonb_typeof(receipt_json::JSONB) = 'object'
        AND receipt_json::JSONB ->> 'receiptId' = receipt_id::TEXT
        AND receipt_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
        AND receipt_json::JSONB ->> 'verifierId' = verifier_id
        AND receipt_json::JSONB ->> 'outcome' = outcome
        AND (receipt_json::JSONB ->> 'exitCode')::INTEGER = exit_code
        AND receipt_json::JSONB ->> 'resultDigest' = result_digest
        AND receipt_json::JSONB #>> '{binding,workspaceId}' = workspace_id::TEXT
        AND receipt_json::JSONB #>> '{binding,bindingHash}' = request_binding_hash
        AND receipt_json::JSONB #>> '{binding,diffSnapshotHash}' = diff_snapshot_hash
        AND receipt_json::JSONB #>> '{binding,baseCommit}' = base_commit
        AND receipt_json::JSONB #>> '{binding,headCommit}' = head_commit
        AND receipt_json::JSONB #>> '{binding,assessmentHash}' = assessment_hash
        AND receipt_json::JSONB #>> '{binding,regressionPlanHash}' = plan_hash
        AND receipt_json::JSONB #>> '{binding,selectedTestSetHash}' = selected_test_set_hash
        AND receipt_json::JSONB #>> '{binding,approvalTargetHash}' = approval_target_hash
        AND receipt_json::JSONB #>> '{binding,approvalHash}' = approval_hash
        AND receipt_json::JSONB #>> '{binding,ciConfigurationHash}' = ci_configuration_hash
        AND receipt_json::JSONB #>> '{handle,provider}' = provider
        AND receipt_json::JSONB #>> '{handle,project}' = ci_project
        AND receipt_json::JSONB #>> '{handle,pipeline}' = pipeline
        AND receipt_json::JSONB #>> '{handle,externalRunId}' = external_run_id
        AND (receipt_json::JSONB #>> '{handle,attempt}')::INTEGER = attempt
        AND receipt_json::JSONB #>> '{handle,requestBindingHash}' = request_binding_hash
        AND CASE jsonb_typeof(receipt_json::JSONB #> '{handle,acceptedAt}')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB #>> '{handle,acceptedAt}')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB #>> '{handle,acceptedAt}')::TIMESTAMPTZ
            ELSE NULL END <= started_at
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'startedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'startedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'startedAt')::TIMESTAMPTZ
            ELSE NULL END = started_at
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'finishedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'finishedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'finishedAt')::TIMESTAMPTZ
            ELSE NULL END = finished_at
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'verifiedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'verifiedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'verifiedAt')::TIMESTAMPTZ
            ELSE NULL END = verified_at
        AND jsonb_typeof(receipt_json::JSONB -> 'executedTestIds') = 'array'
        AND jsonb_array_length(receipt_json::JSONB -> 'executedTestIds') > 0
        AND jsonb_typeof(receipt_json::JSONB -> 'evidence') = 'array'
        AND jsonb_array_length(receipt_json::JSONB -> 'evidence') > 0
        AND jsonb_path_exists(receipt_json::JSONB,
            '$.evidence[*] ? (@.kind == "CI_RUN" && @.integrity == "VERIFIED" && @.contentHash == $digest)',
            jsonb_build_object('digest',result_digest))
    ) IS TRUE) NOT VALID;

DROP FUNCTION append_workspace_regression_ci_receipt(
    UUID,UUID,UUID,VARCHAR,VARCHAR,VARCHAR,VARCHAR,VARCHAR,INTEGER,
    CHAR,CHAR,VARCHAR,VARCHAR,CHAR,CHAR,CHAR,VARCHAR,INTEGER,CHAR,VARCHAR,
    TIMESTAMP WITH TIME ZONE,TIMESTAMP WITH TIME ZONE,TIMESTAMP WITH TIME ZONE,
    CHAR,CHAR,TEXT
);

CREATE FUNCTION append_workspace_regression_ci_receipt(
    p_receipt_id UUID, p_journey_id UUID, p_workspace_id UUID, p_idempotency_key VARCHAR,
    p_provider VARCHAR, p_project VARCHAR, p_pipeline VARCHAR, p_external_run_id VARCHAR,
    p_attempt INTEGER, p_binding_hash CHAR(64), p_diff_snapshot_hash CHAR(64),
    p_base_commit VARCHAR, p_head_commit VARCHAR, p_plan_hash CHAR(64),
    p_selected_hash CHAR(64), p_config_hash CHAR(64), p_assessment_hash CHAR(64),
    p_approval_target_hash CHAR(64), p_approval_hash CHAR(64), p_outcome VARCHAR,
    p_exit_code INTEGER, p_result_digest CHAR(64), p_verifier_id VARCHAR,
    p_started_at TIMESTAMP WITH TIME ZONE, p_finished_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE, p_receipt_hash CHAR(64),
    p_document_hash CHAR(64), p_document_json TEXT
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    assessment agent_workspace_regression_assessments%ROWTYPE;
    approval agent_workspace_regression_ci_approval_decisions%ROWTYPE;
    approval_request agent_workspace_regression_ci_approval_requests%ROWTYPE;
    existing agent_workspace_regression_ci_receipts%ROWTYPE;
    accepted_at TIMESTAMP WITH TIME ZONE;
BEGIN
    IF p_receipt_id IS NULL OR p_journey_id IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL OR NULLIF(BTRIM(p_idempotency_key),'') IS NULL
       OR encode(digest(convert_to(p_document_json,'UTF8'),'sha256'),'hex') <> p_document_hash
       OR p_assessment_hash !~ '^[0-9a-f]{64}$'
       OR p_approval_target_hash !~ '^[0-9a-f]{64}$' OR p_approval_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Regression CI receipt command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    BEGIN
        accepted_at := CASE jsonb_typeof(p_document_json::JSONB #> '{handle,acceptedAt}')
            WHEN 'number' THEN to_timestamp((p_document_json::JSONB #>> '{handle,acceptedAt}')::DOUBLE PRECISION)
            WHEN 'string' THEN (p_document_json::JSONB #>> '{handle,acceptedAt}')::TIMESTAMPTZ
            ELSE NULL END;
    EXCEPTION WHEN OTHERS THEN
        RAISE EXCEPTION 'Regression CI receipt acceptedAt is invalid' USING ERRCODE = '22023';
    END;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_journey_id::TEXT || ':' || BTRIM(p_idempotency_key),385));
    SELECT * INTO existing FROM agent_workspace_regression_ci_receipts item
    WHERE item.journey_id=p_journey_id AND item.idempotency_key=BTRIM(p_idempotency_key) FOR SHARE;
    IF existing.receipt_id IS NOT NULL THEN
        IF existing.receipt_id <> p_receipt_id OR existing.receipt_hash <> p_receipt_hash
           OR existing.document_hash <> p_document_hash OR existing.assessment_hash <> p_assessment_hash
           OR existing.approval_target_hash <> p_approval_target_hash
           OR existing.approval_hash <> p_approval_hash THEN
            RAISE EXCEPTION 'Regression CI receipt idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_hash,FALSE;
        RETURN;
    END IF;
    SELECT * INTO assessment FROM agent_workspace_regression_assessments item
    WHERE item.journey_id=p_journey_id FOR SHARE;
    SELECT * INTO approval FROM agent_workspace_regression_ci_approval_decisions item
    WHERE item.approval_hash=p_approval_hash AND item.target_hash=p_approval_target_hash
      AND item.assessment_hash=p_assessment_hash;
    SELECT * INTO approval_request FROM agent_workspace_regression_ci_approval_requests request
    WHERE request.approval_id=approval.approval_id;
    IF assessment.journey_id IS NULL OR assessment.workspace_id <> p_workspace_id
       OR assessment.plan_status <> 'READY' OR assessment.assessment_hash <> p_assessment_hash
       OR assessment.diff_snapshot_hash <> p_diff_snapshot_hash
       OR assessment.base_commit <> p_base_commit OR assessment.head_commit <> p_head_commit
       OR assessment.plan_hash <> p_plan_hash OR assessment.selected_test_set_hash <> p_selected_hash
       OR approval.decision <> 'APPROVED' OR approval.target_hash <> approval_request.target_hash
       OR approval_request.journey_id <> p_journey_id OR approval_request.workspace_id <> p_workspace_id
       OR approval_request.ci_idempotency_key <> BTRIM(p_idempotency_key)
       OR approval_request.plan_hash <> p_plan_hash
       OR approval_request.selected_test_set_hash <> p_selected_hash
       OR approval_request.ci_configuration_hash <> p_config_hash
       OR NOT EXISTS (SELECT 1 FROM agent_workspace_regression_ci_pause_approval_links link
           WHERE link.pause_id=approval_request.pause_id AND link.approval_id=approval_request.approval_id
             AND link.sequence_no=(SELECT max(latest.sequence_no)
                 FROM agent_workspace_regression_ci_pause_approval_links latest
                 WHERE latest.pause_id=approval_request.pause_id))
       OR accepted_at IS NULL OR accepted_at < approval.decided_at
       OR accepted_at >= approval_request.expires_at OR accepted_at > p_started_at
       OR p_started_at < approval.decided_at OR p_started_at >= approval_request.expires_at THEN
        RAISE EXCEPTION 'CI receipt is not bound to the current exact approved J2 target'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_workspace_regression_ci_receipts(
        receipt_id,journey_id,workspace_id,idempotency_key,provider,ci_project,pipeline,
        external_run_id,attempt,request_binding_hash,diff_snapshot_hash,base_commit,head_commit,
        plan_hash,selected_test_set_hash,ci_configuration_hash,assessment_hash,
        approval_target_hash,approval_hash,outcome,exit_code,result_digest,verifier_id,
        started_at,finished_at,verified_at,receipt_hash,document_hash,receipt_json
    ) VALUES (p_receipt_id,p_journey_id,p_workspace_id,BTRIM(p_idempotency_key),p_provider,
        p_project,p_pipeline,p_external_run_id,p_attempt,p_binding_hash,p_diff_snapshot_hash,
        p_base_commit,p_head_commit,p_plan_hash,p_selected_hash,p_config_hash,p_assessment_hash,
        p_approval_target_hash,p_approval_hash,p_outcome,p_exit_code,p_result_digest,p_verifier_id,
        p_started_at,p_finished_at,p_verified_at,p_receipt_hash,p_document_hash,p_document_json);
    RETURN QUERY SELECT p_receipt_hash,TRUE;
END;
$$;

COMMENT ON TABLE agent_workspace_regression_ci_approval_pauses IS
    'Immutable exact J2 plan-to-CI pause coordinates and ordered selected tests.';
COMMENT ON TABLE agent_workspace_regression_ci_approval_requests IS
    'Append-only expiring independent approval requests for one exact J2 CI target.';
COMMENT ON TABLE agent_workspace_regression_ci_approval_decisions IS
    'Exactly-once independent decisions and server-verifiable J2 CI approval claims.';
COMMENT ON TABLE agent_workspace_regression_ci_pause_approval_links IS
    'Append-only renewal order for the current exact J2 CI approval request.';
COMMENT ON TABLE agent_workspace_regression_ci_resume_events IS
    'Exactly-once evidence that an approved current J2 target released the waiting CI task.';
