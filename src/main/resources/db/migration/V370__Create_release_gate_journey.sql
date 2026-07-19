CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_release_evidence_snapshots
(
    snapshot_id          UUID PRIMARY KEY,
    workspace_id         UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    task_board_id        UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    task_id              UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id            VARCHAR(120)             NOT NULL,
    project_id           UUID                     NOT NULL,
    release_id           VARCHAR(160)             NOT NULL,
    release_version      VARCHAR(120)             NOT NULL,
    candidate_id         VARCHAR(160)             NOT NULL,
    environment          VARCHAR(80)              NOT NULL,
    source_revision      VARCHAR(64)              NOT NULL,
    policy_version       VARCHAR(80)              NOT NULL,
    as_of                TIMESTAMP WITH TIME ZONE NOT NULL,
    issue_count          INTEGER                  NOT NULL,
    contradiction_count  INTEGER                  NOT NULL,
    idempotency_key      VARCHAR(220)             NOT NULL,
    snapshot_hash        CHAR(64)                 NOT NULL UNIQUE,
    document_hash        CHAR(64)                 NOT NULL,
    snapshot_json        TEXT                     NOT NULL,
    recorded_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_snapshot_replay UNIQUE (workspace_id, idempotency_key),
    CONSTRAINT chk_agent_release_snapshot_counts CHECK (
        issue_count BETWEEN 0 AND 4096 AND contradiction_count BETWEEN 0 AND 2048
    ),
    CONSTRAINT chk_agent_release_snapshot_revision CHECK (
        source_revision ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
    ),
    CONSTRAINT chk_agent_release_snapshot_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$' AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_snapshot_document_hash CHECK (
        document_hash = encode(digest(convert_to(snapshot_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_release_snapshot_binding CHECK (
        snapshot_json::JSONB ->> 'snapshotId' = snapshot_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,taskBoardId}' = task_board_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,taskId}' = task_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,tenantId}' = tenant_id
        AND snapshot_json::JSONB #>> '{scope,projectId}' = project_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,releaseId}' = release_id
        AND snapshot_json::JSONB #>> '{scope,releaseVersion}' = release_version
        AND snapshot_json::JSONB #>> '{scope,candidateId}' = candidate_id
        AND snapshot_json::JSONB #>> '{scope,environment}' = environment
        AND snapshot_json::JSONB #>> '{scope,sourceRevision}' = source_revision
        AND snapshot_json::JSONB ->> 'policyVersion' = policy_version
        AND snapshot_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND snapshot_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'issues') = issue_count
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'contradictions') = contradiction_count
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'reads') = 6
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_release_snapshot_scope_time
    ON agent_release_evidence_snapshots(workspace_id, release_id, as_of DESC);

