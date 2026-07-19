-- Canonical conversation/runtime turn journal.
--
-- V343 remains the wire-compatible SSE replay store.  Its coordinates are not sufficient to
-- prove a branch/turn identity, so this migration does not invent one.  Every V1 row is copied to
-- an immutable compatibility index below and continues to be readable from the original tables.

-- V343 predated the exhaustive TurnOutcome contract and incorrectly classified approval as a
-- resolved stream.  Preserve the V1 tables/API while aligning their aggregate status semantics.
ALTER TABLE assistant_event_streams
    DROP CONSTRAINT IF EXISTS chk_assistant_event_stream_status;
ALTER TABLE assistant_event_streams
    DROP CONSTRAINT IF EXISTS chk_assistant_event_stream_terminal;

UPDATE assistant_event_streams
   SET terminal_at = NULL,
       updated_at = GREATEST(updated_at, now())
 WHERE status IN ('PENDING_APPROVAL', 'RESUME_PENDING')
   AND terminal_at IS NOT NULL;

ALTER TABLE assistant_event_streams
    ADD CONSTRAINT chk_assistant_event_stream_status CHECK (status IN (
        'RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING',
        'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL', 'TIMED_OUT',
        'CANCELLED', 'CONTROLLED_STOP', 'PROVIDER_ERROR', 'BUDGET_EXHAUSTED'
    ));
ALTER TABLE assistant_event_streams
    ADD CONSTRAINT chk_assistant_event_stream_terminal CHECK (
        (status IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING') AND terminal_at IS NULL)
        OR (status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING') AND terminal_at IS NOT NULL)
    );

CREATE TABLE IF NOT EXISTS turn_journal_heads
(
    journal_id UUID PRIMARY KEY,
    command_id UUID NOT NULL UNIQUE,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    task_id UUID,
    runtime_run_id UUID,
    assistant_message_id UUID,
    owner_user_id VARCHAR(255) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    next_sequence BIGINT NOT NULL DEFAULT 0,
    fully_projected_sequence BIGINT NOT NULL DEFAULT -1,
    terminal_event_id UUID,
    terminal_outcome VARCHAR(40),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    terminal_at TIMESTAMPTZ,
    optimistic_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_turn_journal_exact_turn UNIQUE (session_id, branch_id, turn_id),
    CONSTRAINT fk_turn_journal_session FOREIGN KEY (session_id)
        REFERENCES chat_sessions(session_id) ON DELETE RESTRICT,
    CONSTRAINT fk_turn_journal_branch FOREIGN KEY (session_id, branch_id)
        REFERENCES agent_chat_branches(session_id, branch_id) ON DELETE RESTRICT,
    CONSTRAINT fk_turn_journal_turn FOREIGN KEY (session_id, turn_id)
        REFERENCES chat_messages(session_id, id) ON DELETE RESTRICT,
    CONSTRAINT chk_turn_journal_owner CHECK (btrim(owner_user_id) <> ''),
    CONSTRAINT chk_turn_journal_status CHECK (status IN ('OPEN', 'TERMINAL')),
    CONSTRAINT chk_turn_journal_sequence CHECK (
        next_sequence >= 0
        AND fully_projected_sequence >= -1
        AND fully_projected_sequence < next_sequence
    ),
    CONSTRAINT chk_turn_journal_version CHECK (optimistic_version >= 0),
    CONSTRAINT chk_turn_journal_terminal_shape CHECK (
        (status = 'OPEN'
            AND terminal_event_id IS NULL
            AND terminal_outcome IS NULL
            AND terminal_at IS NULL)
        OR (status = 'TERMINAL'
            AND terminal_event_id IS NOT NULL
            AND terminal_outcome IN (
                'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL',
                'TIMED_OUT', 'CANCELLED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
                'BUDGET_EXHAUSTED'
            )
            AND terminal_at IS NOT NULL)
    ),
    CONSTRAINT chk_turn_journal_timestamps CHECK (
        updated_at >= created_at AND (terminal_at IS NULL OR terminal_at >= created_at)
    ),
    CONSTRAINT chk_turn_journal_distinct_coordinates CHECK (
        journal_id <> session_id
        AND journal_id <> branch_id
        AND journal_id <> turn_id
        AND command_id <> session_id
        AND command_id <> branch_id
        AND command_id <> turn_id
        AND session_id <> branch_id
        AND session_id <> turn_id
        AND branch_id <> turn_id
    )
);

CREATE TABLE IF NOT EXISTS turn_journal_events
(
    event_id UUID PRIMARY KEY,
    journal_id UUID NOT NULL REFERENCES turn_journal_heads(journal_id) ON DELETE CASCADE,
    command_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1,
    event_kind VARCHAR(48) NOT NULL,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    task_id UUID,
    runtime_run_id UUID,
    assistant_message_id UUID,
    outcome VARCHAR(40),
    causation_native_event_id UUID,
    source_native_event_id UUID,
    visibility VARCHAR(16) NOT NULL,
    terminal BOOLEAN NOT NULL DEFAULT FALSE,
    envelope_json JSONB NOT NULL,
    payload_hash VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(envelope_json::text, 'sha256'), 'hex')
    ) STORED,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_turn_journal_event_sequence UNIQUE (journal_id, sequence),
    CONSTRAINT uq_turn_journal_event_idempotency UNIQUE (journal_id, idempotency_key),
    CONSTRAINT chk_turn_journal_event_sequence CHECK (sequence >= 0),
    CONSTRAINT chk_turn_journal_event_idempotency CHECK (
        btrim(idempotency_key) <> '' AND char_length(idempotency_key) <= 160
    ),
    CONSTRAINT chk_turn_journal_event_schema CHECK (schema_version = 1),
    CONSTRAINT chk_turn_journal_event_kind CHECK (event_kind IN (
        'TURN_ACCEPTED', 'RUN_STARTED', 'CHECKPOINT_COMMITTED',
        'RECOVERY_ACTION_REQUIRED', 'ASSISTANT_COMMITTED', 'TURN_TERMINAL'
    )),
    CONSTRAINT chk_turn_journal_event_outcome CHECK (outcome IS NULL OR outcome IN (
        'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL', 'TIMED_OUT',
        'CANCELLED', 'PENDING_APPROVAL', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
        'BUDGET_EXHAUSTED'
    )),
    CONSTRAINT chk_turn_journal_event_visibility CHECK (visibility IN ('PUBLIC', 'INTERNAL')),
    CONSTRAINT chk_turn_journal_event_terminal CHECK (
        (event_kind = 'TURN_TERMINAL') = terminal
        AND (NOT terminal OR outcome IN (
            'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL',
            'TIMED_OUT', 'CANCELLED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
            'BUDGET_EXHAUSTED'
        ))
    ),
    CONSTRAINT chk_turn_journal_event_assistant CHECK (
        event_kind <> 'ASSISTANT_COMMITTED' OR assistant_message_id IS NOT NULL
    ),
    CONSTRAINT chk_turn_journal_event_envelope CHECK (
        jsonb_typeof(envelope_json) = 'object'
        AND octet_length(convert_to(envelope_json::text, 'UTF8')) BETWEEN 2 AND 131072
        AND (envelope_json ->> 'schemaVersion')::INTEGER = schema_version
        AND envelope_json ->> 'eventId' = event_id::TEXT
        AND envelope_json ->> 'journalId' = journal_id::TEXT
        AND envelope_json ->> 'commandId' = command_id::TEXT
        AND (envelope_json ->> 'sequence')::BIGINT = sequence
        AND envelope_json ->> 'idempotencyKey' = idempotency_key
        AND envelope_json ->> 'kind' = event_kind
        AND envelope_json ->> 'sessionId' = session_id::TEXT
        AND envelope_json ->> 'branchId' = branch_id::TEXT
        AND envelope_json ->> 'turnId' = turn_id::TEXT
        AND (envelope_json ->> 'taskId') IS NOT DISTINCT FROM task_id::TEXT
        AND (envelope_json ->> 'runtimeRunId') IS NOT DISTINCT FROM runtime_run_id::TEXT
        AND (envelope_json ->> 'assistantMessageId') IS NOT DISTINCT FROM assistant_message_id::TEXT
        AND (envelope_json ->> 'outcome') IS NOT DISTINCT FROM outcome
        AND (envelope_json ->> 'causationNativeEventId')
            IS NOT DISTINCT FROM causation_native_event_id::TEXT
        AND (envelope_json ->> 'sourceNativeEventId')
            IS NOT DISTINCT FROM source_native_event_id::TEXT
        AND envelope_json ->> 'visibility' = visibility
        AND (envelope_json ->> 'terminal')::BOOLEAN = terminal
        AND (envelope_json ->> 'occurredAt')::TIMESTAMPTZ = occurred_at
        AND jsonb_typeof(envelope_json -> 'payload') = 'object'
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_turn_journal_single_terminal
    ON turn_journal_events(journal_id)
    WHERE terminal = TRUE;

CREATE INDEX IF NOT EXISTS idx_turn_journal_event_cursor
    ON turn_journal_events(journal_id, sequence, event_id);

CREATE INDEX IF NOT EXISTS idx_turn_journal_native_causation
    ON turn_journal_events(runtime_run_id, causation_native_event_id)
    WHERE causation_native_event_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_turn_journal_native_source
    ON turn_journal_events(runtime_run_id, source_native_event_id)
    WHERE source_native_event_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_turn_journal_source_native_event
    ON turn_journal_events(source_native_event_id)
    WHERE source_native_event_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS turn_journal_cursor_tombstones
(
    journal_id UUID PRIMARY KEY,
    command_id UUID NOT NULL,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    task_id UUID,
    runtime_run_id UUID,
    assistant_message_id UUID,
    owner_user_id VARCHAR(255) NOT NULL,
    last_sequence BIGINT NOT NULL,
    terminal_outcome VARCHAR(40) NOT NULL,
    terminal_at TIMESTAMPTZ NOT NULL,
    retained_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '365 days'),
    CONSTRAINT chk_turn_journal_tombstone_sequence CHECK (last_sequence >= 0),
    CONSTRAINT chk_turn_journal_tombstone_outcome CHECK (terminal_outcome IN (
        'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL',
        'TIMED_OUT', 'CANCELLED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
        'BUDGET_EXHAUSTED'
    )),
    CONSTRAINT chk_turn_journal_tombstone_expiry CHECK (expires_at > retained_at)
);

CREATE INDEX IF NOT EXISTS idx_turn_journal_tombstone_owner_expiry
    ON turn_journal_cursor_tombstones(owner_user_id, expires_at, journal_id);

CREATE TABLE IF NOT EXISTS turn_journal_event_cursor_tombstones
(
    event_id UUID PRIMARY KEY,
    journal_id UUID NOT NULL REFERENCES turn_journal_cursor_tombstones(journal_id) ON DELETE CASCADE,
    sequence BIGINT NOT NULL,
    owner_user_id VARCHAR(255) NOT NULL,
    retained_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '365 days'),
    CONSTRAINT uq_turn_journal_tombstone_cursor UNIQUE (journal_id, sequence),
    CONSTRAINT chk_turn_journal_event_tombstone_sequence CHECK (sequence >= 0),
    CONSTRAINT chk_turn_journal_event_tombstone_expiry CHECK (expires_at > retained_at)
);

