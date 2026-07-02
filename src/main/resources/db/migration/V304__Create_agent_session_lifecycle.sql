CREATE TABLE IF NOT EXISTS agent_session_lifecycle
(
    session_id UUID PRIMARY KEY,
    active_task_id UUID,
    status TEXT NOT NULL DEFAULT 'NEW',
    resume_reason TEXT,
    restart_count INTEGER NOT NULL DEFAULT 0,
    clean_shutdown_marker BOOLEAN NOT NULL DEFAULT TRUE,
    active_process_guard BOOLEAN NOT NULL DEFAULT FALSE,
    resume_pending BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_session_lifecycle_status'
    ) THEN
        ALTER TABLE agent_session_lifecycle
            ADD CONSTRAINT chk_agent_session_lifecycle_status
            CHECK (status IN ('NEW', 'RUNNING', 'RESUME_PENDING', 'SUSPENDED', 'COMPLETED', 'FAILED', 'CANCELLED')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_session_lifecycle_status_updated
    ON agent_session_lifecycle(status, updated_at DESC);

COMMENT ON TABLE agent_session_lifecycle IS 'Durable state for Hermes-like agent session lifecycle recovery after JVM restart.';
COMMENT ON COLUMN agent_session_lifecycle.clean_shutdown_marker IS 'False means the last runtime turn started but did not finish cleanly.';
COMMENT ON COLUMN agent_session_lifecycle.active_process_guard IS 'True means restart recovery must decide whether an active process can be resumed or must be suspended.';
