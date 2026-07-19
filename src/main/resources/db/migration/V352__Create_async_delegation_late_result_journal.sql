-- Late background results are a separate append-only projection. They must never append to, reopen,
-- or otherwise mutate the canonical turn journal after its turn has become terminal.

ALTER TABLE agent_async_delegations
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_parent_turn;
ALTER TABLE agent_async_delegations
    ADD CONSTRAINT chk_agent_async_delegations_durable_parent_turn CHECK (
        delegation_key IS NULL OR parent_message_id = turn_id
    ) NOT VALID;

ALTER TABLE agent_async_delegation_reentry_outbox
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegation_reentry_parent_turn;
ALTER TABLE agent_async_delegation_reentry_outbox
    ADD CONSTRAINT chk_agent_async_delegation_reentry_parent_turn CHECK (
        parent_message_id = turn_id
    ) NOT VALID;

ALTER TABLE agent_async_delegations
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_parent_turn;
ALTER TABLE agent_async_delegation_reentry_outbox
    VALIDATE CONSTRAINT chk_agent_async_delegation_reentry_parent_turn;

CREATE TABLE IF NOT EXISTS agent_async_delegation_late_result_journal (
    journal_event_id UUID PRIMARY KEY,
    handle_id UUID NOT NULL UNIQUE,
    result_id UUID NOT NULL UNIQUE,
    message_id UUID NOT NULL UNIQUE,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    parent_message_id UUID NOT NULL,
    parent_run_id UUID NOT NULL,
    task_id UUID NOT NULL,
    parent_execution_id UUID NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    content TEXT NOT NULL,
    content_sha256 VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(content, 'sha256'), 'hex')
    ) STORED,
    result_fingerprint VARCHAR(64) NOT NULL,
    payload_json JSONB NOT NULL,
    payload_sha256 VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(payload_json::text, 'sha256'), 'hex')
    ) STORED,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_async_delegation_late_result_handle
        FOREIGN KEY (handle_id)
        REFERENCES agent_async_delegations(handle_id)
        ON DELETE RESTRICT
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT fk_agent_async_delegation_late_result_result
        FOREIGN KEY (result_id)
        REFERENCES agent_async_delegation_results(result_id)
        ON DELETE RESTRICT
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT fk_agent_async_delegation_late_result_message
        FOREIGN KEY (message_id)
        REFERENCES chat_messages(id)
        ON DELETE RESTRICT
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT chk_agent_async_delegation_late_result_parent_turn CHECK (
        parent_message_id = turn_id
    ),
    CONSTRAINT chk_agent_async_delegation_late_result_deterministic_ids CHECK (
        message_id = turn_journal_deterministic_uuid(
            'async-delegation-message-v1', handle_id
        )
        AND journal_event_id = turn_journal_deterministic_uuid(
            'async-delegation-journal-v1', handle_id
        )
    ),
    CONSTRAINT chk_agent_async_delegation_late_result_outcome CHECK (
        outcome IN ('SUCCEEDED', 'FAILED')
    ),
    CONSTRAINT chk_agent_async_delegation_late_result_content CHECK (
        BTRIM(content) <> ''
        AND octet_length(content) BETWEEN 1 AND 262144
        AND content_sha256 ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_async_delegation_late_result_payload CHECK (
        jsonb_typeof(payload_json) = 'object'
        AND payload_sha256 ~ '^[0-9a-f]{64}$'
        AND result_fingerprint ~ '^[0-9a-f]{64}$'
        AND (payload_json ->> 'schemaVersion') IS NOT DISTINCT FROM '1.0'
        AND (payload_json ->> 'eventType') IS NOT DISTINCT FROM
            'ASYNC_DELEGATION_LATE_RESULT'
        AND (payload_json ->> 'journalEventId') IS NOT DISTINCT FROM journal_event_id::TEXT
        AND (payload_json ->> 'handleId') IS NOT DISTINCT FROM handle_id::TEXT
        AND (payload_json ->> 'resultId') IS NOT DISTINCT FROM result_id::TEXT
        AND (payload_json ->> 'messageId') IS NOT DISTINCT FROM message_id::TEXT
        AND (payload_json ->> 'sessionId') IS NOT DISTINCT FROM session_id::TEXT
        AND (payload_json ->> 'branchId') IS NOT DISTINCT FROM branch_id::TEXT
        AND (payload_json ->> 'turnId') IS NOT DISTINCT FROM turn_id::TEXT
        AND (payload_json ->> 'parentMessageId') IS NOT DISTINCT FROM parent_message_id::TEXT
        AND (payload_json ->> 'parentRunId') IS NOT DISTINCT FROM parent_run_id::TEXT
        AND (payload_json ->> 'taskId') IS NOT DISTINCT FROM task_id::TEXT
        AND (payload_json ->> 'parentExecutionId') IS NOT DISTINCT FROM
            parent_execution_id::TEXT
        AND (payload_json ->> 'outcome') IS NOT DISTINCT FROM outcome
        AND (payload_json ->> 'resultFingerprint') IS NOT DISTINCT FROM result_fingerprint
        AND ((payload_json ->> 'occurredAt')::TIMESTAMPTZ) IS NOT DISTINCT FROM occurred_at
        AND jsonb_typeof(payload_json -> 'details') IS NOT DISTINCT FROM 'object'
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_async_delegation_late_result_turn
    ON agent_async_delegation_late_result_journal(
        session_id, branch_id, turn_id, occurred_at, journal_event_id
    );

-- The outbox must always carry the exact immutable coordinates of its durable handle. This trigger
-- deliberately validates both INSERT and UPDATE because delivery updates happen on every replica.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_reentry_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    stored_result_fingerprint VARCHAR(64);
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM agent_async_delegations delegation
         WHERE delegation.handle_id = NEW.handle_id
           AND delegation.delegation_key IS NOT NULL
           AND delegation.session_id = NEW.session_id
           AND delegation.branch_id = NEW.branch_id
           AND delegation.turn_id = NEW.turn_id
           AND delegation.parent_message_id = NEW.parent_message_id
           AND delegation.parent_run_id = NEW.parent_run_id
           AND delegation.task_id = NEW.task_id
    ) THEN
        RAISE EXCEPTION 'async delegation re-entry coordinates do not match its durable handle'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'DELIVERED' THEN
        SELECT result.result_fingerprint
          INTO stored_result_fingerprint
          FROM agent_async_delegation_results result
         WHERE result.result_id = NEW.result_id
           AND result.handle_id = NEW.handle_id;
        IF NOT FOUND
            OR NEW.receipt_fingerprint IS DISTINCT FROM
                encode(digest(NEW.receipt_json::TEXT, 'sha256'), 'hex')
            OR NEW.receipt_json ->> 'schemaVersion' IS DISTINCT FROM '1.0'
            OR NEW.receipt_json ->> 'eventType' IS DISTINCT FROM
                'ASYNC_DELEGATION_LATE_RESULT_DELIVERED'
            OR NEW.receipt_json ->> 'outboxId' IS DISTINCT FROM NEW.outbox_id::TEXT
            OR NEW.receipt_json ->> 'handleId' IS DISTINCT FROM NEW.handle_id::TEXT
            OR NEW.receipt_json ->> 'resultId' IS DISTINCT FROM NEW.result_id::TEXT
            OR NEW.receipt_json ->> 'eventKey' IS DISTINCT FROM NEW.event_key
            OR NEW.receipt_json ->> 'messageId' IS DISTINCT FROM NEW.delivered_message_id::TEXT
            OR NEW.receipt_json ->> 'journalEventId' IS DISTINCT FROM
                NEW.delivered_journal_event_id::TEXT
            OR NEW.receipt_json ->> 'resultFingerprint' IS DISTINCT FROM
                stored_result_fingerprint
            OR (NEW.receipt_json ->> 'deliveredAt')::TIMESTAMPTZ IS DISTINCT FROM
                NEW.delivered_at THEN
            RAISE EXCEPTION 'async delegation delivered receipt is not exact or fingerprint-valid'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_reentry_coordinates
    ON agent_async_delegation_reentry_outbox;
CREATE TRIGGER trg_validate_agent_async_delegation_reentry_coordinates
    BEFORE INSERT OR UPDATE ON agent_async_delegation_reentry_outbox
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_reentry_coordinates();

-- This constraint trigger runs at transaction completion. Therefore a single data-modifying CTE may
-- insert the deterministic assistant message and late journal event, acknowledge the fenced outbox,
-- and terminalize the handle atomically without exposing an intermediate projection.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_late_result()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM agent_async_delegations delegation
          JOIN agent_async_delegation_results result
            ON result.handle_id = delegation.handle_id
           AND result.result_id = NEW.result_id
          JOIN agent_async_delegation_reentry_outbox outbox
            ON outbox.handle_id = delegation.handle_id
           AND outbox.result_id = result.result_id
          JOIN chat_messages message
            ON message.id = NEW.message_id
         WHERE delegation.handle_id = NEW.handle_id
           AND delegation.delegation_key IS NOT NULL
           AND delegation.delegation_kind = 'BACKGROUND_CHILD'
           AND delegation.status = NEW.outcome
           AND delegation.session_id = NEW.session_id
           AND delegation.branch_id = NEW.branch_id
           AND delegation.turn_id = NEW.turn_id
           AND delegation.parent_message_id = NEW.parent_message_id
           AND delegation.parent_run_id = NEW.parent_run_id
           AND delegation.task_id = NEW.task_id
           AND delegation.parent_execution_id = NEW.parent_execution_id
           AND result.outcome = NEW.outcome
           AND result.result_fingerprint = NEW.result_fingerprint
           AND outbox.session_id = NEW.session_id
           AND outbox.branch_id = NEW.branch_id
           AND outbox.turn_id = NEW.turn_id
           AND outbox.parent_message_id = NEW.parent_message_id
           AND outbox.parent_run_id = NEW.parent_run_id
           AND outbox.task_id = NEW.task_id
           AND outbox.status = 'DELIVERED'
           AND outbox.delivered_message_id = NEW.message_id
           AND outbox.delivered_journal_event_id = NEW.journal_event_id
           AND message.session_id = NEW.session_id
           AND message.branch_id = NEW.branch_id
           AND message.turn_id = NEW.turn_id
           AND message.parent_id = NEW.parent_message_id
           AND message.task_id = NEW.task_id
           AND message.role = 'ASSISTANT'
           AND message.content = NEW.content
           AND encode(digest(message.content, 'sha256'), 'hex') = NEW.content_sha256
           AND message.workflow_trace = jsonb_build_object(
                'schemaVersion', '1.0',
                'eventType', 'ASYNC_DELEGATION_LATE_RESULT',
                'handleId', NEW.handle_id,
                'resultId', NEW.result_id,
                'resultFingerprint', NEW.result_fingerprint,
                'outcome', NEW.outcome,
                'childRunId', result.child_run_id
           )
           AND NEW.payload_json -> 'details' -> 'result' = result.result_json
           AND NEW.payload_json -> 'details' ->> 'resultSchemaVersion' =
                result.result_schema_version::TEXT
    ) THEN
        RAISE EXCEPTION 'late async delegation result does not match its handle, result, outbox, or message'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_late_result
    ON agent_async_delegation_late_result_journal;
