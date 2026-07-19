CREATE TABLE IF NOT EXISTS agent_j4_local_browser_receipts
(
    receipt_id UUID PRIMARY KEY,
    operation VARCHAR(16) NOT NULL,
    workspace_id UUID NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    journey_id UUID NOT NULL,
    run_id UUID NOT NULL,
    session_id UUID NOT NULL,
    idempotency_key VARCHAR(240) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    request_json TEXT NOT NULL,
    claim_hash CHAR(64) NOT NULL,
    claim_json TEXT NOT NULL,
    document_hash CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_j4_local_browser_receipt_idempotency
        UNIQUE (operation, workspace_id, idempotency_key),
    CONSTRAINT uq_j4_local_browser_request UNIQUE (operation, request_hash),
    CONSTRAINT chk_j4_local_browser_operation CHECK (
        operation IN ('OPEN', 'ACTION', 'CLOSE')
    ),
    CONSTRAINT chk_j4_local_browser_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$'
        AND claim_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_j4_local_browser_document_size CHECK (
        octet_length(request_json) BETWEEN 2 AND 4194304
        AND octet_length(claim_json) BETWEEN 2 AND 4194304
    ),
    CONSTRAINT chk_j4_local_browser_document_hash CHECK (
        document_hash = encode(digest(
            convert_to(request_json || E'\n' || claim_json, 'UTF8'), 'sha256'
        ), 'hex')
    ),
    CONSTRAINT chk_j4_local_browser_document_binding CHECK ((
        jsonb_typeof(request_json::JSONB) = 'object'
        AND jsonb_typeof(claim_json::JSONB) = 'object'
        AND request_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND request_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND request_json::JSONB ->> 'runId' = run_id::TEXT
        AND request_json::JSONB ->> 'requestHash' = request_hash
        AND request_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND claim_json::JSONB ->> 'sessionId' = session_id::TEXT
        AND claim_json::JSONB ->> 'requestHash' = request_hash
        AND claim_json::JSONB ->> 'serverReceiptId' = receipt_id::TEXT
        AND claim_json::JSONB ->> 'serverReceiptHash' = claim_hash
    ) IS TRUE)
);

CREATE INDEX IF NOT EXISTS idx_j4_local_browser_run
    ON agent_j4_local_browser_receipts(workspace_id, journey_id, run_id, created_at);

CREATE OR REPLACE FUNCTION append_j4_local_browser_receipt(
    p_operation VARCHAR,
    p_receipt_id UUID,
    p_workspace_id UUID,
    p_journey_id UUID,
    p_run_id UUID,
    p_session_id UUID,
    p_idempotency_key VARCHAR,
    p_request_hash CHAR(64),
    p_request_json TEXT,
    p_claim_hash CHAR(64),
    p_claim_json TEXT,
    p_document_hash CHAR(64),
    p_created_at TIMESTAMPTZ
)
RETURNS TABLE(stored_receipt_id UUID, created_new BOOLEAN)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    existing agent_j4_local_browser_receipts%ROWTYPE;
BEGIN
    IF p_operation NOT IN ('OPEN', 'ACTION', 'CLOSE')
       OR p_receipt_id IS NULL OR p_workspace_id IS NULL OR p_journey_id IS NULL
       OR p_run_id IS NULL OR p_session_id IS NULL OR p_created_at IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR length(p_idempotency_key) > 240
       OR p_request_hash !~ '^[0-9a-f]{64}$'
       OR p_claim_hash !~ '^[0-9a-f]{64}$'
       OR p_document_hash !~ '^[0-9a-f]{64}$'
       OR p_request_json IS NULL OR p_claim_json IS NULL
       OR octet_length(p_request_json) NOT BETWEEN 2 AND 4194304
       OR octet_length(p_claim_json) NOT BETWEEN 2 AND 4194304
       OR encode(digest(
            convert_to(p_request_json || E'\n' || p_claim_json, 'UTF8'), 'sha256'
          ), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Invalid local J4 browser receipt command'
            USING ERRCODE = '22023';
    END IF;

    BEGIN
        IF jsonb_typeof(p_request_json::JSONB) <> 'object'
           OR jsonb_typeof(p_claim_json::JSONB) <> 'object'
           OR p_request_json::JSONB #>> '{scope,workspaceId}' <> p_workspace_id::TEXT
           OR p_request_json::JSONB ->> 'journeyId' <> p_journey_id::TEXT
           OR p_request_json::JSONB ->> 'runId' <> p_run_id::TEXT
           OR p_request_json::JSONB ->> 'requestHash' <> p_request_hash
           OR p_request_json::JSONB ->> 'idempotencyKey' <> BTRIM(p_idempotency_key)
           OR p_claim_json::JSONB ->> 'sessionId' <> p_session_id::TEXT
           OR p_claim_json::JSONB ->> 'requestHash' <> p_request_hash
           OR p_claim_json::JSONB ->> 'serverReceiptId' <> p_receipt_id::TEXT
           OR p_claim_json::JSONB ->> 'serverReceiptHash' <> p_claim_hash THEN
            RAISE EXCEPTION 'Local J4 browser receipt document coordinates mismatch'
                USING ERRCODE = '23514';
        END IF;
    EXCEPTION WHEN invalid_text_representation OR data_exception THEN
        RAISE EXCEPTION 'Local J4 browser receipt JSON is invalid'
            USING ERRCODE = '22023';
    END;

    IF NOT EXISTS (
        SELECT 1 FROM agent_task_workspaces workspace
        WHERE workspace.id = p_workspace_id
    ) THEN
        RAISE EXCEPTION 'Local J4 workspace is missing' USING ERRCODE = '23503';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_operation || ':' || p_workspace_id::TEXT || ':' || BTRIM(p_idempotency_key), 391
    ));
    SELECT item.* INTO existing
    FROM agent_j4_local_browser_receipts item
    WHERE item.operation = p_operation
      AND item.workspace_id = p_workspace_id
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;

    IF existing.receipt_id IS NOT NULL THEN
        IF existing.receipt_id <> p_receipt_id
           OR existing.journey_id <> p_journey_id
           OR existing.run_id <> p_run_id
           OR existing.session_id <> p_session_id
           OR existing.request_hash <> p_request_hash
           OR existing.request_json <> p_request_json
           OR existing.claim_hash <> p_claim_hash
           OR existing.claim_json <> p_claim_json
           OR existing.document_hash <> p_document_hash
           OR existing.created_at <> p_created_at THEN
            RAISE EXCEPTION 'Local J4 browser receipt idempotency conflict'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_id, FALSE;
        RETURN;
    END IF;

    PERFORM set_config('app.j4_local_browser_receipt_insert_id', p_receipt_id::TEXT, TRUE);
    INSERT INTO agent_j4_local_browser_receipts(
        receipt_id, operation, workspace_id, journey_id, run_id, session_id,
        idempotency_key, request_hash, request_json, claim_hash, claim_json,
        document_hash, created_at
    ) VALUES (
        p_receipt_id, p_operation, p_workspace_id, p_journey_id, p_run_id,
        p_session_id, BTRIM(p_idempotency_key), p_request_hash, p_request_json,
        p_claim_hash, p_claim_json, p_document_hash, p_created_at
    );
    PERFORM set_config('app.j4_local_browser_receipt_insert_id', '', TRUE);
    RETURN QUERY SELECT p_receipt_id, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION guard_j4_local_browser_receipt_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    call_context TEXT;
    trusted_receipt_id TEXT;
