CREATE TABLE IF NOT EXISTS knowledge_decomposition_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID REFERENCES knowledge_decomposition_runs(id) ON DELETE CASCADE,
    action_type VARCHAR(100) NOT NULL,
    actor VARCHAR(255),
    target_type VARCHAR(80),
    target_id UUID,
    summary TEXT,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_audit_run
    ON knowledge_decomposition_audit_logs(run_id, created_at ASC)
    WHERE run_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_audit_action
    ON knowledge_decomposition_audit_logs(action_type, created_at DESC);

COMMENT ON TABLE knowledge_decomposition_audit_logs IS 'Dedicated audit log for analytics decomposition constructor actions: preview, review, merge/split, generation and persist.';