CREATE INDEX IF NOT EXISTS idx_turn_journal_event_tombstone_owner_expiry
    ON turn_journal_event_cursor_tombstones(owner_user_id, expires_at, event_id);

-- V343 compatibility backfill.  This deliberately records V1 provenance without promoting a
-- stream to a canonical turn: V343 did not persist branch_id or turn_id.
CREATE TABLE IF NOT EXISTS turn_journal_legacy_v1_backfill
(
    legacy_event_id UUID PRIMARY KEY,
    legacy_stream_id UUID NOT NULL,
    legacy_sequence BIGINT NOT NULL,
    command_id UUID NOT NULL,
    session_id UUID,
    owner_user_id TEXT NOT NULL,
    envelope_hash VARCHAR(64) NOT NULL,
    terminal BOOLEAN NOT NULL,
    resolution_status VARCHAR(32) NOT NULL DEFAULT 'V1_READ_ONLY',
    indexed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_turn_journal_legacy_cursor UNIQUE (legacy_stream_id, legacy_sequence),
    CONSTRAINT chk_turn_journal_legacy_resolution CHECK (resolution_status = 'V1_READ_ONLY')
);

INSERT INTO turn_journal_legacy_v1_backfill(
    legacy_event_id, legacy_stream_id, legacy_sequence, command_id, session_id,
    owner_user_id, envelope_hash, terminal
)
SELECT event.event_id,
       event.stream_id,
       event.sequence,
       stream.command_id,
       stream.session_id,
       stream.owner_user_id,
       event.envelope_hash,
       event.terminal
  FROM assistant_turn_event_journal event
  JOIN assistant_event_streams stream ON stream.stream_id = event.stream_id
ON CONFLICT (legacy_event_id) DO NOTHING;

CREATE OR REPLACE FUNCTION validate_turn_journal_head_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    session_owner TEXT;
    accepted_role VARCHAR(50);
    accepted_branch UUID;
    accepted_turn UUID;
    assistant_role VARCHAR(50);
    assistant_session UUID;
    assistant_branch UUID;
    assistant_turn UUID;
    native_session UUID;
    native_branch UUID;
    native_turn UUID;
    native_task UUID;
