CREATE TABLE IF NOT EXISTS conversation_projection_outbox (
    event_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_key VARCHAR(180) NOT NULL UNIQUE,
    event_type VARCHAR(80) NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    user_message_id UUID NOT NULL,
    assistant_message_id UUID,
    task_id UUID,
    payload_json JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    claimed_by VARCHAR(160),
    claim_token UUID,
    claimed_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 8,
    last_error_code VARCHAR(80),
    last_error_message VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    dead_lettered_at TIMESTAMPTZ,
    optimistic_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_conversation_projection_event_type CHECK (
        event_type IN ('USER_TURN_ACCEPTED_V1', 'ASSISTANT_TURN_COMMITTED_V1')
    ),
    CONSTRAINT chk_conversation_projection_schema_version CHECK (schema_version = 1),
    CONSTRAINT chk_conversation_projection_status CHECK (
        status IN ('PENDING', 'CLAIMED', 'RETRY_WAIT', 'PUBLISHED', 'DEAD_LETTER')
    ),
    CONSTRAINT chk_conversation_projection_attempts CHECK (
        max_attempts BETWEEN 1 AND 100 AND attempt_count BETWEEN 0 AND max_attempts
    ),
    CONSTRAINT chk_conversation_projection_payload CHECK (
        jsonb_typeof(payload_json) = 'object'
        AND payload_json ->> 'eventType' = event_type
        AND (payload_json ->> 'schemaVersion')::INTEGER = schema_version
    ),
    CONSTRAINT chk_conversation_projection_message_shape CHECK (
        (event_type = 'USER_TURN_ACCEPTED_V1' AND assistant_message_id IS NULL)
        OR (event_type = 'ASSISTANT_TURN_COMMITTED_V1' AND assistant_message_id IS NOT NULL)
    ),
    CONSTRAINT chk_conversation_projection_claim_shape CHECK (
        (status = 'CLAIMED'
            AND claimed_by IS NOT NULL
            AND claim_token IS NOT NULL
            AND claimed_at IS NOT NULL
            AND lease_expires_at > claimed_at)
        OR (status <> 'CLAIMED'
            AND claimed_by IS NULL
            AND claim_token IS NULL
            AND claimed_at IS NULL
            AND lease_expires_at IS NULL)
    ),
    CONSTRAINT chk_conversation_projection_terminal_times CHECK (
        (status = 'PUBLISHED') = (published_at IS NOT NULL)
        AND (status = 'DEAD_LETTER') = (dead_lettered_at IS NOT NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_conversation_projection_available
    ON conversation_projection_outbox(available_at, created_at, event_id)
    WHERE status IN ('PENDING', 'RETRY_WAIT');

CREATE INDEX IF NOT EXISTS idx_conversation_projection_expired_claim
    ON conversation_projection_outbox(lease_expires_at, event_id)
    WHERE status = 'CLAIMED';

CREATE INDEX IF NOT EXISTS idx_conversation_projection_dead_letter
    ON conversation_projection_outbox(dead_lettered_at, event_type)
    WHERE status = 'DEAD_LETTER';

CREATE TABLE IF NOT EXISTS conversation_projection_inbox (
    event_id UUID NOT NULL REFERENCES conversation_projection_outbox(event_id) ON DELETE CASCADE,
    consumer_name VARCHAR(160) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PROCESSING',
    claim_token UUID,
    claimed_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 1,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_conversation_projection_inbox PRIMARY KEY (event_id, consumer_name),
    CONSTRAINT chk_conversation_projection_inbox_status CHECK (status IN ('PROCESSING', 'COMPLETED')),
    CONSTRAINT chk_conversation_projection_inbox_attempts CHECK (attempt_count >= 1),
    CONSTRAINT chk_conversation_projection_inbox_shape CHECK (
        (status = 'PROCESSING'
            AND claim_token IS NOT NULL
            AND claimed_at IS NOT NULL
            AND lease_expires_at > claimed_at
            AND completed_at IS NULL)
        OR (status = 'COMPLETED'
            AND claim_token IS NULL
            AND claimed_at IS NULL
            AND lease_expires_at IS NULL
            AND completed_at IS NOT NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_conversation_projection_inbox_expired
    ON conversation_projection_inbox(lease_expires_at, event_id, consumer_name)
    WHERE status = 'PROCESSING';

CREATE OR REPLACE FUNCTION enqueue_user_turn_accepted_projection()
RETURNS trigger AS $$
BEGIN
    IF NEW.role = 'USER'
       AND NEW.session_id IS NOT NULL
       AND NEW.branch_id IS NOT NULL
       AND NEW.turn_id = NEW.id THEN
        INSERT INTO conversation_projection_outbox (
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, task_id, payload_json, created_at, updated_at
        ) VALUES (
            'USER_TURN_ACCEPTED_V1:' || NEW.id,
            'USER_TURN_ACCEPTED_V1',
            NEW.session_id,
            NEW.branch_id,
            NEW.turn_id,
            NEW.id,
            NEW.task_id,
            jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'USER_TURN_ACCEPTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.id,
                'taskId', NEW.task_id
            ),
            COALESCE(NEW.created_at, now()),
            now()
        ) ON CONFLICT (event_key) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_enqueue_user_turn_accepted_projection ON chat_messages;
CREATE TRIGGER trg_enqueue_user_turn_accepted_projection
    AFTER INSERT ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION enqueue_user_turn_accepted_projection();

CREATE OR REPLACE FUNCTION enqueue_assistant_message_committed_projection()
RETURNS trigger AS $$
BEGIN
    IF NEW.role = 'ASSISTANT'
       AND NEW.session_id IS NOT NULL
       AND NEW.branch_id IS NOT NULL
       AND NEW.turn_id IS NOT NULL THEN
        INSERT INTO conversation_projection_outbox (
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, assistant_message_id, task_id, payload_json, created_at, updated_at
        ) VALUES (
            'ASSISTANT_TURN_COMMITTED_V1:' || NEW.id,
            'ASSISTANT_TURN_COMMITTED_V1',
            NEW.session_id,
            NEW.branch_id,
            NEW.turn_id,
            NEW.turn_id,
            NEW.id,
            NEW.task_id,
            jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'ASSISTANT_TURN_COMMITTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.turn_id,
                'assistantMessageId', NEW.id,
                'taskId', NEW.task_id
            ),
            COALESCE(NEW.created_at, now()),
            now()
        ) ON CONFLICT (event_key) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_enqueue_assistant_message_committed_projection ON chat_messages;
CREATE TRIGGER trg_enqueue_assistant_message_committed_projection
    AFTER INSERT ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION enqueue_assistant_message_committed_projection();

CREATE OR REPLACE FUNCTION enqueue_assistant_turn_committed_projection()
RETURNS trigger AS $$
BEGIN
    INSERT INTO conversation_projection_outbox (
        event_key, event_type, session_id, branch_id, turn_id,
        user_message_id, assistant_message_id, task_id, payload_json, created_at, updated_at
    ) VALUES (
        'ASSISTANT_TURN_COMMITTED_V1:' || NEW.assistant_message_id,
        'ASSISTANT_TURN_COMMITTED_V1',
        NEW.session_id,
        NEW.branch_id,
        NEW.turn_id,
        NEW.turn_id,
        NEW.assistant_message_id,
        NEW.task_id,
        jsonb_build_object(
            'schemaVersion', 1,
            'eventType', 'ASSISTANT_TURN_COMMITTED_V1',
            'sessionId', NEW.session_id,
            'branchId', NEW.branch_id,
            'turnId', NEW.turn_id,
            'userMessageId', NEW.turn_id,
            'assistantMessageId', NEW.assistant_message_id,
            'taskId', NEW.task_id,
            'outcome', NEW.outcome,
            'evidenceManifestHash', NEW.evidence_manifest_hash
        ),
        NEW.committed_at,
        now()
    ) ON CONFLICT (event_key) DO UPDATE
        SET payload_json = conversation_projection_outbox.payload_json || jsonb_build_object(
                'outcome', NEW.outcome,
                'evidenceManifestHash', NEW.evidence_manifest_hash
            ),
            task_id = COALESCE(conversation_projection_outbox.task_id, NEW.task_id),
            updated_at = now()
        WHERE conversation_projection_outbox.event_type = 'ASSISTANT_TURN_COMMITTED_V1'
          AND conversation_projection_outbox.session_id = NEW.session_id
          AND conversation_projection_outbox.branch_id = NEW.branch_id
          AND conversation_projection_outbox.turn_id = NEW.turn_id
          AND conversation_projection_outbox.user_message_id = NEW.turn_id
          AND conversation_projection_outbox.assistant_message_id = NEW.assistant_message_id;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_enqueue_assistant_turn_committed_projection ON agent_turn_commits;
CREATE TRIGGER trg_enqueue_assistant_turn_committed_projection
    AFTER INSERT ON agent_turn_commits
    FOR EACH ROW EXECUTE FUNCTION enqueue_assistant_turn_committed_projection();

-- Backfill the committed-turn boundary only. Historical chat rows that never reached a canonical
-- commit are intentionally not projected during migration.
INSERT INTO conversation_projection_outbox (
    event_key, event_type, session_id, branch_id, turn_id,
    user_message_id, task_id, payload_json, created_at, updated_at
)
SELECT
    'USER_TURN_ACCEPTED_V1:' || turn_commit.turn_id,
    'USER_TURN_ACCEPTED_V1',
    turn_commit.session_id,
    turn_commit.branch_id,
    turn_commit.turn_id,
    turn_commit.turn_id,
    turn_commit.task_id,
    jsonb_build_object(
        'schemaVersion', 1,
        'eventType', 'USER_TURN_ACCEPTED_V1',
        'sessionId', turn_commit.session_id,
        'branchId', turn_commit.branch_id,
        'turnId', turn_commit.turn_id,
        'userMessageId', turn_commit.turn_id,
        'taskId', turn_commit.task_id
    ),
    turn_commit.committed_at,
    now()
FROM agent_turn_commits turn_commit
ON CONFLICT (event_key) DO NOTHING;

INSERT INTO conversation_projection_outbox (
    event_key, event_type, session_id, branch_id, turn_id,
    user_message_id, assistant_message_id, task_id, payload_json, created_at, updated_at
)
SELECT
    'ASSISTANT_TURN_COMMITTED_V1:' || turn_commit.assistant_message_id,
    'ASSISTANT_TURN_COMMITTED_V1',
    turn_commit.session_id,
    turn_commit.branch_id,
    turn_commit.turn_id,
    turn_commit.turn_id,
    turn_commit.assistant_message_id,
    turn_commit.task_id,
    jsonb_build_object(
        'schemaVersion', 1,
        'eventType', 'ASSISTANT_TURN_COMMITTED_V1',
        'sessionId', turn_commit.session_id,
        'branchId', turn_commit.branch_id,
        'turnId', turn_commit.turn_id,
        'userMessageId', turn_commit.turn_id,
        'assistantMessageId', turn_commit.assistant_message_id,
        'taskId', turn_commit.task_id,
        'outcome', turn_commit.outcome,
        'evidenceManifestHash', turn_commit.evidence_manifest_hash
    ),
    turn_commit.committed_at,
    now()
FROM agent_turn_commits turn_commit
ON CONFLICT (event_key) DO NOTHING;

COMMENT ON TABLE conversation_projection_outbox IS
    'Versioned durable post-commit events for conversation projections, delivered at least once.';
COMMENT ON TABLE conversation_projection_inbox IS
    'Per-consumer idempotency ledger keyed by event_id and consumer_name.';