CREATE CONSTRAINT TRIGGER trg_validate_agent_async_delegation_late_result
    AFTER INSERT ON agent_async_delegation_late_result_journal
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_late_result();

-- Converse proof for the outbox side: DELIVERED is impossible unless the exact immutable
-- message+journal projection and terminal handle all exist by transaction completion.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_delivered_projection()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status = 'DELIVERED' AND NOT EXISTS (
        SELECT 1
          FROM agent_async_delegation_late_result_journal journal
          JOIN agent_async_delegations delegation
            ON delegation.handle_id = journal.handle_id
          JOIN agent_async_delegation_results result
            ON result.result_id = journal.result_id
           AND result.handle_id = journal.handle_id
          JOIN chat_messages message
            ON message.id = journal.message_id
         WHERE journal.handle_id = NEW.handle_id
           AND journal.result_id = NEW.result_id
           AND journal.message_id = NEW.delivered_message_id
           AND journal.journal_event_id = NEW.delivered_journal_event_id
           AND delegation.delegation_kind = 'BACKGROUND_CHILD'
           AND delegation.status = journal.outcome
           AND result.outcome = journal.outcome
           AND result.result_fingerprint = journal.result_fingerprint
           AND message.session_id = journal.session_id
           AND message.branch_id = journal.branch_id
           AND message.turn_id = journal.turn_id
           AND message.parent_id = journal.parent_message_id
           AND message.task_id = journal.task_id
           AND message.role = 'ASSISTANT'
           AND message.content = journal.content
    ) THEN
        RAISE EXCEPTION 'delivered async delegation outbox has no exact immutable projection'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_delivered_projection
    ON agent_async_delegation_reentry_outbox;