BEGIN
    IF TG_OP = 'INSERT' AND EXISTS (
        SELECT 1
          FROM turn_journal_cursor_tombstones tombstone
         WHERE tombstone.journal_id = NEW.journal_id
            OR tombstone.command_id = NEW.command_id
            OR (tombstone.session_id = NEW.session_id
                AND tombstone.branch_id = NEW.branch_id
                AND tombstone.turn_id = NEW.turn_id)
    ) THEN
        RAISE EXCEPTION 'retained turn journal cursor is gone and cannot be recreated'
            USING ERRCODE = '23514';
    END IF;

    SELECT session.user_name
      INTO session_owner
      FROM chat_sessions session
     WHERE session.session_id = NEW.session_id
     FOR KEY SHARE;
    IF NOT FOUND OR session_owner IS DISTINCT FROM NEW.owner_user_id THEN
        RAISE EXCEPTION 'turn journal owner does not own the exact session'
            USING ERRCODE = '23514';
    END IF;

    SELECT message.role, message.branch_id, message.turn_id
      INTO accepted_role, accepted_branch, accepted_turn
      FROM chat_messages message
     WHERE message.session_id = NEW.session_id
       AND message.id = NEW.turn_id
     FOR KEY SHARE;
    IF NOT FOUND OR accepted_role <> 'USER'
        OR accepted_branch IS DISTINCT FROM NEW.branch_id
        OR accepted_turn IS DISTINCT FROM NEW.turn_id THEN
        RAISE EXCEPTION 'turn journal requires one exact accepted USER turn'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.assistant_message_id IS NOT NULL THEN
        SELECT message.role, message.session_id, message.branch_id, message.turn_id
          INTO assistant_role, assistant_session, assistant_branch, assistant_turn
          FROM chat_messages message
         WHERE message.id = NEW.assistant_message_id
         FOR KEY SHARE;
        IF NOT FOUND OR assistant_role <> 'ASSISTANT'
            OR assistant_session IS DISTINCT FROM NEW.session_id
            OR assistant_branch IS DISTINCT FROM NEW.branch_id
            OR assistant_turn IS DISTINCT FROM NEW.turn_id THEN
            RAISE EXCEPTION 'turn journal assistant correlation has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.runtime_run_id IS NOT NULL THEN
        IF NEW.task_id IS NULL THEN
            RAISE EXCEPTION 'runtime run correlation requires task_id'
                USING ERRCODE = '23514';
        END IF;
        SELECT native_run.session_id, native_run.branch_id, native_run.turn_id, native_run.task_id
          INTO native_session, native_branch, native_turn, native_task
          FROM agent_runtime_native_runs native_run
         WHERE native_run.run_id = NEW.runtime_run_id
         FOR KEY SHARE;
        IF NOT FOUND
            OR native_session IS DISTINCT FROM NEW.session_id
            OR native_branch IS DISTINCT FROM NEW.branch_id
            OR native_turn IS DISTINCT FROM NEW.turn_id
            OR native_task IS DISTINCT FROM NEW.task_id THEN
            RAISE EXCEPTION 'turn journal runtime correlation has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_turn_journal_head_coordinates ON turn_journal_heads;
CREATE TRIGGER trg_validate_turn_journal_head_coordinates
    BEFORE INSERT OR UPDATE OF task_id, runtime_run_id, assistant_message_id
    ON turn_journal_heads
    FOR EACH ROW EXECUTE FUNCTION validate_turn_journal_head_coordinates();

CREATE OR REPLACE FUNCTION enforce_turn_journal_head_cas()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    appending BOOLEAN;
    projecting BOOLEAN;
BEGIN
    IF NEW.journal_id IS DISTINCT FROM OLD.journal_id
        OR NEW.command_id IS DISTINCT FROM OLD.command_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.owner_user_id IS DISTINCT FROM OLD.owner_user_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'turn journal identity and ownership are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF (OLD.task_id IS NOT NULL AND NEW.task_id IS DISTINCT FROM OLD.task_id)
        OR (OLD.runtime_run_id IS NOT NULL AND NEW.runtime_run_id IS DISTINCT FROM OLD.runtime_run_id)
        OR (OLD.assistant_message_id IS NOT NULL
            AND NEW.assistant_message_id IS DISTINCT FROM OLD.assistant_message_id) THEN
        RAISE EXCEPTION 'turn journal correlations are fill-once and immutable'
            USING ERRCODE = '23514';
    END IF;

    appending := NEW.next_sequence IS DISTINCT FROM OLD.next_sequence;
    projecting := NEW.fully_projected_sequence IS DISTINCT FROM OLD.fully_projected_sequence;
    IF appending = projecting THEN
        RAISE EXCEPTION 'turn journal update must be exactly one CAS append or projection advance'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.optimistic_version <> OLD.optimistic_version + 1
        OR NEW.updated_at <= OLD.updated_at THEN
        RAISE EXCEPTION 'turn journal update requires optimistic_version CAS and newer timestamp'
            USING ERRCODE = '23514';
    END IF;

    IF appending THEN
        IF OLD.status <> 'OPEN' OR NEW.next_sequence <> OLD.next_sequence + 1
            OR NEW.fully_projected_sequence <> OLD.fully_projected_sequence THEN
            RAISE EXCEPTION 'invalid turn journal append transition'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.status = 'OPEN' THEN
            IF NEW.terminal_event_id IS NOT NULL OR NEW.terminal_outcome IS NOT NULL
                OR NEW.terminal_at IS NOT NULL THEN
                RAISE EXCEPTION 'non-terminal append cannot resolve the turn journal'
                    USING ERRCODE = '23514';
            END IF;
        ELSIF NEW.status <> 'TERMINAL'
            OR NEW.terminal_event_id IS NULL
            OR NEW.terminal_outcome IS NULL
            OR NEW.terminal_at IS NULL THEN
            RAISE EXCEPTION 'terminal append must atomically resolve the turn journal'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        IF NEW.next_sequence <> OLD.next_sequence
            OR NEW.status IS DISTINCT FROM OLD.status
            OR NEW.terminal_event_id IS DISTINCT FROM OLD.terminal_event_id
            OR NEW.terminal_outcome IS DISTINCT FROM OLD.terminal_outcome
            OR NEW.terminal_at IS DISTINCT FROM OLD.terminal_at
            OR NEW.task_id IS DISTINCT FROM OLD.task_id
            OR NEW.runtime_run_id IS DISTINCT FROM OLD.runtime_run_id
            OR NEW.assistant_message_id IS DISTINCT FROM OLD.assistant_message_id
            OR NEW.fully_projected_sequence <= OLD.fully_projected_sequence
            OR NEW.fully_projected_sequence >= NEW.next_sequence THEN
            RAISE EXCEPTION 'invalid turn journal projection advance'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_enforce_turn_journal_head_cas ON turn_journal_heads;
