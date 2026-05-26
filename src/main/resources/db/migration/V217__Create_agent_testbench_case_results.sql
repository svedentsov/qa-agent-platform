CREATE TABLE IF NOT EXISTS agent_testbench_case_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agent_testbench_runs(id) ON DELETE CASCADE,
    case_key VARCHAR(180) NOT NULL,
    title TEXT,
    status VARCHAR(32),
    score DOUBLE PRECISION,
    latency_ms DOUBLE PRECISION,
    cost_usd DOUBLE PRECISION,
    request_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    response_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(run_id, case_key)
);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_case_results_run_order
    ON agent_testbench_case_results(run_id, sort_order, case_key);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_case_results_status
    ON agent_testbench_case_results(run_id, status);