BEGIN
    GET DIAGNOSTICS call_context = PG_CONTEXT;
    trusted_receipt_id := NULLIF(
        current_setting('app.j4_local_browser_receipt_insert_id', TRUE), ''
    );
    IF trusted_receipt_id IS DISTINCT FROM NEW.receipt_id::TEXT
       OR NOT EXISTS (
            SELECT 1 FROM regexp_split_to_table(call_context, E'\n') AS context_line
            WHERE context_line ~
                '^PL/pgSQL function (public[.])?append_j4_local_browser_receipt[(][^)]*[)] line [0-9]+ at SQL statement$'
       ) THEN
        RAISE EXCEPTION 'Local J4 browser receipts require the guarded append boundary'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_j4_local_browser_receipt_insert
    ON agent_j4_local_browser_receipts;
CREATE TRIGGER trg_j4_local_browser_receipt_insert
    BEFORE INSERT ON agent_j4_local_browser_receipts
    FOR EACH ROW EXECUTE FUNCTION guard_j4_local_browser_receipt_insert();

DROP TRIGGER IF EXISTS trg_j4_local_browser_receipt_update
    ON agent_j4_local_browser_receipts;
CREATE TRIGGER trg_j4_local_browser_receipt_update
    BEFORE UPDATE ON agent_j4_local_browser_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

DROP TRIGGER IF EXISTS trg_j4_local_browser_receipt_delete
    ON agent_j4_local_browser_receipts;
CREATE TRIGGER trg_j4_local_browser_receipt_delete
    BEFORE DELETE ON agent_j4_local_browser_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_agent_exploratory_mutation();

DROP TRIGGER IF EXISTS trg_j4_local_browser_receipt_truncate
    ON agent_j4_local_browser_receipts;
CREATE TRIGGER trg_j4_local_browser_receipt_truncate
    BEFORE TRUNCATE ON agent_j4_local_browser_receipts
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_exploratory_mutation();

REVOKE INSERT, UPDATE, DELETE, TRUNCATE
    ON agent_j4_local_browser_receipts FROM PUBLIC;
REVOKE ALL ON FUNCTION append_j4_local_browser_receipt(
    VARCHAR, UUID, UUID, UUID, UUID, UUID, VARCHAR, CHAR, TEXT,
    CHAR, TEXT, CHAR, TIMESTAMPTZ
) FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_j4_local_browser_receipt_insert() FROM PUBLIC;

COMMENT ON TABLE agent_j4_local_browser_receipts IS
    'Неизменяемые квитанции реально выполненных локальных операций Playwright J4; очищенные материалы хранятся отдельно.';
COMMENT ON FUNCTION append_j4_local_browser_receipt IS
    'Идемпотентно фиксирует точный запрос и утверждение локального браузера J4 до возврата вызывающей стороне.';