CREATE TRIGGER trg_enforce_turn_journal_head_cas
    BEFORE UPDATE ON turn_journal_heads
    FOR EACH ROW EXECUTE FUNCTION enforce_turn_journal_head_cas();

CREATE OR REPLACE FUNCTION validate_turn_journal_event_insert()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    head turn_journal_heads%ROWTYPE;
    native_event_run UUID;
    native_event_session UUID;
    native_event_branch UUID;
    native_event_turn UUID;
    native_event_task UUID;
    requested_native_event_id UUID;
    assistant_role VARCHAR(50);
    assistant_session UUID;
    assistant_branch UUID;
    assistant_turn UUID;
BEGIN
    SELECT * INTO head
      FROM turn_journal_heads
     WHERE journal_id = NEW.journal_id
     FOR KEY SHARE;
    IF NOT FOUND
        OR head.command_id IS DISTINCT FROM NEW.command_id
        OR head.session_id IS DISTINCT FROM NEW.session_id
        OR head.branch_id IS DISTINCT FROM NEW.branch_id
        OR head.turn_id IS DISTINCT FROM NEW.turn_id
        OR head.task_id IS DISTINCT FROM NEW.task_id
        OR head.runtime_run_id IS DISTINCT FROM NEW.runtime_run_id
        OR NEW.sequence <> head.next_sequence - 1 THEN
        RAISE EXCEPTION 'turn journal event does not match the reserved exact head coordinates'
            USING ERRCODE = '23514';
    END IF;
    IF (NEW.sequence = 0) <> (NEW.event_kind = 'TURN_ACCEPTED') THEN
        RAISE EXCEPTION 'sequence zero is the unique TURN_ACCEPTED event'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.terminal THEN
        IF head.status <> 'TERMINAL'
            OR head.terminal_event_id IS DISTINCT FROM NEW.event_id
            OR head.terminal_outcome IS DISTINCT FROM NEW.outcome
            OR head.assistant_message_id IS DISTINCT FROM NEW.assistant_message_id THEN
            RAISE EXCEPTION 'terminal event and head must be committed atomically'
                USING ERRCODE = '23514';
        END IF;
    ELSIF head.status <> 'OPEN' THEN
        RAISE EXCEPTION 'non-terminal event cannot be appended to a resolved journal'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.assistant_message_id IS NOT NULL THEN
        SELECT message.role, message.session_id, message.branch_id, message.turn_id
          INTO assistant_role, assistant_session, assistant_branch, assistant_turn
          FROM chat_messages message
         WHERE message.id = NEW.assistant_message_id
         FOR KEY SHARE;
        IF NOT FOUND OR assistant_role <> 'ASSISTANT'
            OR assistant_session IS DISTINCT FROM NEW.session_id
            OR assistant_branch IS DISTINCT FROM NEW.branch_id
            OR assistant_turn IS DISTINCT FROM NEW.turn_id THEN
            RAISE EXCEPTION 'journal event assistant correlation has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    FOREACH requested_native_event_id IN ARRAY ARRAY[
        NEW.causation_native_event_id, NEW.source_native_event_id
    ] LOOP
        IF requested_native_event_id IS NOT NULL THEN
            SELECT event.run_id, event.session_id, event.branch_id, event.turn_id, event.task_id
              INTO native_event_run, native_event_session, native_event_branch,
                   native_event_turn, native_event_task
              FROM agent_runtime_native_events event
             WHERE event.event_id = requested_native_event_id;
            IF NOT FOUND
                OR native_event_run IS DISTINCT FROM NEW.runtime_run_id
                OR native_event_session IS DISTINCT FROM NEW.session_id
                OR native_event_branch IS DISTINCT FROM NEW.branch_id
                OR native_event_turn IS DISTINCT FROM NEW.turn_id
                OR native_event_task IS DISTINCT FROM NEW.task_id THEN
                RAISE EXCEPTION 'native causation/source event has different exact coordinates'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    END LOOP;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_validate_turn_journal_event_insert ON turn_journal_events;
CREATE TRIGGER trg_validate_turn_journal_event_insert
    BEFORE INSERT ON turn_journal_events
    FOR EACH ROW EXECUTE FUNCTION validate_turn_journal_event_insert();

CREATE OR REPLACE FUNCTION validate_turn_journal_sequence_checkpoint()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    checkpoint BIGINT;
    event_count BIGINT;
    minimum_sequence BIGINT;
    maximum_sequence BIGINT;
BEGIN
    SELECT head.next_sequence, count(event.event_id), min(event.sequence), max(event.sequence)
      INTO checkpoint, event_count, minimum_sequence, maximum_sequence
      FROM turn_journal_heads head
      LEFT JOIN turn_journal_events event ON event.journal_id = head.journal_id
     WHERE head.journal_id = NEW.journal_id
     GROUP BY head.next_sequence;
    IF checkpoint IS NULL OR event_count <> checkpoint
        OR (event_count > 0 AND (minimum_sequence <> 0 OR maximum_sequence <> checkpoint - 1)) THEN
        RAISE EXCEPTION 'turn journal sequence is not monotonic and gapless'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_turn_journal_sequence_checkpoint ON turn_journal_events;
CREATE CONSTRAINT TRIGGER trg_turn_journal_sequence_checkpoint
    AFTER INSERT ON turn_journal_events
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_turn_journal_sequence_checkpoint();

CREATE OR REPLACE FUNCTION validate_turn_journal_head_checkpoint()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    current_head turn_journal_heads%ROWTYPE;
    event_count BIGINT;
    minimum_sequence BIGINT;
    maximum_sequence BIGINT;
    terminal_count BIGINT;
    committed_terminal_id UUID;
BEGIN
    SELECT * INTO current_head
      FROM turn_journal_heads head
     WHERE head.journal_id = NEW.journal_id;
    IF NOT FOUND THEN
        RETURN NEW;
    END IF;
    SELECT count(event.event_id), min(event.sequence), max(event.sequence),
           count(event.event_id) FILTER (WHERE event.terminal),
           (min(event.event_id::TEXT) FILTER (WHERE event.terminal))::UUID
      INTO event_count, minimum_sequence, maximum_sequence,
           terminal_count, committed_terminal_id
      FROM turn_journal_events event
     WHERE event.journal_id = NEW.journal_id;
    IF event_count <> current_head.next_sequence
        OR (event_count > 0 AND (
            minimum_sequence <> 0 OR maximum_sequence <> current_head.next_sequence - 1
        ))
        OR (current_head.status = 'OPEN' AND terminal_count <> 0)
        OR (current_head.status = 'TERMINAL' AND (
            terminal_count <> 1
            OR committed_terminal_id IS DISTINCT FROM current_head.terminal_event_id
        )) THEN
        RAISE EXCEPTION 'turn journal head checkpoint differs from its gapless events/true terminal'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_turn_journal_head_checkpoint ON turn_journal_heads;
