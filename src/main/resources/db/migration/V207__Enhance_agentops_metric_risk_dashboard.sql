ALTER TABLE agentops_recommendations
    ADD COLUMN IF NOT EXISTS due_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_comment TEXT,
    ADD COLUMN IF NOT EXISTS last_status_changed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS actual_impact JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE IF NOT EXISTS agentops_metric_notes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    metric_code TEXT NOT NULL,
    run_id UUID,
    scorecard_id UUID,
    note_type TEXT NOT NULL DEFAULT 'operator_note',
    body TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'open',
    created_by TEXT,
    updated_by TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_notes_metric_project
    ON agentops_metric_notes(metric_code, project_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_notes_run
    ON agentops_metric_notes(run_id)
    WHERE run_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_metric_notes_status
    ON agentops_metric_notes(status, updated_at DESC);

DROP TRIGGER IF EXISTS trg_agentops_metric_notes_updated_at ON agentops_metric_notes;
CREATE TRIGGER trg_agentops_metric_notes_updated_at
    BEFORE UPDATE ON agentops_metric_notes
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();
