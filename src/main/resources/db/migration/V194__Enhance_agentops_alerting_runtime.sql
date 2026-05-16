ALTER TABLE agent_alerts
    ADD COLUMN IF NOT EXISTS project_id UUID,
    ADD COLUMN IF NOT EXISTS model_version_id UUID,
    ADD COLUMN IF NOT EXISTS scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS run_id UUID,
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS source_rule_id UUID,
    ADD COLUMN IF NOT EXISTS source_code VARCHAR(160),
    ADD COLUMN IF NOT EXISTS routing_target VARCHAR(180),
    ADD COLUMN IF NOT EXISTS owner_team VARCHAR(160),
    ADD COLUMN IF NOT EXISTS assigned_to VARCHAR(255),
    ADD COLUMN IF NOT EXISTS resolved_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS escalation_chain_id UUID REFERENCES agentops_escalation_chains(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS escalation_step_number INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS next_escalation_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_escalated_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS escalation_completed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS snoozed_until TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS dedupe_key VARCHAR(600),
    ADD COLUMN IF NOT EXISTS notification_channels JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS action_codes JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE agentops_escalation_chains
    ADD COLUMN IF NOT EXISTS project_id UUID,
    ADD COLUMN IF NOT EXISTS model_version_id UUID;

CREATE INDEX IF NOT EXISTS idx_agent_alerts_project_status
    ON agent_alerts(project_id, status, triggered_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_alerts_scorecard
    ON agent_alerts(scorecard_id);

CREATE INDEX IF NOT EXISTS idx_agent_alerts_escalation_due
    ON agent_alerts(status, next_escalation_at)
    WHERE next_escalation_at IS NOT NULL
      AND escalation_completed = FALSE;

CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_alerts_open_dedupe
    ON agent_alerts(dedupe_key)
    WHERE dedupe_key IS NOT NULL
      AND status IN ('ACTIVE', 'ACKNOWLEDGED');

CREATE INDEX IF NOT EXISTS idx_agentops_escalation_chains_scope
    ON agentops_escalation_chains(project_id, model_version_id, is_active, is_primary);