CREATE CONSTRAINT TRIGGER trg_turn_journal_head_checkpoint
    AFTER INSERT OR UPDATE ON turn_journal_heads
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_turn_journal_head_checkpoint();

CREATE OR REPLACE FUNCTION reject_turn_journal_event_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    -- ON DELETE CASCADE after an eligible head retention delete is database-owned.  A direct
    -- event delete still sees its parent and is rejected.
    IF TG_OP = 'DELETE' AND NOT EXISTS (
        SELECT 1 FROM turn_journal_heads head WHERE head.journal_id = OLD.journal_id
    ) THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'canonical turn journal events are append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_turn_journal_event_append_only ON turn_journal_events;
CREATE TRIGGER trg_turn_journal_event_append_only
    BEFORE UPDATE OR DELETE ON turn_journal_events
    FOR EACH ROW EXECUTE FUNCTION reject_turn_journal_event_mutation();

CREATE OR REPLACE FUNCTION retain_turn_journal_cursor_before_delete()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'TERMINAL'
        OR OLD.terminal_event_id IS NULL
        OR OLD.terminal_outcome IS NULL
        OR OLD.terminal_at IS NULL
        OR OLD.next_sequence <= 0
        OR OLD.fully_projected_sequence <> OLD.next_sequence - 1
        OR NOT EXISTS (
            SELECT 1 FROM turn_journal_events event
             WHERE event.event_id = OLD.terminal_event_id
               AND event.journal_id = OLD.journal_id
               AND event.terminal = TRUE
        ) THEN
        RAISE EXCEPTION 'retention requires a resolved terminal and fully projected turn journal'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO turn_journal_cursor_tombstones(
        journal_id, command_id, session_id, branch_id, turn_id,
        task_id, runtime_run_id, assistant_message_id, owner_user_id,
        last_sequence, terminal_outcome, terminal_at
    ) VALUES (
        OLD.journal_id, OLD.command_id, OLD.session_id, OLD.branch_id, OLD.turn_id,
        OLD.task_id, OLD.runtime_run_id, OLD.assistant_message_id, OLD.owner_user_id,
        OLD.next_sequence - 1, OLD.terminal_outcome, OLD.terminal_at
    ) ON CONFLICT (journal_id) DO NOTHING;
    INSERT INTO turn_journal_event_cursor_tombstones(
        event_id, journal_id, sequence, owner_user_id
    )
    SELECT event.event_id, event.journal_id, event.sequence, OLD.owner_user_id
      FROM turn_journal_events event
     WHERE event.journal_id = OLD.journal_id
    ON CONFLICT (event_id) DO NOTHING;
    RETURN OLD;
END;
$$;

DROP TRIGGER IF EXISTS trg_turn_journal_retention_guard ON turn_journal_heads;
CREATE TRIGGER trg_turn_journal_retention_guard
    BEFORE DELETE ON turn_journal_heads
    FOR EACH ROW EXECUTE FUNCTION retain_turn_journal_cursor_before_delete();

CREATE OR REPLACE FUNCTION reject_turn_journal_legacy_backfill_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'legacy V1 journal compatibility index is immutable'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_turn_journal_legacy_backfill_immutable
    ON turn_journal_legacy_v1_backfill;
CREATE TRIGGER trg_turn_journal_legacy_backfill_immutable
    BEFORE UPDATE OR DELETE ON turn_journal_legacy_v1_backfill
    FOR EACH ROW EXECUTE FUNCTION reject_turn_journal_legacy_backfill_mutation();

-- V345 projections now consume the canonical journal, never independently observed chat writes.
DROP TRIGGER IF EXISTS trg_enqueue_user_turn_accepted_projection ON chat_messages;
DROP TRIGGER IF EXISTS trg_enqueue_assistant_message_committed_projection ON chat_messages;
DROP TRIGGER IF EXISTS trg_enqueue_assistant_turn_committed_projection ON agent_turn_commits;

-- A pre-V346 assistant outbox has no provable canonical journal envelope.  The strict trajectory
-- projector must never retry such a row forever or silently synthesize missing facts.
UPDATE conversation_projection_outbox
   SET status = 'DEAD_LETTER',
       claimed_by = NULL,
       claim_token = NULL,
       claimed_at = NULL,
       lease_expires_at = NULL,
       last_error_code = 'LEGACY_CANONICAL_JOURNAL_UNAVAILABLE',
       last_error_message = 'Pre-V346 assistant projection has no provable canonical journal event.',
       updated_at = now(),
       published_at = NULL,
       dead_lettered_at = COALESCE(dead_lettered_at, now()),
       optimistic_version = optimistic_version + 1
 WHERE event_type = 'ASSISTANT_TURN_COMMITTED_V1'
   AND NOT (payload_json ? 'canonicalJournalId')
   AND status IN ('PENDING', 'RETRY_WAIT', 'CLAIMED', 'DEAD_LETTER')
   AND (status <> 'DEAD_LETTER'
        OR last_error_code IS DISTINCT FROM 'LEGACY_CANONICAL_JOURNAL_UNAVAILABLE');

DELETE FROM conversation_projection_inbox inbox
 USING conversation_projection_outbox quarantined
 WHERE inbox.event_id = quarantined.event_id
   AND inbox.status = 'PROCESSING'
   AND quarantined.event_type = 'ASSISTANT_TURN_COMMITTED_V1'
   AND quarantined.status = 'DEAD_LETTER'
   AND quarantined.last_error_code = 'LEGACY_CANONICAL_JOURNAL_UNAVAILABLE';

