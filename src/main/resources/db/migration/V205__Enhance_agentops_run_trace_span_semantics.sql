ALTER TABLE agentops_run_trace_events
    ADD COLUMN IF NOT EXISTS trace_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS span_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS parent_span_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS span_kind VARCHAR(40) NOT NULL DEFAULT 'TASK',
    ADD COLUMN IF NOT EXISTS scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS scenario_id UUID REFERENCES agentops_package_scenarios(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS model_version_id UUID REFERENCES agentops_evaluation_model_versions(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS agent_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS provider VARCHAR(120),
    ADD COLUMN IF NOT EXISTS model_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS prompt_version_id VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tool_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS input_tokens INTEGER,
    ADD COLUMN IF NOT EXISTS output_tokens INTEGER,
    ADD COLUMN IF NOT EXISTS cost_usd NUMERIC(18, 6),
    ADD COLUMN IF NOT EXISTS error_type VARCHAR(160),
    ADD COLUMN IF NOT EXISTS decision_reason TEXT,
    ADD COLUMN IF NOT EXISTS state_delta JSONB NOT NULL DEFAULT '{}'::jsonb;

UPDATE agentops_run_trace_events
SET trace_id = COALESCE(trace_id, run_id::text),
    span_id = COALESCE(span_id, id::text),
    parent_span_id = COALESCE(parent_span_id, parent_event_id::text),
    span_kind = COALESCE(NULLIF(span_kind, ''), CASE
        WHEN event_type ILIKE '%tool%' THEN 'TOOL'
        WHEN event_type ILIKE '%score%' OR event_type ILIKE '%eval%' THEN 'EVALUATOR'
        WHEN event_type ILIKE '%agent%' THEN 'AGENT'
        WHEN event_type ILIKE '%retrieval%' OR event_type ILIKE '%knowledge%' THEN 'RETRIEVAL'
        WHEN event_type ILIKE '%guard%' OR event_type ILIKE '%policy%' THEN 'GUARDRAIL'
        ELSE 'TASK'
    END),
    tool_name = COALESCE(tool_name, NULLIF(payload->>'toolName', ''), NULLIF(payload->>'tool_name', ''), NULLIF(payload->>'tool', '')),
    agent_name = COALESCE(agent_name, NULLIF(payload->>'agentName', ''), NULLIF(payload->>'agent_name', '')),
    provider = COALESCE(provider, NULLIF(payload->>'provider', ''), NULLIF(payload#>>'{llm,provider}', '')),
    model_name = COALESCE(model_name, NULLIF(payload->>'modelName', ''), NULLIF(payload->>'model_name', ''), NULLIF(payload#>>'{llm,model}', '')),
    prompt_version_id = COALESCE(prompt_version_id, NULLIF(payload->>'promptVersionId', ''), NULLIF(payload->>'prompt_version_id', '')),
    error_type = COALESCE(error_type, NULLIF(payload->>'errorType', ''), NULLIF(payload->>'error_type', '')),
    decision_reason = COALESCE(decision_reason, NULLIF(payload->>'decisionReason', ''), NULLIF(payload->>'decision_reason', ''))
WHERE trace_id IS NULL
   OR span_id IS NULL
   OR parent_span_id IS NULL
   OR tool_name IS NULL
   OR agent_name IS NULL
   OR provider IS NULL
   OR model_name IS NULL
   OR prompt_version_id IS NULL
   OR error_type IS NULL
   OR decision_reason IS NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_trace_span
    ON agentops_run_trace_events(trace_id, span_id);

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_prompt_version
    ON agentops_run_trace_events(prompt_version_id, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_model_version
    ON agentops_run_trace_events(model_version_id, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_scenario
    ON agentops_run_trace_events(scenario_id, started_at DESC);
