CREATE TABLE IF NOT EXISTS agent_turn_commits (
    turn_id UUID NOT NULL,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    task_id UUID NOT NULL,
    assistant_message_id UUID NOT NULL UNIQUE,
    outcome VARCHAR(40) NOT NULL,
    evidence_manifest_hash VARCHAR(64) NOT NULL,
    committed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_agent_turn_commit PRIMARY KEY (branch_id, turn_id),
    CONSTRAINT chk_agent_turn_commit_outcome CHECK (outcome IN (
        'SUCCEEDED', 'SKIPPED', 'BLOCKED', 'PARTIAL', 'PENDING_APPROVAL',
        'CONTROLLED_STOP', 'PROVIDER_ERROR', 'BUDGET_EXHAUSTED', 'TIMED_OUT', 'CANCELLED', 'FAILED'
    )),
    CONSTRAINT fk_agent_turn_commit_user FOREIGN KEY (session_id, turn_id)
        REFERENCES chat_messages(session_id, id),
    CONSTRAINT fk_agent_turn_commit_assistant FOREIGN KEY (assistant_message_id)
        REFERENCES chat_messages(id)
);

CREATE TABLE IF NOT EXISTS agent_turn_commit_outbox (
    event_id UUID PRIMARY KEY,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    payload_json JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    CONSTRAINT uq_agent_turn_outbox_branch_turn UNIQUE (branch_id, turn_id),
    CONSTRAINT fk_agent_turn_outbox_commit FOREIGN KEY (branch_id, turn_id)
        REFERENCES agent_turn_commits(branch_id, turn_id) ON DELETE RESTRICT,
    CONSTRAINT chk_agent_turn_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'DEAD_LETTER')),
    CONSTRAINT chk_agent_turn_outbox_payload_object CHECK (jsonb_typeof(payload_json) = 'object')
);

CREATE INDEX IF NOT EXISTS idx_agent_turn_commit_outbox_pending
    ON agent_turn_commit_outbox(created_at, event_id)
    WHERE status = 'PENDING';

CREATE OR REPLACE FUNCTION validate_agent_turn_commit_coordinates()
RETURNS trigger AS $$
DECLARE
    user_role VARCHAR(50);
    assistant_role VARCHAR(50);
    assistant_session UUID;
    assistant_branch UUID;
    assistant_turn UUID;
    assistant_task UUID;
BEGIN
    SELECT role INTO user_role FROM chat_messages
     WHERE id = NEW.turn_id AND session_id = NEW.session_id;
    SELECT role, session_id, branch_id, turn_id, task_id
      INTO assistant_role, assistant_session, assistant_branch, assistant_turn, assistant_task
      FROM chat_messages WHERE id = NEW.assistant_message_id;
    IF user_role IS DISTINCT FROM 'USER'
       OR assistant_role IS DISTINCT FROM 'ASSISTANT'
       OR assistant_session IS DISTINCT FROM NEW.session_id
       OR assistant_branch IS DISTINCT FROM NEW.branch_id
       OR assistant_turn IS DISTINCT FROM NEW.turn_id
       OR assistant_task IS DISTINCT FROM NEW.task_id THEN
        RAISE EXCEPTION 'turn commit coordinates do not match accepted user and assistant messages';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_agent_turn_commit_coordinates ON agent_turn_commits;
CREATE TRIGGER trg_validate_agent_turn_commit_coordinates
    BEFORE INSERT OR UPDATE ON agent_turn_commits
    FOR EACH ROW EXECUTE FUNCTION validate_agent_turn_commit_coordinates();

COMMENT ON TABLE agent_turn_commits IS
    'Canonical atomic outcome for one accepted user turn on one durable branch and its committed assistant/evidence manifest.';
COMMENT ON TABLE agent_turn_commit_outbox IS
    'Transactional outbox row created in the same transaction as assistant, evidence links, and canonical outcome.';