CREATE OR REPLACE FUNCTION enqueue_canonical_turn_journal_projection()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    affected_rows BIGINT;
BEGIN
    IF NEW.event_kind = 'TURN_ACCEPTED' THEN
        INSERT INTO conversation_projection_outbox(
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, task_id, payload_json, created_at, updated_at
        ) VALUES (
            'USER_TURN_ACCEPTED_V1:' || NEW.turn_id,
            'USER_TURN_ACCEPTED_V1', NEW.session_id, NEW.branch_id, NEW.turn_id,
            NEW.turn_id, NEW.task_id,
            jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'USER_TURN_ACCEPTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.turn_id,
                'taskId', NEW.task_id,
                'canonicalJournalId', NEW.journal_id,
                'canonicalJournalEventId', NEW.event_id
            ),
            NEW.occurred_at, now()
        ) ON CONFLICT (event_key) DO UPDATE
            SET payload_json = conversation_projection_outbox.payload_json || jsonb_build_object(
                    'canonicalJournalId', NEW.journal_id,
                    'canonicalJournalEventId', NEW.event_id
                ),
                task_id = COALESCE(conversation_projection_outbox.task_id, NEW.task_id),
                updated_at = now()
            WHERE conversation_projection_outbox.event_type = 'USER_TURN_ACCEPTED_V1'
              AND conversation_projection_outbox.session_id = NEW.session_id
              AND conversation_projection_outbox.branch_id = NEW.branch_id
              AND conversation_projection_outbox.turn_id = NEW.turn_id
              AND conversation_projection_outbox.user_message_id = NEW.turn_id
              AND conversation_projection_outbox.assistant_message_id IS NULL;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'canonical USER projection key has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.event_kind = 'ASSISTANT_COMMITTED' THEN
        INSERT INTO conversation_projection_outbox(
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, assistant_message_id, task_id,
            payload_json, created_at, updated_at
        ) VALUES (
            'ASSISTANT_TURN_COMMITTED_V1:' || NEW.assistant_message_id,
            'ASSISTANT_TURN_COMMITTED_V1', NEW.session_id, NEW.branch_id, NEW.turn_id,
            NEW.turn_id, NEW.assistant_message_id, NEW.task_id,
            jsonb_strip_nulls(jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'ASSISTANT_TURN_COMMITTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.turn_id,
                'assistantMessageId', NEW.assistant_message_id,
                'taskId', NEW.task_id,
                'outcome', NEW.outcome,
                'canonicalJournalId', NEW.journal_id,
                'canonicalJournalEventId', NEW.event_id
            )),
            NEW.occurred_at, now()
        ) ON CONFLICT (event_key) DO UPDATE
            SET payload_json = conversation_projection_outbox.payload_json
                    || jsonb_strip_nulls(jsonb_build_object(
                        'outcome', NEW.outcome,
                        'canonicalJournalId', NEW.journal_id,
                        'canonicalJournalEventId', NEW.event_id
                    )),
                task_id = COALESCE(conversation_projection_outbox.task_id, NEW.task_id),
                updated_at = now()
            WHERE conversation_projection_outbox.event_type = 'ASSISTANT_TURN_COMMITTED_V1'
              AND conversation_projection_outbox.session_id = NEW.session_id
              AND conversation_projection_outbox.branch_id = NEW.branch_id
              AND conversation_projection_outbox.turn_id = NEW.turn_id
              AND conversation_projection_outbox.user_message_id = NEW.turn_id
              AND conversation_projection_outbox.assistant_message_id = NEW.assistant_message_id;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'canonical ASSISTANT projection key has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.event_kind = 'TURN_TERMINAL' AND NEW.assistant_message_id IS NOT NULL THEN
        UPDATE conversation_projection_outbox
           SET payload_json = payload_json || jsonb_build_object(
                   'outcome', NEW.outcome,
                   'terminalJournalEventId', NEW.event_id
               ),
               updated_at = now()
         WHERE event_key = 'ASSISTANT_TURN_COMMITTED_V1:' || NEW.assistant_message_id
           AND event_type = 'ASSISTANT_TURN_COMMITTED_V1'
           AND session_id = NEW.session_id
           AND branch_id = NEW.branch_id
           AND turn_id = NEW.turn_id
           AND assistant_message_id = NEW.assistant_message_id;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'terminal journal event requires its canonical assistant projection'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_enqueue_canonical_turn_journal_projection ON turn_journal_events;
CREATE TRIGGER trg_enqueue_canonical_turn_journal_projection
    AFTER INSERT ON turn_journal_events
    FOR EACH ROW EXECUTE FUNCTION enqueue_canonical_turn_journal_projection();

CREATE OR REPLACE FUNCTION turn_journal_deterministic_uuid(scope_name TEXT, source_id UUID)
RETURNS UUID
LANGUAGE sql
IMMUTABLE
STRICT
PARALLEL SAFE
AS $$
    SELECT (
        substr(hash_value, 1, 8) || '-' || substr(hash_value, 9, 4) || '-' ||
        substr(hash_value, 13, 4) || '-' || substr(hash_value, 17, 4) || '-' ||
        substr(hash_value, 21, 12)
    )::UUID
    FROM (SELECT md5(scope_name || ':' || source_id::TEXT) AS hash_value) digest_value
$$;

CREATE OR REPLACE FUNCTION bridge_agent_runtime_native_event(
    native_event agent_runtime_native_events,
    legacy_approximate BOOLEAN
)
RETURNS VOID
LANGUAGE plpgsql
AS $$
DECLARE
    head turn_journal_heads%ROWTYPE;
    canonical_event_id UUID;
    canonical_sequence BIGINT;
    canonical_kind VARCHAR(48);
    canonical_outcome VARCHAR(40);
    canonical_occurred_at TIMESTAMPTZ;
    canonical_payload JSONB;
    canonical_envelope JSONB;