CREATE CONSTRAINT TRIGGER trg_validate_agent_async_delegation_delivered_projection
    AFTER INSERT OR UPDATE ON agent_async_delegation_reentry_outbox
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_delivered_projection();

-- Converse proof for the handle side: a late BACKGROUND_CHILD result cannot terminalize by a
-- direct status UPDATE while its durable projection is absent or only partially written.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_terminal_projection()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.delegation_key IS NOT NULL
       AND NEW.delegation_kind = 'BACKGROUND_CHILD'
       AND NEW.status IN ('SUCCEEDED', 'FAILED')
       AND NOT EXISTS (
            SELECT 1
              FROM agent_async_delegation_reentry_outbox outbox
              JOIN agent_async_delegation_results result
                ON result.result_id = outbox.result_id
               AND result.handle_id = outbox.handle_id
              JOIN agent_async_delegation_late_result_journal journal
                ON journal.handle_id = outbox.handle_id
               AND journal.result_id = outbox.result_id
               AND journal.message_id = outbox.delivered_message_id
               AND journal.journal_event_id = outbox.delivered_journal_event_id
             WHERE outbox.handle_id = NEW.handle_id
               AND outbox.status = 'DELIVERED'
               AND result.outcome = NEW.status
               AND journal.outcome = NEW.status
               AND result.result_fingerprint = journal.result_fingerprint
       ) THEN
        RAISE EXCEPTION 'terminal background delegation has no exact late-result projection'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_terminal_projection
    ON agent_async_delegations;
