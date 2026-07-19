CREATE TABLE assistant_event_streams
(
    stream_id          UUID PRIMARY KEY,
    command_id         UUID                     NOT NULL UNIQUE,
    session_id         UUID REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    owner_user_id      TEXT                     NOT NULL,
    request_fingerprint VARCHAR(64)             NOT NULL,
    status             VARCHAR(40)              NOT NULL DEFAULT 'RUNNING',
    next_sequence      BIGINT                   NOT NULL DEFAULT 0,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    terminal_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_assistant_event_stream_status
        CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'PARTIAL', 'CANCELLED', 'PENDING_APPROVAL')),
    CONSTRAINT chk_assistant_event_stream_sequence CHECK (next_sequence >= 0),
    CONSTRAINT chk_assistant_event_stream_terminal CHECK (
        (status = 'RUNNING' AND terminal_at IS NULL)
        OR (status <> 'RUNNING' AND terminal_at IS NOT NULL)
    )
);

CREATE TABLE assistant_turn_event_journal
(
    event_id       UUID PRIMARY KEY,
    stream_id      UUID                     NOT NULL REFERENCES assistant_event_streams(stream_id) ON DELETE CASCADE,
    sequence       BIGINT                   NOT NULL,
    schema_version INTEGER                  NOT NULL,
    event_type     VARCHAR(80)              NOT NULL,
    provenance     VARCHAR(80)              NOT NULL,
    envelope_json  JSONB                    NOT NULL,
    envelope_hash  VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(envelope_json::text, 'sha256'), 'hex')
    ) STORED,
    terminal       BOOLEAN                  NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_assistant_turn_event_sequence UNIQUE (stream_id, sequence),
    CONSTRAINT chk_assistant_turn_event_schema CHECK (schema_version = 1),
    CONSTRAINT chk_assistant_turn_event_sequence CHECK (sequence >= 0),
    CONSTRAINT chk_assistant_turn_event_envelope CHECK (jsonb_typeof(envelope_json) = 'object')
);

CREATE INDEX idx_assistant_turn_event_journal_cursor
    ON assistant_turn_event_journal (stream_id, sequence);
CREATE INDEX idx_assistant_event_stream_owner_created
    ON assistant_event_streams (owner_user_id, created_at DESC);

CREATE OR REPLACE FUNCTION prevent_assistant_turn_event_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'assistant turn event journal is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_immutable_assistant_turn_event_journal
    BEFORE UPDATE OR DELETE ON assistant_turn_event_journal
    FOR EACH ROW EXECUTE FUNCTION prevent_assistant_turn_event_mutation();

COMMENT ON TABLE assistant_event_streams IS
    'Durable ownership and terminal state for versioned assistant SSE streams.';
COMMENT ON TABLE assistant_turn_event_journal IS
    'Append-only ordered envelopes used for SSE replay by Last-Event-ID.';
