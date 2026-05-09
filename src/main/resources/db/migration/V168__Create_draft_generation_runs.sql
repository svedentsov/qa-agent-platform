CREATE TABLE IF NOT EXISTS draft_generation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(120) NOT NULL DEFAULT 'test-case-draft-generator',
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    verdict VARCHAR(30),
    progress INTEGER NOT NULL DEFAULT 0,
    current_stage VARCHAR(80),
    requirement_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    settings_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    additional_context TEXT,
    compiled_source TEXT,
    raw_llm_response TEXT,
    extracted_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    quality_report_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    metrics_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    draft_items_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    test_case_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    error_message TEXT,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    created_by VARCHAR(255) NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_draft_generation_runs_project_started
    ON draft_generation_runs(project_id, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_draft_generation_runs_agent_started
    ON draft_generation_runs(agent_name, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_draft_generation_runs_status
    ON draft_generation_runs(status);