CREATE CONSTRAINT TRIGGER trg_validate_agent_async_delegation_terminal_projection
    AFTER INSERT OR UPDATE ON agent_async_delegations
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_terminal_projection();

CREATE OR REPLACE FUNCTION reject_agent_async_delegation_late_result_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent async delegation late-result journal is append-only and immutable'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_reject_agent_async_delegation_late_result_mutation
    ON agent_async_delegation_late_result_journal;
CREATE TRIGGER trg_reject_agent_async_delegation_late_result_mutation
    BEFORE UPDATE OR DELETE ON agent_async_delegation_late_result_journal
    FOR EACH ROW EXECUTE FUNCTION reject_agent_async_delegation_late_result_mutation();

-- A late-result proof is only durable if its exact assistant projection cannot be rewritten or
-- removed afterwards. Ordinary chat messages retain their existing lifecycle.
CREATE OR REPLACE FUNCTION reject_late_result_chat_message_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM agent_async_delegation_late_result_journal journal
         WHERE journal.message_id = OLD.id
    ) THEN
        RAISE EXCEPTION 'chat message linked to an async late-result journal is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_reject_late_result_chat_message_mutation
    ON chat_messages;
CREATE TRIGGER trg_reject_late_result_chat_message_mutation
    BEFORE UPDATE OR DELETE ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION reject_late_result_chat_message_mutation();

-- Used by the final exact-once delivery CTE when an existing message/journal projection has the
-- deterministic identifier but different immutable data. Returning BOOLEAN keeps it composable in
-- a SELECT/CASE expression; every call raises and therefore never produces a value.
CREATE OR REPLACE FUNCTION raise_agent_async_delegation_integrity_error(error_message TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '%', COALESCE(NULLIF(BTRIM(error_message), ''),
        'async delegation exact-once projection integrity conflict')
        USING ERRCODE = '23514';
    RETURN FALSE;
END;
$$;

COMMENT ON TABLE agent_async_delegation_late_result_journal IS
    'Append-only exactly-once BACKGROUND_CHILD result projection; intentionally separate from the canonical turn journal.';
COMMENT ON FUNCTION raise_agent_async_delegation_integrity_error(TEXT) IS
    'Fails an exact-once async delegation projection transaction on an immutable-data conflict.';
