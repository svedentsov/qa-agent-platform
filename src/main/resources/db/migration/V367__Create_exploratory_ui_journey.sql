CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_exploratory_plans
(
    journey_id       UUID PRIMARY KEY,
    plan_id          UUID                     NOT NULL UNIQUE,
    workspace_id     UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    task_board_id    UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    task_id          UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    idempotency_key  VARCHAR(200)             NOT NULL,
    policy_version   VARCHAR(80)              NOT NULL,
    plan_hash        CHAR(64)                 NOT NULL UNIQUE,
    document_hash    CHAR(64)                 NOT NULL,
    plan_json        TEXT                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_exploratory_plan_replay UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_exploratory_plan_hashes CHECK (
        plan_hash ~ '^[0-9a-f]{64}$' AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_plan_document_hash CHECK (
        document_hash = encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_exploratory_plan_binding CHECK (
        plan_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND plan_json::JSONB ->> 'planId' = plan_id::TEXT
        AND plan_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND plan_json::JSONB #>> '{scope,taskBoardId}' = task_board_id::TEXT
        AND plan_json::JSONB #>> '{scope,taskId}' = task_id::TEXT
        AND plan_json::JSONB ->> 'policyVersion' = policy_version
        AND plan_json::JSONB ->> 'planHash' = plan_hash
        AND plan_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(plan_json::JSONB -> 'allowedOrigins') > 0
        AND JSONB_ARRAY_LENGTH(plan_json::JSONB -> 'allowedActions') > 0
        AND JSONB_ARRAY_LENGTH(plan_json::JSONB -> 'allowedInputData') > 0
        AND JSONB_ARRAY_LENGTH(plan_json::JSONB -> 'objectives') > 0
        AND JSONB_ARRAY_LENGTH(plan_json::JSONB -> 'stopConditions') > 0
    ),
    CONSTRAINT chk_agent_exploratory_plan_no_dangerous_permissions CHECK (
        NOT (plan_json::JSONB -> 'allowedActions' ?| ARRAY[
            'SUBMIT_FORM', 'UPLOAD_FILE', 'DOWNLOAD_FILE', 'DELETE_RESOURCE',
            'PURCHASE', 'SEND_MESSAGE', 'CHANGE_PERMISSION', 'CUSTOM'
        ])
        AND NOT (plan_json::JSONB -> 'allowedInputData' ?| ARRAY[
            'PERSONAL', 'SECRET', 'PRODUCTION', 'UNKNOWN'
        ])
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_plan_workspace_time
    ON agent_exploratory_plans(workspace_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS agent_exploratory_runs
(
    run_id            UUID PRIMARY KEY,
    journey_id        UUID                     NOT NULL
        REFERENCES agent_exploratory_plans(journey_id) ON DELETE RESTRICT,
    workspace_id      UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    plan_id           UUID                     NOT NULL,
    idempotency_key   VARCHAR(200)             NOT NULL,
    state             VARCHAR(40)              NOT NULL,
    plan_hash         CHAR(64)                 NOT NULL,
    action_plan_hash  CHAR(64)                 NOT NULL,
    trace_hash        CHAR(64)                 NOT NULL,
    action_count      INTEGER                  NOT NULL,
    run_hash          CHAR(64)                 NOT NULL UNIQUE,
    document_hash     CHAR(64)                 NOT NULL,
    run_json          TEXT                     NOT NULL,
    started_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_exploratory_run_replay UNIQUE (journey_id, idempotency_key),
    CONSTRAINT chk_agent_exploratory_run_state CHECK (
        state IN ('POLICY_STOPPED', 'PRIVACY_STOPPED', 'EVIDENCE_INCOMPLETE', 'COMPLETED')
    ),
    CONSTRAINT chk_agent_exploratory_run_count CHECK (action_count BETWEEN 0 AND 10000),
    CONSTRAINT chk_agent_exploratory_run_time CHECK (finished_at >= started_at),
    CONSTRAINT chk_agent_exploratory_run_hashes CHECK (
        plan_hash ~ '^[0-9a-f]{64}$'
        AND action_plan_hash ~ '^[0-9a-f]{64}$'
        AND trace_hash ~ '^[0-9a-f]{64}$'
        AND run_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_run_document_hash CHECK (
        document_hash = encode(digest(convert_to(run_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_exploratory_run_binding CHECK (
        run_json::JSONB ->> 'runId' = run_id::TEXT
        AND run_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND run_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND run_json::JSONB ->> 'planId' = plan_id::TEXT
        AND run_json::JSONB ->> 'state' = state
        AND run_json::JSONB ->> 'planHash' = plan_hash
        AND run_json::JSONB ->> 'actionPlanHash' = action_plan_hash
        AND run_json::JSONB ->> 'traceHash' = trace_hash
        AND run_json::JSONB ->> 'runHash' = run_hash
        AND run_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(run_json::JSONB -> 'trace') = action_count
    ),
    CONSTRAINT chk_agent_exploratory_run_terminal_shape CHECK (
        (
            state = 'COMPLETED'
            AND run_json::JSONB -> 'openedSession' <> 'null'::JSONB
            AND run_json::JSONB -> 'closedSession' <> 'null'::JSONB
            AND run_json::JSONB -> 'stop' = 'null'::JSONB
        )
        OR
        (
            state <> 'COMPLETED'
            AND run_json::JSONB -> 'stop' <> 'null'::JSONB
            AND (
                (
                    run_json::JSONB -> 'openedSession' = 'null'::JSONB
                    AND run_json::JSONB -> 'closedSession' = 'null'::JSONB
                    AND action_count = 0
                )
                OR
                (
                    run_json::JSONB -> 'openedSession' <> 'null'::JSONB
                    AND run_json::JSONB -> 'closedSession' <> 'null'::JSONB
                )
            )
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_run_journey_time
    ON agent_exploratory_runs(journey_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS agent_exploratory_findings
(
    package_id       UUID PRIMARY KEY,
    journey_id       UUID                     NOT NULL
        REFERENCES agent_exploratory_plans(journey_id) ON DELETE RESTRICT,
    run_id           UUID                     NOT NULL
        REFERENCES agent_exploratory_runs(run_id) ON DELETE RESTRICT,
    workspace_id     UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key  VARCHAR(200)             NOT NULL,
    state            VARCHAR(40)              NOT NULL,
    run_hash         CHAR(64)                 NOT NULL,
    trace_hash       CHAR(64)                 NOT NULL,
    package_hash     CHAR(64)                 NOT NULL UNIQUE,
    document_hash    CHAR(64)                 NOT NULL,
    findings_json    TEXT                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_exploratory_findings_replay UNIQUE (run_id, idempotency_key),
    CONSTRAINT chk_agent_exploratory_findings_state CHECK (state = 'REVIEW_REQUIRED'),
    CONSTRAINT chk_agent_exploratory_findings_hashes CHECK (
        run_hash ~ '^[0-9a-f]{64}$'
        AND trace_hash ~ '^[0-9a-f]{64}$'
        AND package_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_findings_document_hash CHECK (
        document_hash = encode(digest(convert_to(findings_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_exploratory_findings_binding CHECK (
        findings_json::JSONB ->> 'packageId' = package_id::TEXT
        AND findings_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND findings_json::JSONB ->> 'runId' = run_id::TEXT
        AND findings_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND findings_json::JSONB ->> 'state' = state
        AND findings_json::JSONB ->> 'runHash' = run_hash
        AND findings_json::JSONB ->> 'traceHash' = trace_hash
        AND findings_json::JSONB ->> 'packageHash' = package_hash
        AND findings_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(findings_json::JSONB -> 'findings') > 0
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_findings_run_time
    ON agent_exploratory_findings(run_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS agent_exploratory_human_reviews
(
    review_id          UUID PRIMARY KEY,
    package_id         UUID                     NOT NULL
        REFERENCES agent_exploratory_findings(package_id) ON DELETE RESTRICT,
    journey_id         UUID                     NOT NULL
        REFERENCES agent_exploratory_plans(journey_id) ON DELETE RESTRICT,
    run_id             UUID                     NOT NULL
        REFERENCES agent_exploratory_runs(run_id) ON DELETE RESTRICT,
    workspace_id       UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key    VARCHAR(200)             NOT NULL,
    package_hash       CHAR(64)                 NOT NULL,
    run_hash           CHAR(64)                 NOT NULL,
    review_hash        CHAR(64)                 NOT NULL UNIQUE,
    server_receipt_id  VARCHAR(200)             NOT NULL UNIQUE,
    document_hash      CHAR(64)                 NOT NULL,
    review_json        TEXT                     NOT NULL,
    reviewed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    verified_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_exploratory_review_replay UNIQUE (package_id, idempotency_key),
    CONSTRAINT chk_agent_exploratory_review_time CHECK (verified_at >= reviewed_at),
    CONSTRAINT chk_agent_exploratory_review_hashes CHECK (
        package_hash ~ '^[0-9a-f]{64}$'
        AND run_hash ~ '^[0-9a-f]{64}$'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_exploratory_review_document_hash CHECK (
        document_hash = encode(digest(convert_to(review_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_exploratory_review_binding CHECK (
        review_json::JSONB #>> '{claim,reviewId}' = review_id::TEXT
        AND review_json::JSONB #>> '{claim,packageId}' = package_id::TEXT
        AND review_json::JSONB #>> '{claim,journeyId}' = journey_id::TEXT
        AND review_json::JSONB #>> '{claim,runId}' = run_id::TEXT
        AND review_json::JSONB #>> '{claim,scope,workspaceId}' = workspace_id::TEXT
        AND review_json::JSONB #>> '{claim,packageHash}' = package_hash
        AND review_json::JSONB #>> '{claim,runHash}' = run_hash
        AND review_json::JSONB #>> '{claim,serverReceiptId}' = server_receipt_id
        AND review_json::JSONB ->> 'reviewHash' = review_hash
        AND review_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(review_json::JSONB #> '{claim,items}') > 0
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_exploratory_review_package_time
    ON agent_exploratory_human_reviews(package_id, verified_at DESC);

CREATE OR REPLACE FUNCTION append_agent_exploratory_plan(
    p_journey_id UUID,
    p_plan_id UUID,
    p_workspace_id UUID,
    p_task_board_id UUID,
    p_task_id UUID,
    p_idempotency_key VARCHAR,
    p_policy_version VARCHAR,
    p_plan_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_exploratory_plans%ROWTYPE;
    workspace agent_task_workspaces%ROWTYPE;
    exact_key TEXT;
    unsafe_text BOOLEAN;
BEGIN
    IF p_journey_id IS NULL OR p_plan_id IS NULL OR p_workspace_id IS NULL
       OR p_task_board_id IS NULL OR p_task_id IS NULL OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Exploratory plan command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 367));
    SELECT item.* INTO existing
    FROM agent_exploratory_plans item
    WHERE item.workspace_id = p_workspace_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.journey_id IS NOT NULL THEN
        IF existing.journey_id <> p_journey_id OR existing.plan_id <> p_plan_id
           OR existing.plan_hash <> p_plan_hash OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Exploratory plan idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.plan_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO workspace FROM agent_task_workspaces item
    WHERE item.id = p_workspace_id FOR SHARE;
    IF workspace.id IS NULL OR workspace.status NOT IN ('READY', 'RUNNING')
       OR workspace.task_board_id IS DISTINCT FROM p_task_board_id
       OR workspace.task_id IS DISTINCT FROM p_task_id
       OR NOT EXISTS (
           SELECT 1 FROM agent_runtime_tasks task
           WHERE task.id = p_task_id AND task.board_id = p_task_board_id
       ) THEN
        RAISE EXCEPTION 'Exploratory plan workspace scope is not executable' USING ERRCODE = '23514';
    END IF;
    exact_key := 'j4-plan:' || p_workspace_id || ':' || p_journey_id || ':' || p_plan_id
        || ':' || SUBSTRING(p_plan_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Exploratory plan idempotency key is not exact' USING ERRCODE = '23514';
    END IF;
    SELECT
        COALESCE(p_document_json::JSONB #>> '{mission,status}', '') NOT IN ('CLEAN', 'REDACTED')
        OR COALESCE(p_document_json::JSONB #>> '{mission,scannerReceiptHash}', '') !~ '^[0-9a-f]{64}$'
        OR EXISTS (
            SELECT 1 FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'objectives') item
            WHERE item ->> 'status' NOT IN ('CLEAN', 'REDACTED')
               OR COALESCE(item ->> 'scannerReceiptHash', '') !~ '^[0-9a-f]{64}$'
        )
        OR EXISTS (
            SELECT 1 FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'stopConditions') item
            WHERE item ->> 'status' NOT IN ('CLEAN', 'REDACTED')
               OR COALESCE(item ->> 'scannerReceiptHash', '') !~ '^[0-9a-f]{64}$'
        )
    INTO unsafe_text;
    IF unsafe_text THEN
        RAISE EXCEPTION 'Exploratory plan text lacks a sanitization receipt' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_exploratory_plans(
        journey_id, plan_id, workspace_id, task_board_id, task_id,
        idempotency_key, policy_version, plan_hash, document_hash, plan_json, created_at
    ) VALUES (
        p_journey_id, p_plan_id, p_workspace_id, p_task_board_id, p_task_id,
        BTRIM(p_idempotency_key), BTRIM(p_policy_version), p_plan_hash,
        p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_plan_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_exploratory_run(
    p_run_id UUID,
    p_journey_id UUID,
    p_workspace_id UUID,
    p_plan_id UUID,
    p_idempotency_key VARCHAR,
    p_state VARCHAR,
    p_plan_hash CHAR(64),
    p_action_plan_hash CHAR(64),
    p_trace_hash CHAR(64),
    p_action_count INTEGER,
    p_run_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_started_at TIMESTAMP WITH TIME ZONE,
    p_finished_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_exploratory_runs%ROWTYPE;
    plan agent_exploratory_plans%ROWTYPE;
    exact_key TEXT;
    calculated_trace_hash TEXT;
    trace_valid BOOLEAN;
    unsafe_ref BOOLEAN;
    missing_safe_ref BOOLEAN;
    invalid_artifact_hash BOOLEAN;
    isolation_invalid BOOLEAN;
    browser_safety_invalid BOOLEAN;
    safe_kinds INTEGER;
BEGIN
    IF p_run_id IS NULL OR p_journey_id IS NULL OR p_workspace_id IS NULL OR p_plan_id IS NULL
       OR p_document_json IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Exploratory run command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_journey_id::TEXT || ':' || BTRIM(p_idempotency_key), 367));
    SELECT item.* INTO existing FROM agent_exploratory_runs item
    WHERE item.journey_id = p_journey_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.run_id IS NOT NULL THEN
        IF existing.run_id <> p_run_id OR existing.run_hash <> p_run_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Exploratory run idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.run_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO plan FROM agent_exploratory_plans item
    WHERE item.journey_id = p_journey_id FOR SHARE;
    IF plan.journey_id IS NULL OR plan.workspace_id <> p_workspace_id OR plan.plan_id <> p_plan_id
       OR plan.plan_hash <> p_plan_hash THEN
        RAISE EXCEPTION 'Exploratory run is not bound to its immutable plan' USING ERRCODE = '23514';
    END IF;
    exact_key := 'j4-run:' || p_workspace_id || ':' || p_journey_id || ':' || p_run_id
        || ':' || SUBSTRING(p_plan_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Exploratory run idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    WITH entries AS (
        SELECT value, ordinal::INTEGER AS ordinal,
               LAG(value ->> 'entryHash') OVER (ORDER BY ordinal) AS prior_hash
        FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'trace') WITH ORDINALITY AS item(value, ordinal)
    )
    SELECT COALESCE(BOOL_AND(
        (value ->> 'sequence')::INTEGER = ordinal
        AND value ->> 'previousEntryHash' = COALESCE(prior_hash, REPEAT('0', 64))
        AND value #>> '{intent,actionId}' = value #>> '{receipt,claim,actionId}'
        AND value #>> '{intent,sequence}' = value #>> '{receipt,claim,sequence}'
        AND value #>> '{policyDecision,decision}' = 'ALLOW'
        AND value #>> '{policyDecision,decisionHash}' = value #>> '{receipt,claim,policyDecisionHash}'
        AND COALESCE(value ->> 'entryHash', '') ~ '^[0-9a-f]{64}$'
        AND COALESCE(value ->> 'previousEntryHash', '') ~ '^[0-9a-f]{64}$'
        AND COALESCE(value #>> '{receipt,receiptHash}', '') ~ '^[0-9a-f]{64}$'
        AND NOT ((value #> '{intent,input}') ?| ARRAY['raw', 'text', 'value', 'content'])
    ), TRUE) INTO trace_valid FROM entries;
    SELECT encode(digest(convert_to(COALESCE(STRING_AGG(
        value ->> 'entryHash', ',' ORDER BY ordinal), ''), 'UTF8'), 'sha256'), 'hex')
    INTO calculated_trace_hash
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'trace') WITH ORDINALITY AS item(value, ordinal);
    IF NOT trace_valid OR calculated_trace_hash <> p_trace_hash
       OR JSONB_ARRAY_LENGTH(p_document_json::JSONB -> 'trace') <> p_action_count THEN
        RAISE EXCEPTION 'Exploratory action trace chain is invalid' USING ERRCODE = '23514';
    END IF;

    SELECT COALESCE(BOOL_OR(
        artifact ->> 'sanitizationStatus' IN ('BLOCKED', 'UNKNOWN')
        AND COALESCE(artifact ->> 'safeStorageRef', '') <> ''
    ), FALSE), COALESCE(BOOL_OR(
        artifact ->> 'sanitizationStatus' IN ('CLEAN', 'REDACTED')
        AND COALESCE(artifact ->> 'safeStorageRef', '') NOT LIKE 'artifact://sanitized/%'
    ), FALSE), COALESCE(BOOL_OR(
        COALESCE(artifact ->> 'sourceHash', '') !~ '^[0-9a-f]{64}$'
        OR COALESCE(artifact ->> 'safeContentHash', '') !~ '^[0-9a-f]{64}$'
        OR COALESCE(artifact ->> 'scannerReceiptHash', '') !~ '^[0-9a-f]{64}$'
    ), FALSE)
    INTO unsafe_ref, missing_safe_ref, invalid_artifact_hash
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'trace') entry
    CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(entry #> '{receipt,claim,artifacts}') artifact;
    IF unsafe_ref OR missing_safe_ref OR invalid_artifact_hash THEN
        RAISE EXCEPTION 'Exploratory evidence contains an unsafe storage reference' USING ERRCODE = '23514';
    END IF;

    SELECT
        (
            p_document_json::JSONB -> 'openedSession' <> 'null'::JSONB
            AND (
                COALESCE((p_document_json::JSONB #>> '{openedSession,claim,freshProfile}')::BOOLEAN, FALSE) = FALSE
                OR COALESCE((p_document_json::JSONB #>> '{openedSession,claim,isolatedStorage}')::BOOLEAN, FALSE) = FALSE
                OR COALESCE((p_document_json::JSONB #>> '{openedSession,claim,networkMutationsBlocked}')::BOOLEAN, FALSE) = FALSE
                OR COALESCE((p_document_json::JSONB #>> '{openedSession,claim,downloadsBlocked}')::BOOLEAN, FALSE) = FALSE
            )
        )
        OR
        (
            p_document_json::JSONB -> 'closedSession' <> 'null'::JSONB
            AND (
                COALESCE((p_document_json::JSONB #>> '{closedSession,claim,profileDestroyed}')::BOOLEAN, FALSE) = FALSE
                OR COALESCE((p_document_json::JSONB #>> '{closedSession,claim,storageDestroyed}')::BOOLEAN, FALSE) = FALSE
            )
        )
    INTO isolation_invalid;
    SELECT COALESCE(BOOL_OR(
        COALESCE((entry #>> '{receipt,claim,networkMutationAttempted}')::BOOLEAN, FALSE)
            AND COALESCE((entry #>> '{receipt,claim,networkMutationBlocked}')::BOOLEAN, FALSE) = FALSE
        OR COALESCE((entry #>> '{receipt,claim,externalNavigationAttempted}')::BOOLEAN, FALSE)
            AND COALESCE((entry #>> '{receipt,claim,externalNavigationBlocked}')::BOOLEAN, FALSE) = FALSE
        OR entry #>> '{receipt,claim,observedEffect}' = 'REMOTE_MUTATION'
    ), FALSE) INTO browser_safety_invalid
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'trace') entry;
    IF isolation_invalid OR browser_safety_invalid THEN
        RAISE EXCEPTION 'Exploratory browser isolation or safety proof is invalid' USING ERRCODE = '23514';
    END IF;

    IF p_state = 'COMPLETED' THEN
        SELECT COUNT(DISTINCT artifact ->> 'kind') INTO safe_kinds
        FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'trace') entry
        CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(entry #> '{receipt,claim,artifacts}') artifact
        WHERE artifact ->> 'sanitizationStatus' IN ('CLEAN', 'REDACTED')
          AND artifact ->> 'kind' IN ('SCREENSHOT', 'HAR', 'CONSOLE');
        IF safe_kinds <> 3 THEN
            RAISE EXCEPTION 'Completed exploratory run lacks screenshot, HAR or console evidence'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    INSERT INTO agent_exploratory_runs(
        run_id, journey_id, workspace_id, plan_id, idempotency_key, state,
        plan_hash, action_plan_hash, trace_hash, action_count,
        run_hash, document_hash, run_json, started_at, finished_at
    ) VALUES (
        p_run_id, p_journey_id, p_workspace_id, p_plan_id, BTRIM(p_idempotency_key), p_state,
        p_plan_hash, p_action_plan_hash, p_trace_hash, p_action_count,
        p_run_hash, p_document_hash, p_document_json, p_started_at, p_finished_at
    );
    RETURN QUERY SELECT p_run_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_exploratory_findings(
    p_package_id UUID,
    p_journey_id UUID,
    p_run_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_state VARCHAR,
    p_run_hash CHAR(64),
    p_trace_hash CHAR(64),
    p_package_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_created_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_exploratory_findings%ROWTYPE;
    run agent_exploratory_runs%ROWTYPE;
    exact_key TEXT;
    unknown_reference BOOLEAN;
    unsafe_text BOOLEAN;
BEGIN
    IF p_package_id IS NULL OR p_journey_id IS NULL OR p_run_id IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Exploratory findings command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_run_id::TEXT || ':' || BTRIM(p_idempotency_key), 367));
    SELECT item.* INTO existing FROM agent_exploratory_findings item
    WHERE item.run_id = p_run_id AND item.idempotency_key = BTRIM(p_idempotency_key) FOR SHARE;
    IF existing.package_id IS NOT NULL THEN
        IF existing.package_id <> p_package_id OR existing.package_hash <> p_package_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Exploratory findings idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.package_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO run FROM agent_exploratory_runs item WHERE item.run_id = p_run_id FOR SHARE;
    IF run.run_id IS NULL OR run.journey_id <> p_journey_id OR run.workspace_id <> p_workspace_id
       OR run.state <> 'COMPLETED' OR run.run_hash <> p_run_hash OR run.trace_hash <> p_trace_hash THEN
        RAISE EXCEPTION 'Exploratory findings are not bound to a completed evidence run'
            USING ERRCODE = '23514';
    END IF;
    exact_key := 'j4-findings:' || p_workspace_id || ':' || p_run_id || ':' || p_package_id
        || ':' || SUBSTRING(p_run_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Exploratory findings idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    SELECT EXISTS (
        SELECT 1
        FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'findings') finding
        CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS_TEXT(finding -> 'reproductionActionIds') action_ref
        WHERE NOT EXISTS (
            SELECT 1 FROM JSONB_ARRAY_ELEMENTS(run.run_json::JSONB -> 'trace') entry
            WHERE entry #>> '{intent,actionId}' = action_ref
        )
    ) OR EXISTS (
        SELECT 1
        FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'findings') finding
        CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS_TEXT(finding -> 'evidenceArtifactIds') evidence_ref
        WHERE NOT EXISTS (
            SELECT 1
            FROM JSONB_ARRAY_ELEMENTS(run.run_json::JSONB -> 'trace') entry
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(entry #> '{receipt,claim,artifacts}') artifact
            WHERE artifact ->> 'artifactId' = evidence_ref
              AND artifact ->> 'sanitizationStatus' IN ('CLEAN', 'REDACTED')
        )
    ) INTO unknown_reference;
    IF unknown_reference THEN
        RAISE EXCEPTION 'Exploratory finding references unknown or unsafe evidence' USING ERRCODE = '23514';
    END IF;
    SELECT COALESCE(BOOL_OR(
        COALESCE(finding #>> '{title,status}', '') NOT IN ('CLEAN', 'REDACTED')
        OR COALESCE(finding #>> '{observed,status}', '') NOT IN ('CLEAN', 'REDACTED')
        OR COALESCE(finding #>> '{expected,status}', '') NOT IN ('CLEAN', 'REDACTED')
        OR COALESCE(finding #>> '{title,scannerReceiptHash}', '') !~ '^[0-9a-f]{64}$'
        OR COALESCE(finding #>> '{observed,scannerReceiptHash}', '') !~ '^[0-9a-f]{64}$'
        OR COALESCE(finding #>> '{expected,scannerReceiptHash}', '') !~ '^[0-9a-f]{64}$'
    ), TRUE) INTO unsafe_text
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB -> 'findings') finding;
    IF unsafe_text THEN
        RAISE EXCEPTION 'Exploratory finding text lacks a sanitization receipt' USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_exploratory_findings(
        package_id, journey_id, run_id, workspace_id, idempotency_key, state,
        run_hash, trace_hash, package_hash, document_hash, findings_json, created_at
    ) VALUES (
        p_package_id, p_journey_id, p_run_id, p_workspace_id, BTRIM(p_idempotency_key), p_state,
        p_run_hash, p_trace_hash, p_package_hash, p_document_hash, p_document_json, p_created_at
    );
    RETURN QUERY SELECT p_package_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_exploratory_human_review(
    p_review_id UUID,
    p_package_id UUID,
    p_journey_id UUID,
    p_run_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_package_hash CHAR(64),
    p_run_hash CHAR(64),
    p_review_hash CHAR(64),
    p_server_receipt_id VARCHAR,
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_reviewed_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_exploratory_human_reviews%ROWTYPE;
    findings agent_exploratory_findings%ROWTYPE;
    exact_key TEXT;
    item_mismatch BOOLEAN;
    unsafe_text BOOLEAN;
BEGIN
    IF p_review_id IS NULL OR p_package_id IS NULL OR p_journey_id IS NULL OR p_run_id IS NULL
       OR p_workspace_id IS NULL OR p_document_json IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Exploratory human review command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_package_id::TEXT || ':' || BTRIM(p_idempotency_key), 367));
    SELECT item.* INTO existing FROM agent_exploratory_human_reviews item
    WHERE item.package_id = p_package_id AND item.idempotency_key = BTRIM(p_idempotency_key) FOR SHARE;
    IF existing.review_id IS NOT NULL THEN
        IF existing.review_id <> p_review_id OR existing.review_hash <> p_review_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Exploratory review idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.review_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO findings FROM agent_exploratory_findings item
    WHERE item.package_id = p_package_id FOR SHARE;
    IF findings.package_id IS NULL OR findings.journey_id <> p_journey_id
       OR findings.run_id <> p_run_id OR findings.workspace_id <> p_workspace_id
       OR findings.package_hash <> p_package_hash OR findings.run_hash <> p_run_hash THEN
        RAISE EXCEPTION 'Human review is not bound to the exact finding package' USING ERRCODE = '23514';
    END IF;
    exact_key := 'j4-review:' || p_workspace_id || ':' || p_package_id || ':' || p_review_id
        || ':' || SUBSTRING(p_package_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Exploratory review idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    SELECT EXISTS (
        (SELECT finding ->> 'findingId'
         FROM JSONB_ARRAY_ELEMENTS(findings.findings_json::JSONB -> 'findings') finding
         EXCEPT
         SELECT item ->> 'findingId'
         FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB #> '{claim,items}') item)
        UNION ALL
        (SELECT item ->> 'findingId'
         FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB #> '{claim,items}') item
         EXCEPT
         SELECT finding ->> 'findingId'
         FROM JSONB_ARRAY_ELEMENTS(findings.findings_json::JSONB -> 'findings') finding)
    ) OR EXISTS (
        SELECT 1 FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB #> '{claim,items}') item
        WHERE item ->> 'verdict' = 'CONFIRMED'
          AND COALESCE((item ->> 'reproducedByHuman')::BOOLEAN, FALSE) = FALSE
    ) INTO item_mismatch;
    IF item_mismatch THEN
        RAISE EXCEPTION 'Human review does not cover findings or claims unproduced confirmation'
            USING ERRCODE = '23514';
    END IF;
    SELECT COALESCE(BOOL_OR(
        COALESCE(item #>> '{note,status}', '') NOT IN ('CLEAN', 'REDACTED')
        OR COALESCE(item #>> '{note,scannerReceiptHash}', '') !~ '^[0-9a-f]{64}$'
    ), TRUE) INTO unsafe_text
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB #> '{claim,items}') item;
    IF unsafe_text THEN
        RAISE EXCEPTION 'Human review note lacks a sanitization receipt' USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_exploratory_human_reviews(
        review_id, package_id, journey_id, run_id, workspace_id, idempotency_key,
        package_hash, run_hash, review_hash, server_receipt_id,
        document_hash, review_json, reviewed_at, verified_at
    ) VALUES (
        p_review_id, p_package_id, p_journey_id, p_run_id, p_workspace_id,
        BTRIM(p_idempotency_key), p_package_hash, p_run_hash, p_review_hash,
        BTRIM(p_server_receipt_id), p_document_hash, p_document_json, p_reviewed_at, p_verified_at
    );
    RETURN QUERY SELECT p_review_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_exploratory_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_exploratory_plan_update ON agent_exploratory_plans;
CREATE TRIGGER trg_agent_exploratory_plan_update
    BEFORE UPDATE ON agent_exploratory_plans
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();
DROP TRIGGER IF EXISTS trg_agent_exploratory_plan_delete ON agent_exploratory_plans;
CREATE TRIGGER trg_agent_exploratory_plan_delete
    BEFORE DELETE ON agent_exploratory_plans
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

DROP TRIGGER IF EXISTS trg_agent_exploratory_run_update ON agent_exploratory_runs;
CREATE TRIGGER trg_agent_exploratory_run_update
    BEFORE UPDATE ON agent_exploratory_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();
DROP TRIGGER IF EXISTS trg_agent_exploratory_run_delete ON agent_exploratory_runs;
CREATE TRIGGER trg_agent_exploratory_run_delete
    BEFORE DELETE ON agent_exploratory_runs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

DROP TRIGGER IF EXISTS trg_agent_exploratory_findings_update ON agent_exploratory_findings;
CREATE TRIGGER trg_agent_exploratory_findings_update
    BEFORE UPDATE ON agent_exploratory_findings
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();
DROP TRIGGER IF EXISTS trg_agent_exploratory_findings_delete ON agent_exploratory_findings;
CREATE TRIGGER trg_agent_exploratory_findings_delete
    BEFORE DELETE ON agent_exploratory_findings
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

DROP TRIGGER IF EXISTS trg_agent_exploratory_review_update ON agent_exploratory_human_reviews;
CREATE TRIGGER trg_agent_exploratory_review_update
    BEFORE UPDATE ON agent_exploratory_human_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();
DROP TRIGGER IF EXISTS trg_agent_exploratory_review_delete ON agent_exploratory_human_reviews;
CREATE TRIGGER trg_agent_exploratory_review_delete
    BEFORE DELETE ON agent_exploratory_human_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

COMMENT ON TABLE agent_exploratory_plans IS
    'Неизменяемый план J4 с точными источниками, действиями, данными, временем и версией политики.';
COMMENT ON TABLE agent_exploratory_runs IS
    'Неизменяемая цепочка действий J4 с проверенными квитанциями изолированного браузера и очищенных материалов.';
COMMENT ON TABLE agent_exploratory_findings IS
    'Находки J4, связанные только с безопасными материалами и воспроизводимыми действиями.';
COMMENT ON TABLE agent_exploratory_human_reviews IS
    'Серверно подтверждённое решение человека по каждой находке J4.';