BEGIN
    IF EXISTS (
        SELECT 1 FROM turn_journal_events event
         WHERE event.source_native_event_id = native_event.event_id
    ) THEN
        RETURN;
    END IF;

    SELECT * INTO head
      FROM turn_journal_heads candidate
     WHERE candidate.session_id = native_event.session_id
       AND candidate.branch_id = native_event.branch_id
       AND candidate.turn_id = native_event.turn_id
     FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'native runtime event requires an existing canonical accepted-turn journal'
            USING ERRCODE = '23514';
    END IF;
    IF head.status <> 'OPEN'
        OR (head.task_id IS NOT NULL AND head.task_id IS DISTINCT FROM native_event.task_id)
        OR (head.runtime_run_id IS NOT NULL
            AND head.runtime_run_id IS DISTINCT FROM native_event.run_id) THEN
        RAISE EXCEPTION 'native runtime event does not match an open exact journal head'
            USING ERRCODE = '23514';
    END IF;

    canonical_kind := CASE native_event.event_type
        WHEN 'RUN_STARTED' THEN 'RUN_STARTED'
        WHEN 'RECOVERY_ACTION_REQUIRED' THEN 'RECOVERY_ACTION_REQUIRED'
        ELSE 'CHECKPOINT_COMMITTED'
    END;
    canonical_outcome := CASE upper(COALESCE(native_event.outcome_status, ''))
        WHEN 'SUCCESS' THEN 'SUCCEEDED'
        WHEN 'COMPLETED' THEN 'SUCCEEDED'
        WHEN 'FAILURE' THEN 'FAILED'
        WHEN 'FAILED' THEN 'FAILED'
        WHEN 'UNSUPPORTED' THEN 'BLOCKED'
        WHEN 'PENDING_APPROVAL' THEN 'PENDING_APPROVAL'
        WHEN 'CONTROLLED_STOP' THEN 'CONTROLLED_STOP'
        WHEN 'PROVIDER_ERROR' THEN 'PROVIDER_ERROR'
        WHEN 'BUDGET_EXHAUSTED' THEN 'BUDGET_EXHAUSTED'
        WHEN 'TIMEOUT' THEN 'TIMED_OUT'
        WHEN 'TIMED_OUT' THEN 'TIMED_OUT'
        WHEN 'CANCELLED' THEN 'CANCELLED'
        WHEN 'INCOMPLETE' THEN 'PARTIAL'
        WHEN 'RECOVERY_ACTION_REQUIRED' THEN 'BLOCKED'
        ELSE NULL
    END;
    canonical_event_id := turn_journal_deterministic_uuid(
        'canonical-native-event-v1', native_event.event_id);
    canonical_occurred_at := COALESCE(native_event.created_at, now());
    canonical_payload := jsonb_strip_nulls(jsonb_build_object(
        'legacyApproximate', legacy_approximate,
        'nativeEventType', native_event.event_type,
        'nativeSequence', native_event.sequence,
        'nativePayloadHash', native_event.payload_hash
    ));

    UPDATE turn_journal_heads
       SET task_id = COALESCE(task_id, native_event.task_id),
           runtime_run_id = COALESCE(runtime_run_id, native_event.run_id),
           next_sequence = next_sequence + 1,
           updated_at = GREATEST(clock_timestamp(), updated_at + INTERVAL '1 microsecond'),
           optimistic_version = optimistic_version + 1
     WHERE journal_id = head.journal_id
       AND status = 'OPEN'
       AND optimistic_version = head.optimistic_version
       AND (task_id IS NULL OR task_id = native_event.task_id)
       AND (runtime_run_id IS NULL OR runtime_run_id = native_event.run_id)
    RETURNING next_sequence - 1 INTO canonical_sequence;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'native runtime to canonical journal CAS lost'
            USING ERRCODE = '40001';
    END IF;

    canonical_envelope := jsonb_strip_nulls(jsonb_build_object(
        'schemaVersion', 1,
        'eventId', canonical_event_id,
        'journalId', head.journal_id,
        'commandId', head.command_id,
        'sequence', canonical_sequence,
        'idempotencyKey', 'native:' || native_event.event_id,
        'kind', canonical_kind,
        'sessionId', native_event.session_id,
        'branchId', native_event.branch_id,
        'turnId', native_event.turn_id,
        'taskId', native_event.task_id,
        'runtimeRunId', native_event.run_id,
        'outcome', canonical_outcome,
        'sourceNativeEventId', native_event.event_id,
        'visibility', 'INTERNAL',
        'terminal', FALSE,
        'occurredAt', canonical_occurred_at,
        'payload', canonical_payload
    ));

    INSERT INTO turn_journal_events(
        event_id, journal_id, command_id, sequence, idempotency_key,
        event_kind, session_id, branch_id, turn_id, task_id, runtime_run_id,
        outcome, source_native_event_id, visibility, terminal,
        envelope_json, occurred_at
    ) VALUES (
        canonical_event_id, head.journal_id, head.command_id, canonical_sequence,
        'native:' || native_event.event_id, canonical_kind,
        native_event.session_id, native_event.branch_id, native_event.turn_id,
        native_event.task_id, native_event.run_id, canonical_outcome,
        native_event.event_id, 'INTERNAL', FALSE, canonical_envelope,
        canonical_occurred_at
    );
END;
$$;

-- Approximate, explicitly INTERNAL promotion for verifiable pre-V346 native history.  Missing or
-- ambiguous historical coordinates are never invented; future native writes fail closed below.
DO $$
DECLARE
    legacy_run agent_runtime_native_runs%ROWTYPE;
    legacy_event agent_runtime_native_events%ROWTYPE;
    legacy_head turn_journal_heads%ROWTYPE;
    legacy_journal_id UUID;
    accepted_event_id UUID;
    accepted_sequence BIGINT;
    accepted_at TIMESTAMPTZ;
    accepted_payload JSONB;
    accepted_envelope JSONB;
BEGIN
    FOR legacy_run IN
        SELECT native_run.*
          FROM agent_runtime_native_runs native_run
          JOIN chat_sessions session ON session.session_id = native_run.session_id
          JOIN agent_chat_branches branch
            ON branch.session_id = native_run.session_id
           AND branch.branch_id = native_run.branch_id
          JOIN chat_messages accepted
            ON accepted.session_id = native_run.session_id
           AND accepted.id = native_run.turn_id
           AND accepted.role = 'USER'
           AND accepted.branch_id = native_run.branch_id
           AND accepted.turn_id = native_run.turn_id
         WHERE EXISTS (
             SELECT 1 FROM agent_runtime_native_events native_event
              WHERE native_event.run_id = native_run.run_id
         )
         ORDER BY native_run.created_at, native_run.run_id
    LOOP
        SELECT * INTO legacy_head
          FROM turn_journal_heads head
         WHERE head.session_id = legacy_run.session_id
           AND head.branch_id = legacy_run.branch_id
           AND head.turn_id = legacy_run.turn_id;
        IF NOT FOUND THEN
            legacy_journal_id := turn_journal_deterministic_uuid(
                'legacy-native-journal-v1', legacy_run.run_id);
            INSERT INTO turn_journal_heads(
                journal_id, command_id, session_id, branch_id, turn_id,
                task_id, runtime_run_id, owner_user_id, created_at, updated_at
            )
            SELECT legacy_journal_id, legacy_journal_id,
                   legacy_run.session_id, legacy_run.branch_id, legacy_run.turn_id,
                   legacy_run.task_id, legacy_run.run_id, session.user_name,
                   legacy_run.created_at, legacy_run.created_at
              FROM chat_sessions session
             WHERE session.session_id = legacy_run.session_id;

            accepted_event_id := turn_journal_deterministic_uuid(
                'legacy-native-accepted-v1', legacy_run.run_id);
            SELECT COALESCE(min(event.created_at), legacy_run.created_at, now())
              INTO accepted_at
              FROM agent_runtime_native_events event
             WHERE event.run_id = legacy_run.run_id;
            accepted_payload := jsonb_build_object(
                'legacyApproximate', TRUE,
                'nativeRunId', legacy_run.run_id
            );
            UPDATE turn_journal_heads
               SET next_sequence = next_sequence + 1,
                   updated_at = GREATEST(clock_timestamp(), updated_at + INTERVAL '1 microsecond'),
                   optimistic_version = optimistic_version + 1
             WHERE journal_id = legacy_journal_id
            RETURNING next_sequence - 1 INTO accepted_sequence;
            accepted_envelope := jsonb_build_object(
                'schemaVersion', 1,
                'eventId', accepted_event_id,
                'journalId', legacy_journal_id,
                'commandId', legacy_journal_id,
                'sequence', accepted_sequence,
                'idempotencyKey', 'legacy:turn-accepted:' || legacy_run.run_id,
                'kind', 'TURN_ACCEPTED',
                'sessionId', legacy_run.session_id,
                'branchId', legacy_run.branch_id,
                'turnId', legacy_run.turn_id,
                'taskId', legacy_run.task_id,
                'runtimeRunId', legacy_run.run_id,
                'visibility', 'INTERNAL',
                'terminal', FALSE,
                'occurredAt', accepted_at,
                'payload', accepted_payload
            );
            INSERT INTO turn_journal_events(
                event_id, journal_id, command_id, sequence, idempotency_key,
                event_kind, session_id, branch_id, turn_id, task_id, runtime_run_id,
                visibility, terminal, envelope_json, occurred_at
            ) VALUES (
                accepted_event_id, legacy_journal_id, legacy_journal_id, accepted_sequence,
                'legacy:turn-accepted:' || legacy_run.run_id, 'TURN_ACCEPTED',
                legacy_run.session_id, legacy_run.branch_id, legacy_run.turn_id,
                legacy_run.task_id, legacy_run.run_id, 'INTERNAL', FALSE,
                accepted_envelope, accepted_at
            );
        END IF;
    END LOOP;

    FOR legacy_event IN
        SELECT event.*
          FROM agent_runtime_native_events event
         WHERE NOT EXISTS (
             SELECT 1 FROM turn_journal_events canonical
              WHERE canonical.source_native_event_id = event.event_id
         )
         ORDER BY event.run_id, event.sequence
    LOOP
        SELECT * INTO legacy_head
          FROM turn_journal_heads head
         WHERE head.session_id = legacy_event.session_id
           AND head.branch_id = legacy_event.branch_id
           AND head.turn_id = legacy_event.turn_id
           AND head.status = 'OPEN'
           AND head.task_id = legacy_event.task_id
           AND (head.runtime_run_id IS NULL OR head.runtime_run_id = legacy_event.run_id);
        IF FOUND THEN
            PERFORM bridge_agent_runtime_native_event(legacy_event, TRUE);
        END IF;
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION bridge_new_agent_runtime_native_event()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    PERFORM bridge_agent_runtime_native_event(NEW, FALSE);
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_bridge_agent_runtime_native_event
    ON agent_runtime_native_events;
