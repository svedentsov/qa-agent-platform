CREATE TABLE IF NOT EXISTS agent_runtime_trajectories
(
    id                     UUID PRIMARY KEY,
    session_id             UUID                     NOT NULL,
    user_message_id        UUID,
    assistant_message_id   UUID                     NOT NULL UNIQUE,
    task_id                UUID,
    interaction_mode       VARCHAR(40),
    status                 VARCHAR(40)              NOT NULL,
    event_count            INTEGER                  NOT NULL DEFAULT 0,
    final_event            VARCHAR(160),
    contains_error         BOOLEAN                  NOT NULL DEFAULT FALSE,
    user_content_hash      VARCHAR(64),
    assistant_content_hash VARCHAR(64),
    trace_json             JSONB                    NOT NULL DEFAULT '[]'::jsonb,
    replay_fixture_json    JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    eval_summary_json      JSONB                    NOT NULL DEFAULT '{}'::jsonb,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_runtime_trajectories_status'
    ) THEN
        ALTER TABLE agent_runtime_trajectories
            ADD CONSTRAINT chk_agent_runtime_trajectories_status
            CHECK (status IN ('COMPLETED', 'FAILED', 'FALLBACK', 'PENDING_APPROVAL', 'RECOVERABLE_FAILURE')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_trajectories_session_created
    ON agent_runtime_trajectories (session_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_trajectories_task
    ON agent_runtime_trajectories (task_id)
    WHERE task_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_trajectories_status
    ON agent_runtime_trajectories (status, created_at DESC);

COMMENT ON TABLE agent_runtime_trajectories IS 'Redacted durable agent runtime trajectories for replay, eval fixtures, and debugging.';
COMMENT ON COLUMN agent_runtime_trajectories.trace_json IS 'Trace-safe workflow events; raw prompts, secrets, and observation content must be redacted.';
COMMENT ON COLUMN agent_runtime_trajectories.replay_fixture_json IS 'Minimal replay fixture metadata with hashes/lengths, event names, and terminal status.';
COMMENT ON COLUMN agent_runtime_trajectories.eval_summary_json IS 'Deterministic trajectory quality summary for regression/eval gates.';
