CREATE TABLE IF NOT EXISTS agent_testbench_scenario_approval_check_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scenario_id UUID NOT NULL REFERENCES agent_testbench_scenarios(id) ON DELETE CASCADE,
    item_code VARCHAR(96) NOT NULL,
    label VARCHAR(255) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT TRUE,
    checked BOOLEAN NOT NULL DEFAULT FALSE,
    checked_by VARCHAR(255),
    checked_at TIMESTAMPTZ,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agent_testbench_scenario_check_item UNIQUE (scenario_id, item_code)
);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_scenario_check_items_scenario
    ON agent_testbench_scenario_approval_check_items(scenario_id, sort_order);
