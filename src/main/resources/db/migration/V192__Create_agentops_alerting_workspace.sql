CREATE TABLE IF NOT EXISTS agentops_escalation_chains (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(180) NOT NULL,
    description TEXT,
    owner_team VARCHAR(160),
    primary_channel VARCHAR(160),
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(255),
    updated_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_escalation_chains_primary
    ON agentops_escalation_chains(is_primary)
    WHERE is_primary;

CREATE INDEX IF NOT EXISTS idx_agentops_escalation_chains_active
    ON agentops_escalation_chains(is_active, updated_at DESC);

CREATE TABLE IF NOT EXISTS agentops_escalation_steps (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    chain_id UUID NOT NULL REFERENCES agentops_escalation_chains(id) ON DELETE CASCADE,
    step_number INTEGER NOT NULL,
    title VARCHAR(180) NOT NULL,
    target_type VARCHAR(40) NOT NULL DEFAULT 'channel',
    target VARCHAR(180),
    wait_minutes INTEGER NOT NULL DEFAULT 0,
    action_type VARCHAR(80) NOT NULL DEFAULT 'notify',
    is_terminal BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_escalation_steps_chain_step UNIQUE (chain_id, step_number)
);

CREATE INDEX IF NOT EXISTS idx_agentops_escalation_steps_chain
    ON agentops_escalation_steps(chain_id, sort_order, step_number);

CREATE TABLE IF NOT EXISTS agentops_alert_rule_metadata (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    source_type VARCHAR(40) NOT NULL,
    source_rule_id UUID,
    source_code VARCHAR(160),
    display_name VARCHAR(220) NOT NULL,
    description TEXT,
    condition_label TEXT,
    severity VARCHAR(40) NOT NULL DEFAULT 'warning',
    routing_target VARCHAR(180),
    confirmation_required BOOLEAN NOT NULL DEFAULT FALSE,
    escalation_delay_minutes INTEGER NOT NULL DEFAULT 30,
    escalation_chain_id UUID REFERENCES agentops_escalation_chains(id) ON DELETE SET NULL,
    owner_team VARCHAR(160),
    notification_channels JSONB NOT NULL DEFAULT '[]'::jsonb,
    action_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(255),
    updated_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_alert_rule_metadata_source_rule
    ON agentops_alert_rule_metadata(source_type, source_rule_id)
    WHERE source_rule_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_alert_rule_metadata_source_code
    ON agentops_alert_rule_metadata(source_type, source_code)
    WHERE source_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_alert_rule_metadata_project
    ON agentops_alert_rule_metadata(project_id, is_active, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_alert_rule_metadata_chain
    ON agentops_alert_rule_metadata(escalation_chain_id);

CREATE TABLE IF NOT EXISTS agentops_alert_event_actions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_id UUID NOT NULL REFERENCES agent_alerts(id) ON DELETE CASCADE,
    action_type VARCHAR(80) NOT NULL,
    action_status VARCHAR(40) NOT NULL DEFAULT 'completed',
    actor VARCHAR(255),
    comment TEXT,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_alert_event_actions_alert
    ON agentops_alert_event_actions(alert_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_alert_event_actions_type
    ON agentops_alert_event_actions(action_type, created_at DESC);