CREATE TRIGGER trg_bridge_agent_runtime_native_event
    AFTER INSERT ON agent_runtime_native_events
    FOR EACH ROW EXECUTE FUNCTION bridge_new_agent_runtime_native_event();

CREATE OR REPLACE FUNCTION reconcile_fully_projected_turn_journal()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    canonical_journal_id UUID;
    required_consumers_complete BOOLEAN;
BEGIN
    IF NOT (NEW.payload_json ? 'canonicalJournalId') THEN
        RETURN NEW;
    END IF;
    canonical_journal_id := (NEW.payload_json ->> 'canonicalJournalId')::UUID;

    IF NEW.status = 'PUBLISHED' THEN
        SELECT CASE NEW.event_type
            WHEN 'USER_TURN_ACCEPTED_V1' THEN EXISTS (
                SELECT 1 FROM conversation_projection_inbox inbox
                 WHERE inbox.event_id = NEW.event_id
                   AND inbox.consumer_name = 'conversation-message-index-v1'
                   AND inbox.status = 'COMPLETED'
            )
            WHEN 'ASSISTANT_TURN_COMMITTED_V1' THEN
                EXISTS (
                    SELECT 1 FROM conversation_projection_inbox inbox
                     WHERE inbox.event_id = NEW.event_id
                       AND inbox.consumer_name = 'conversation-message-index-v1'
                       AND inbox.status = 'COMPLETED'
                )
                AND EXISTS (
                    SELECT 1 FROM conversation_projection_inbox inbox
                     WHERE inbox.event_id = NEW.event_id
                       AND inbox.consumer_name = 'conversation-trajectory-v1'
                       AND inbox.status = 'COMPLETED'
                )
            ELSE FALSE
        END INTO required_consumers_complete;
        IF NOT required_consumers_complete THEN
            RAISE EXCEPTION 'published canonical projection requires every applicable completed inbox'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF EXISTS (
        SELECT 1 FROM turn_journal_heads head
         WHERE head.journal_id = canonical_journal_id
           AND head.status = 'TERMINAL'
           AND head.fully_projected_sequence < head.next_sequence - 1
    )
    AND NOT EXISTS (
        SELECT 1 FROM conversation_projection_outbox pending
         WHERE pending.payload_json ->> 'canonicalJournalId' = canonical_journal_id::TEXT
           AND pending.status <> 'PUBLISHED'
    )
    AND NOT EXISTS (
        SELECT 1
          FROM conversation_projection_outbox projected
         WHERE projected.payload_json ->> 'canonicalJournalId' = canonical_journal_id::TEXT
           AND (
               NOT EXISTS (
                   SELECT 1 FROM conversation_projection_inbox inbox
                    WHERE inbox.event_id = projected.event_id
                      AND inbox.consumer_name = 'conversation-message-index-v1'
                      AND inbox.status = 'COMPLETED'
               )
               OR (projected.event_type = 'ASSISTANT_TURN_COMMITTED_V1' AND NOT EXISTS (
                   SELECT 1 FROM conversation_projection_inbox inbox
                    WHERE inbox.event_id = projected.event_id
                      AND inbox.consumer_name = 'conversation-trajectory-v1'
                      AND inbox.status = 'COMPLETED'
               ))
           )
    ) THEN
        UPDATE turn_journal_heads
           SET fully_projected_sequence = next_sequence - 1,
               updated_at = GREATEST(clock_timestamp(), updated_at + INTERVAL '1 microsecond'),
               optimistic_version = optimistic_version + 1
         WHERE journal_id = canonical_journal_id
           AND status = 'TERMINAL'
           AND fully_projected_sequence < next_sequence - 1;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_reconcile_fully_projected_turn_journal
    ON conversation_projection_outbox;
CREATE TRIGGER trg_reconcile_fully_projected_turn_journal
    AFTER UPDATE OF status, payload_json ON conversation_projection_outbox
    FOR EACH ROW EXECUTE FUNCTION reconcile_fully_projected_turn_journal();

COMMENT ON TABLE turn_journal_heads IS
    'CAS checkpoint and exact accepted-turn aggregate for the canonical append-only journal.';
COMMENT ON TABLE turn_journal_events IS
    'Canonical gapless turn lifecycle journal; payload columns are validated against the envelope.';
COMMENT ON TABLE turn_journal_cursor_tombstones IS
    'Bounded 410/Gone cursor proof retained after eligible journal payload retention.';
COMMENT ON TABLE turn_journal_event_cursor_tombstones IS
    'Lightweight Last-Event-ID to retained journal cursor mapping for deterministic 410/Gone.';
COMMENT ON TABLE turn_journal_legacy_v1_backfill IS
    'Immutable V343 locator preserving V1 reads without inventing missing branch/turn coordinates.';