CREATE TABLE IF NOT EXISTS agent_release_gate_decisions
(
    decision_id             UUID PRIMARY KEY,
    snapshot_id             UUID                     NOT NULL UNIQUE
        REFERENCES agent_release_evidence_snapshots(snapshot_id) ON DELETE RESTRICT,
    workspace_id            UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key         VARCHAR(220)             NOT NULL,
    policy_version          VARCHAR(80)              NOT NULL,
    outcome                 VARCHAR(32)              NOT NULL,
    blocking_signal_count   INTEGER                  NOT NULL,
    waivable_signal_count   INTEGER                  NOT NULL,
    snapshot_hash           CHAR(64)                 NOT NULL,
    decision_hash           CHAR(64)                 NOT NULL UNIQUE,
    document_hash           CHAR(64)                 NOT NULL,
    decision_json           TEXT                     NOT NULL,
    decided_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_decision_replay UNIQUE (snapshot_id, idempotency_key),
    CONSTRAINT chk_agent_release_decision_outcome CHECK (
        outcome IN ('GO', 'NO_GO', 'CONDITIONAL', 'NOT_EVALUATED')
    ),
    CONSTRAINT chk_agent_release_decision_counts CHECK (
        blocking_signal_count BETWEEN 0 AND 2048
        AND waivable_signal_count BETWEEN 0 AND blocking_signal_count
    ),
    CONSTRAINT chk_agent_release_decision_hashes CHECK (
        snapshot_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_decision_document_hash CHECK (
        document_hash = encode(digest(convert_to(decision_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_release_decision_binding CHECK (
        decision_json::JSONB ->> 'decisionId' = decision_id::TEXT
        AND decision_json::JSONB ->> 'snapshotId' = snapshot_id::TEXT
        AND decision_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND decision_json::JSONB ->> 'policyVersion' = policy_version
        AND decision_json::JSONB ->> 'outcome' = outcome
        AND decision_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND decision_json::JSONB ->> 'decisionHash' = decision_hash
        AND decision_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(decision_json::JSONB -> 'blockingSignalIds') = blocking_signal_count
        AND JSONB_ARRAY_LENGTH(decision_json::JSONB -> 'waivableBlockingSignalIds') = waivable_signal_count
        AND JSONB_ARRAY_LENGTH(decision_json::JSONB -> 'reasons') > 0
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_release_decision_scope_time
    ON agent_release_gate_decisions(workspace_id, outcome, decided_at DESC);

CREATE TABLE IF NOT EXISTS agent_release_gate_reviews
(
    review_id           UUID PRIMARY KEY,
    decision_id         UUID                     NOT NULL
        REFERENCES agent_release_gate_decisions(decision_id) ON DELETE RESTRICT,
    workspace_id        UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key     VARCHAR(220)             NOT NULL,
    reviewed_outcome    VARCHAR(32)              NOT NULL,
    disposition         VARCHAR(32)              NOT NULL,
    reviewer_subject    VARCHAR(160)             NOT NULL,
    authority_role      VARCHAR(32)              NOT NULL,
    server_receipt_id   VARCHAR(200)             NOT NULL UNIQUE,
    decision_hash       CHAR(64)                 NOT NULL,
    snapshot_hash       CHAR(64)                 NOT NULL,
    review_hash         CHAR(64)                 NOT NULL UNIQUE,
    document_hash       CHAR(64)                 NOT NULL,
    review_json         TEXT                     NOT NULL,
    reviewed_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    verified_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_review_replay UNIQUE (decision_id, idempotency_key),
    CONSTRAINT chk_agent_release_review_disposition CHECK (
        disposition IN ('ACKNOWLEDGED', 'REJECTED') AND authority_role = 'QA_LEAD'
    ),
    CONSTRAINT chk_agent_release_review_time CHECK (verified_at >= reviewed_at),
    CONSTRAINT chk_agent_release_review_hashes CHECK (
        decision_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_review_document_hash CHECK (
        document_hash = encode(digest(convert_to(review_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_release_review_binding CHECK (
        review_json::JSONB #>> '{claim,reviewId}' = review_id::TEXT
        AND review_json::JSONB #>> '{claim,decisionId}' = decision_id::TEXT
        AND review_json::JSONB #>> '{claim,scope,workspaceId}' = workspace_id::TEXT
        AND review_json::JSONB #>> '{claim,reviewedOutcome}' = reviewed_outcome
        AND review_json::JSONB #>> '{claim,disposition}' = disposition
        AND review_json::JSONB #>> '{claim,reviewerSubject}' = reviewer_subject
        AND review_json::JSONB #>> '{claim,authorityRole}' = authority_role
        AND review_json::JSONB #>> '{claim,serverReceiptId}' = server_receipt_id
        AND review_json::JSONB #>> '{claim,decisionHash}' = decision_hash
        AND review_json::JSONB #>> '{claim,snapshotHash}' = snapshot_hash
        AND review_json::JSONB ->> 'reviewHash' = review_hash
        AND review_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_release_review_decision_time
    ON agent_release_gate_reviews(decision_id, verified_at DESC);

CREATE TABLE IF NOT EXISTS agent_release_gate_exceptions
(
    exception_id         UUID PRIMARY KEY,
    decision_id          UUID                     NOT NULL
        REFERENCES agent_release_gate_decisions(decision_id) ON DELETE RESTRICT,
    snapshot_id          UUID                     NOT NULL
        REFERENCES agent_release_evidence_snapshots(snapshot_id) ON DELETE RESTRICT,
    workspace_id         UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    idempotency_key      VARCHAR(220)             NOT NULL,
    original_outcome     VARCHAR(32)              NOT NULL,
    disposition          VARCHAR(40)              NOT NULL,
    exception_type       VARCHAR(48)              NOT NULL,
    blocking_signal_count INTEGER                 NOT NULL,
    signature_count      INTEGER                  NOT NULL,
    decision_hash        CHAR(64)                 NOT NULL,
    snapshot_hash        CHAR(64)                 NOT NULL,
    payload_hash         CHAR(64)                 NOT NULL UNIQUE,
    verification_hash    CHAR(64)                 NOT NULL UNIQUE,
    document_hash        CHAR(64)                 NOT NULL,
    exception_json       TEXT                     NOT NULL,
    valid_from           TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    verified_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_release_exception_replay UNIQUE (decision_id, idempotency_key),
    CONSTRAINT chk_agent_release_exception_shape CHECK (
        original_outcome = 'NO_GO'
        AND disposition = 'CONDITIONALLY_AUTHORIZED'
        AND exception_type = 'TEMPORARY_RISK_ACCEPTANCE'
        AND blocking_signal_count > 0
        AND signature_count = 2
    ),
    CONSTRAINT chk_agent_release_exception_time CHECK (
        expires_at > valid_from
        AND expires_at <= valid_from + INTERVAL '72 hours'
        AND verified_at >= valid_from
        AND verified_at < expires_at
    ),
    CONSTRAINT chk_agent_release_exception_hashes CHECK (
        decision_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND payload_hash ~ '^[0-9a-f]{64}$'
        AND verification_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_release_exception_document_hash CHECK (
        document_hash = encode(digest(convert_to(exception_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_release_exception_binding CHECK (
        exception_json::JSONB #>> '{claim,request,exceptionId}' = exception_id::TEXT
        AND exception_json::JSONB #>> '{claim,request,decisionId}' = decision_id::TEXT
        AND exception_json::JSONB #>> '{claim,request,snapshotId}' = snapshot_id::TEXT
        AND exception_json::JSONB #>> '{claim,request,scope,workspaceId}' = workspace_id::TEXT
        AND exception_json::JSONB #>> '{claim,request,originalOutcome}' = original_outcome
        AND exception_json::JSONB #>> '{claim,request,type}' = exception_type
        AND exception_json::JSONB ->> 'disposition' = disposition
        AND exception_json::JSONB #>> '{claim,request,decisionHash}' = decision_hash
        AND exception_json::JSONB #>> '{claim,request,snapshotHash}' = snapshot_hash
        AND exception_json::JSONB #>> '{claim,request,payloadHash}' = payload_hash
        AND exception_json::JSONB ->> 'verificationHash' = verification_hash
        AND exception_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(exception_json::JSONB #> '{claim,request,targetedSignalIds}')
            = blocking_signal_count
        AND JSONB_ARRAY_LENGTH(exception_json::JSONB #> '{claim,signatures}') = signature_count
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_release_exception_decision_time
    ON agent_release_gate_exceptions(decision_id, expires_at DESC);

CREATE OR REPLACE FUNCTION append_agent_release_gate_assessment(
    p_snapshot_id UUID,
    p_decision_id UUID,
    p_workspace_id UUID,
    p_task_board_id UUID,
    p_task_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_release_id VARCHAR,
    p_release_version VARCHAR,
    p_candidate_id VARCHAR,
    p_environment VARCHAR,
    p_source_revision VARCHAR,
    p_policy_version VARCHAR,
    p_as_of TIMESTAMP WITH TIME ZONE,
    p_issue_count INTEGER,
    p_contradiction_count INTEGER,
    p_snapshot_key VARCHAR,
    p_snapshot_hash CHAR(64),
    p_snapshot_document_hash CHAR(64),
    p_snapshot_json TEXT,
    p_decision_key VARCHAR,
    p_outcome VARCHAR,
    p_blocking_count INTEGER,
    p_waivable_count INTEGER,
    p_decision_hash CHAR(64),
    p_decision_document_hash CHAR(64),
    p_decision_json TEXT,
    p_decided_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_snapshot_hash CHAR(64), stored_decision_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing_snapshot agent_release_evidence_snapshots%ROWTYPE;
    existing_decision agent_release_gate_decisions%ROWTYPE;
    workspace agent_task_workspaces%ROWTYPE;
    exact_snapshot_key TEXT;
    exact_decision_key TEXT;
    read_source_count INTEGER;
    required_kind_count INTEGER;
    dimension_count INTEGER;
    contradiction_detected BOOLEAN;
    invalid_go_evidence BOOLEAN;
    invalid_waivable BOOLEAN;
BEGIN
    IF p_snapshot_id IS NULL OR p_decision_id IS NULL OR p_workspace_id IS NULL
       OR p_task_board_id IS NULL OR p_task_id IS NULL OR p_project_id IS NULL
       OR p_snapshot_json IS NULL OR p_decision_json IS NULL
       OR encode(digest(convert_to(p_snapshot_json, 'UTF8'), 'sha256'), 'hex') <> p_snapshot_document_hash
       OR encode(digest(convert_to(p_decision_json, 'UTF8'), 'sha256'), 'hex') <> p_decision_document_hash THEN
        RAISE EXCEPTION 'Release assessment command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_workspace_id::TEXT || ':' || BTRIM(p_snapshot_key), 370));
    SELECT item.* INTO existing_snapshot FROM agent_release_evidence_snapshots item
    WHERE item.workspace_id = p_workspace_id AND item.idempotency_key = BTRIM(p_snapshot_key)
    FOR SHARE;
    IF existing_snapshot.snapshot_id IS NOT NULL THEN
        SELECT item.* INTO existing_decision FROM agent_release_gate_decisions item
        WHERE item.snapshot_id = existing_snapshot.snapshot_id FOR SHARE;
        IF existing_snapshot.snapshot_id <> p_snapshot_id
           OR existing_snapshot.snapshot_hash <> p_snapshot_hash
           OR existing_snapshot.document_hash <> p_snapshot_document_hash
           OR existing_decision.decision_id <> p_decision_id
           OR existing_decision.decision_hash <> p_decision_hash
           OR existing_decision.document_hash <> p_decision_document_hash THEN
            RAISE EXCEPTION 'Release assessment idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing_snapshot.snapshot_hash, existing_decision.decision_hash, FALSE;
        RETURN;
    END IF;

    SELECT item.* INTO workspace FROM agent_task_workspaces item
    WHERE item.id = p_workspace_id FOR SHARE;
    IF workspace.id IS NULL
       OR workspace.status NOT IN (
           'READY', 'RUNNING', 'CHECKING', 'DEFECT_FOUND', 'READY_FOR_REVIEW', 'MERGE_BLOCKED'
       )
       OR workspace.task_board_id IS DISTINCT FROM p_task_board_id
       OR workspace.task_id IS DISTINCT FROM p_task_id
       OR NOT EXISTS (
           SELECT 1 FROM agent_runtime_tasks task
           WHERE task.id = p_task_id AND task.board_id = p_task_board_id
       ) THEN
        RAISE EXCEPTION 'Release assessment workspace scope is not evaluable' USING ERRCODE = '23514';
    END IF;
    exact_snapshot_key := 'j7-snapshot:' || p_workspace_id || ':' || BTRIM(p_release_id)
        || ':' || p_snapshot_id || ':' || SUBSTRING(p_snapshot_hash, 1, 16);
    exact_decision_key := 'j7-decision:' || p_workspace_id || ':' || p_snapshot_id
        || ':' || p_decision_id || ':' || SUBSTRING(p_snapshot_hash, 1, 16);
    IF BTRIM(p_snapshot_key) <> exact_snapshot_key OR BTRIM(p_decision_key) <> exact_decision_key THEN
        RAISE EXCEPTION 'Release assessment idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    SELECT COUNT(DISTINCT read ->> 'source') INTO read_source_count
    FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
    WHERE read ->> 'source' IN (
        'J1_REQUIREMENTS', 'J2_REGRESSION', 'J3_DEFECT_RETEST',
        'J4_EXPLORATORY_UI', 'J5_SECURITY', 'J6_TEST_DATA'
    );
    IF read_source_count <> 6 THEN
        RAISE EXCEPTION 'Release snapshot must contain each J1-J6 source exactly once'
            USING ERRCODE = '23514';
    END IF;

    SELECT EXISTS (
        SELECT 1 FROM JSONB_ARRAY_ELEMENTS(p_decision_json::JSONB -> 'waivableBlockingSignalIds') item
        WHERE NOT (p_decision_json::JSONB -> 'blockingSignalIds' ? (item #>> '{}'))
    ) INTO invalid_waivable;
    IF invalid_waivable THEN
        RAISE EXCEPTION 'Waivable release signals must be blocking' USING ERRCODE = '23514';
    END IF;

    IF p_outcome = 'GO' THEN
        SELECT COUNT(DISTINCT artifact ->> 'kind') INTO required_kind_count
        FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
        CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact;
        SELECT COUNT(DISTINCT dimension ->> 'dimension') INTO dimension_count
        FROM JSONB_ARRAY_ELEMENTS(p_decision_json::JSONB -> 'dimensions') dimension;
        SELECT EXISTS (
            SELECT 1 FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
            WHERE read ->> 'status' <> 'PRESENT'
        ) OR EXISTS (
            SELECT 1
            FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
            WHERE artifact ->> 'integrity' <> 'VERIFIED'
               OR artifact ->> 'evaluation' IN ('UNKNOWN', 'FAILED', 'WARNING')
               OR CASE
                    WHEN artifact ->> 'validUntil'
                        ~ '^-?[0-9]+([.][0-9]+)?([eE][+-]?[0-9]+)?$'
                    THEN (artifact ->> 'validUntil')::NUMERIC <= EXTRACT(EPOCH FROM p_as_of)
                    ELSE (artifact ->> 'validUntil')::TIMESTAMP WITH TIME ZONE <= p_as_of
                  END
        ) OR EXISTS (
            SELECT 1
            FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(artifact -> 'signals') signal
            WHERE signal ->> 'state' <> 'PASS'
               OR COALESCE((signal ->> 'denominator')::BIGINT, 0) <= 0
        ) INTO invalid_go_evidence;
        WITH facts AS (
            SELECT signal ->> 'factKey' AS fact_key,
                   COUNT(DISTINCT signal ->> 'observedValueHash') AS values_count
            FROM JSONB_ARRAY_ELEMENTS(p_snapshot_json::JSONB -> 'reads') read
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(read #> '{bundle,artifacts}') artifact
            CROSS JOIN LATERAL JSONB_ARRAY_ELEMENTS(artifact -> 'signals') signal
            GROUP BY signal ->> 'factKey'
        )
        SELECT EXISTS (SELECT 1 FROM facts WHERE values_count > 1) INTO contradiction_detected;
        IF p_issue_count <> 0 OR p_contradiction_count <> 0 OR p_blocking_count <> 0
           OR p_waivable_count <> 0 OR required_kind_count <> 12 OR dimension_count <> 8
           OR invalid_go_evidence OR contradiction_detected
           OR NOT (p_decision_json::JSONB -> 'reasons' @>
               '[{"code":"ALL_GATES_PASSED"}]'::JSONB) THEN
            RAISE EXCEPTION 'GO requires complete current consistent passing evidence'
                USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'NO_GO' THEN
        IF p_blocking_count <= 0 OR NOT (p_decision_json::JSONB -> 'reasons' @>
            '[{"code":"BLOCKING_FAILURE"}]'::JSONB) THEN
            RAISE EXCEPTION 'NO_GO requires a known blocking signal' USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'NOT_EVALUATED' THEN
        IF (p_issue_count = 0 AND p_contradiction_count = 0) OR p_blocking_count <> 0 THEN
            RAISE EXCEPTION 'NOT_EVALUATED requires an unknown or contradictory fact without known blocker'
                USING ERRCODE = '23514';
        END IF;
    ELSIF p_outcome = 'CONDITIONAL' THEN
        IF p_issue_count <> 0 OR p_contradiction_count <> 0 OR p_blocking_count <> 0
           OR NOT (p_decision_json::JSONB -> 'reasons' @>
               '[{"code":"NON_BLOCKING_CONCERN"}]'::JSONB) THEN
            RAISE EXCEPTION 'CONDITIONAL permits only known non-blocking concerns'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        RAISE EXCEPTION 'Unknown release outcome' USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_release_evidence_snapshots(
        snapshot_id, workspace_id, task_board_id, task_id, tenant_id, project_id,
        release_id, release_version, candidate_id, environment, source_revision,
        policy_version, as_of, issue_count, contradiction_count,
        idempotency_key, snapshot_hash, document_hash, snapshot_json
    ) VALUES (
        p_snapshot_id, p_workspace_id, p_task_board_id, p_task_id, BTRIM(p_tenant_id), p_project_id,
        BTRIM(p_release_id), BTRIM(p_release_version), BTRIM(p_candidate_id), BTRIM(p_environment),
        BTRIM(p_source_revision), BTRIM(p_policy_version), p_as_of, p_issue_count,
        p_contradiction_count, BTRIM(p_snapshot_key), p_snapshot_hash,
        p_snapshot_document_hash, p_snapshot_json
    );
    INSERT INTO agent_release_gate_decisions(
        decision_id, snapshot_id, workspace_id, idempotency_key, policy_version, outcome,
        blocking_signal_count, waivable_signal_count, snapshot_hash,
        decision_hash, document_hash, decision_json, decided_at
    ) VALUES (
        p_decision_id, p_snapshot_id, p_workspace_id, BTRIM(p_decision_key),
        BTRIM(p_policy_version), p_outcome, p_blocking_count, p_waivable_count,
        p_snapshot_hash, p_decision_hash, p_decision_document_hash, p_decision_json, p_decided_at
    );
    RETURN QUERY SELECT p_snapshot_hash, p_decision_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_release_gate_review(
    p_review_id UUID,
    p_decision_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_reviewed_outcome VARCHAR,
    p_disposition VARCHAR,
    p_reviewer_subject VARCHAR,
    p_authority_role VARCHAR,
    p_server_receipt_id VARCHAR,
    p_decision_hash CHAR(64),
    p_snapshot_hash CHAR(64),
    p_review_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_reviewed_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_release_gate_reviews%ROWTYPE;
    decision agent_release_gate_decisions%ROWTYPE;
    exact_key TEXT;
BEGIN
    IF p_review_id IS NULL OR p_decision_id IS NULL OR p_workspace_id IS NULL
       OR p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Release review command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_decision_id::TEXT || ':' || BTRIM(p_idempotency_key), 370));
    SELECT item.* INTO existing FROM agent_release_gate_reviews item
    WHERE item.decision_id = p_decision_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.review_id IS NOT NULL THEN
        IF existing.review_id <> p_review_id OR existing.review_hash <> p_review_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Release review idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.review_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO decision FROM agent_release_gate_decisions item
    WHERE item.decision_id = p_decision_id FOR SHARE;
    IF decision.decision_id IS NULL OR decision.workspace_id <> p_workspace_id
       OR decision.outcome <> p_reviewed_outcome OR decision.decision_hash <> p_decision_hash
       OR decision.snapshot_hash <> p_snapshot_hash OR p_authority_role <> 'QA_LEAD' THEN
        RAISE EXCEPTION 'Release review cannot alter the base decision' USING ERRCODE = '23514';
    END IF;
    exact_key := 'j7-review:' || p_workspace_id || ':' || p_decision_id || ':' || p_review_id
        || ':' || SUBSTRING(p_decision_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Release review idempotency key is not exact' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_release_gate_reviews(
        review_id, decision_id, workspace_id, idempotency_key, reviewed_outcome, disposition,
        reviewer_subject, authority_role, server_receipt_id, decision_hash, snapshot_hash,
        review_hash, document_hash, review_json, reviewed_at, verified_at
    ) VALUES (
        p_review_id, p_decision_id, p_workspace_id, BTRIM(p_idempotency_key), p_reviewed_outcome,
        p_disposition, BTRIM(p_reviewer_subject), p_authority_role, BTRIM(p_server_receipt_id),
        p_decision_hash, p_snapshot_hash, p_review_hash, p_document_hash, p_document_json,
        p_reviewed_at, p_verified_at
    );
    RETURN QUERY SELECT p_review_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_release_gate_exception(
    p_exception_id UUID,
    p_decision_id UUID,
    p_snapshot_id UUID,
    p_workspace_id UUID,
    p_idempotency_key VARCHAR,
    p_original_outcome VARCHAR,
    p_disposition VARCHAR,
    p_exception_type VARCHAR,
    p_blocking_count INTEGER,
    p_signature_count INTEGER,
    p_decision_hash CHAR(64),
    p_snapshot_hash CHAR(64),
    p_payload_hash CHAR(64),
    p_verification_hash CHAR(64),
    p_document_hash CHAR(64),
    p_document_json TEXT,
    p_valid_from TIMESTAMP WITH TIME ZONE,
    p_expires_at TIMESTAMP WITH TIME ZONE,
    p_verified_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_release_gate_exceptions%ROWTYPE;
    decision agent_release_gate_decisions%ROWTYPE;
    snapshot agent_release_evidence_snapshots%ROWTYPE;
    exact_key TEXT;
    target_mismatch BOOLEAN;
    signature_mismatch BOOLEAN;
    forbidden_reason BOOLEAN;
BEGIN
    IF p_exception_id IS NULL OR p_decision_id IS NULL OR p_snapshot_id IS NULL
       OR p_workspace_id IS NULL OR p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Release exception command is incomplete or corrupt' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_decision_id::TEXT || ':' || BTRIM(p_idempotency_key), 370));
    SELECT item.* INTO existing FROM agent_release_gate_exceptions item
    WHERE item.decision_id = p_decision_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.exception_id IS NOT NULL THEN
        IF existing.exception_id <> p_exception_id
           OR existing.verification_hash <> p_verification_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Release exception idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.verification_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO decision FROM agent_release_gate_decisions item
    WHERE item.decision_id = p_decision_id FOR SHARE;
    SELECT item.* INTO snapshot FROM agent_release_evidence_snapshots item
    WHERE item.snapshot_id = p_snapshot_id FOR SHARE;
    IF decision.decision_id IS NULL OR snapshot.snapshot_id IS NULL
       OR decision.snapshot_id <> p_snapshot_id OR decision.workspace_id <> p_workspace_id
       OR decision.outcome <> 'NO_GO' OR p_original_outcome <> decision.outcome
       OR decision.decision_hash <> p_decision_hash OR decision.snapshot_hash <> p_snapshot_hash
       OR snapshot.snapshot_hash <> p_snapshot_hash
       OR snapshot.issue_count <> 0 OR snapshot.contradiction_count <> 0 THEN
        RAISE EXCEPTION 'Release exception cannot hide uncertainty or alter the base decision'
            USING ERRCODE = '23514';
    END IF;
    exact_key := 'j7-exception:' || p_workspace_id || ':' || p_decision_id || ':' || p_exception_id
        || ':' || SUBSTRING(p_decision_hash, 1, 16);
    IF BTRIM(p_idempotency_key) <> exact_key THEN
        RAISE EXCEPTION 'Release exception idempotency key is not exact' USING ERRCODE = '23514';
    END IF;

    SELECT EXISTS (
        (SELECT value #>> '{}' FROM JSONB_ARRAY_ELEMENTS(
            p_document_json::JSONB #> '{claim,request,targetedSignalIds}') value
         EXCEPT
         SELECT value #>> '{}' FROM JSONB_ARRAY_ELEMENTS(
            decision.decision_json::JSONB -> 'blockingSignalIds') value)
        UNION ALL
        (SELECT value #>> '{}' FROM JSONB_ARRAY_ELEMENTS(
            decision.decision_json::JSONB -> 'blockingSignalIds') value
         EXCEPT
         SELECT value #>> '{}' FROM JSONB_ARRAY_ELEMENTS(
            p_document_json::JSONB #> '{claim,request,targetedSignalIds}') value)
    ) OR EXISTS (
        SELECT value #>> '{}' FROM JSONB_ARRAY_ELEMENTS(
            decision.decision_json::JSONB -> 'blockingSignalIds') value
        WHERE NOT (decision.decision_json::JSONB -> 'waivableBlockingSignalIds' ? (value #>> '{}'))
    ) INTO target_mismatch;
    SELECT COUNT(DISTINCT signature ->> 'role') <> 2
        OR BOOL_OR(signature ->> 'payloadHash' <> p_payload_hash)
        OR NOT BOOL_AND(signature ->> 'role' IN ('QA_LEAD', 'RISK_OWNER'))
    INTO signature_mismatch
    FROM JSONB_ARRAY_ELEMENTS(p_document_json::JSONB #> '{claim,signatures}') signature;
    SELECT EXISTS (
        SELECT 1 FROM JSONB_ARRAY_ELEMENTS(decision.decision_json::JSONB -> 'reasons') reason
        WHERE reason ->> 'code' IN (
            'POLICY_UNKNOWN', 'SOURCE_MISSING', 'SOURCE_UNAVAILABLE', 'SOURCE_BINDING_MISMATCH',
            'BUNDLE_HASH_INVALID', 'VERSION_HASH_INVALID', 'EVIDENCE_INTEGRITY_UNKNOWN',
            'EVIDENCE_INTEGRITY_INVALID', 'EVIDENCE_STALE', 'EVIDENCE_FROM_FUTURE',
            'REQUIRED_ARTIFACT_MISSING', 'REQUIRED_DIMENSION_MISSING', 'SIGNAL_UNKNOWN',
            'DENOMINATOR_MISSING', 'CONTRADICTION'
        )
    ) INTO forbidden_reason;
    IF target_mismatch OR signature_mismatch OR forbidden_reason
       OR p_blocking_count <> decision.blocking_signal_count
       OR p_signature_count <> 2
       OR p_expires_at > p_valid_from + INTERVAL '72 hours'
       OR p_verified_at < p_valid_from OR p_verified_at >= p_expires_at THEN
        RAISE EXCEPTION 'Release exception is incomplete, unsigned, overbroad or not reproducible'
            USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_release_gate_exceptions(
        exception_id, decision_id, snapshot_id, workspace_id, idempotency_key,
        original_outcome, disposition, exception_type, blocking_signal_count, signature_count,
        decision_hash, snapshot_hash, payload_hash, verification_hash, document_hash,
        exception_json, valid_from, expires_at, verified_at
    ) VALUES (
        p_exception_id, p_decision_id, p_snapshot_id, p_workspace_id, BTRIM(p_idempotency_key),
        p_original_outcome, p_disposition, p_exception_type, p_blocking_count, p_signature_count,
        p_decision_hash, p_snapshot_hash, p_payload_hash, p_verification_hash, p_document_hash,
        p_document_json, p_valid_from, p_expires_at, p_verified_at
    );
    RETURN QUERY SELECT p_verification_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_release_gate_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_release_snapshot_update ON agent_release_evidence_snapshots;
CREATE TRIGGER trg_agent_release_snapshot_update
    BEFORE UPDATE ON agent_release_evidence_snapshots
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
DROP TRIGGER IF EXISTS trg_agent_release_snapshot_delete ON agent_release_evidence_snapshots;
CREATE TRIGGER trg_agent_release_snapshot_delete
    BEFORE DELETE ON agent_release_evidence_snapshots
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();

DROP TRIGGER IF EXISTS trg_agent_release_decision_update ON agent_release_gate_decisions;
CREATE TRIGGER trg_agent_release_decision_update
    BEFORE UPDATE ON agent_release_gate_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
DROP TRIGGER IF EXISTS trg_agent_release_decision_delete ON agent_release_gate_decisions;
CREATE TRIGGER trg_agent_release_decision_delete
    BEFORE DELETE ON agent_release_gate_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();

DROP TRIGGER IF EXISTS trg_agent_release_review_update ON agent_release_gate_reviews;
CREATE TRIGGER trg_agent_release_review_update
    BEFORE UPDATE ON agent_release_gate_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
DROP TRIGGER IF EXISTS trg_agent_release_review_delete ON agent_release_gate_reviews;
CREATE TRIGGER trg_agent_release_review_delete
    BEFORE DELETE ON agent_release_gate_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();

DROP TRIGGER IF EXISTS trg_agent_release_exception_update ON agent_release_gate_exceptions;
CREATE TRIGGER trg_agent_release_exception_update
    BEFORE UPDATE ON agent_release_gate_exceptions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();
DROP TRIGGER IF EXISTS trg_agent_release_exception_delete ON agent_release_gate_exceptions;
CREATE TRIGGER trg_agent_release_exception_delete
    BEFORE DELETE ON agent_release_gate_exceptions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_release_gate_mutation();

COMMENT ON TABLE agent_release_evidence_snapshots IS
    'Неизменяемый воспроизводимый снимок версий и хешей доказательств J1-J6 для J7.';
COMMENT ON TABLE agent_release_gate_decisions IS
    'Исходное детерминированное решение GO, NO_GO, CONDITIONAL или NOT_EVALUATED; не переписывается обзорами и исключениями.';
COMMENT ON TABLE agent_release_gate_reviews IS
    'Серверно подтверждённый обзор QA lead, связанный с исходным результатом без его изменения.';
COMMENT ON TABLE agent_release_gate_exceptions IS
    'Отдельное ограниченное временное разрешение с двумя подписями и сохранённым original_outcome=NO_GO.';
