ALTER TABLE agentops_raw_signals
    ADD COLUMN IF NOT EXISTS signal_type VARCHAR(40) NOT NULL DEFAULT 'raw',
    ADD COLUMN IF NOT EXISTS status VARCHAR(40) NOT NULL DEFAULT 'active',
    ADD COLUMN IF NOT EXISTS formula TEXT,
    ADD COLUMN IF NOT EXISTS formula_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS source_signal_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS quality_thresholds JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS volume_24h BIGINT,
    ADD COLUMN IF NOT EXISTS volume_7d_avg BIGINT,
    ADD COLUMN IF NOT EXISTS volume_delta_percent NUMERIC(12, 4),
    ADD COLUMN IF NOT EXISTS changed_by VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_signal_type
    ON agentops_raw_signals(signal_type);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_status
    ON agentops_raw_signals(status);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_source_codes_gin
    ON agentops_raw_signals USING GIN(source_signal_codes);

UPDATE agentops_raw_signals
SET
    signal_type = COALESCE(NULLIF(signal_type, ''), 'raw'),
    status = COALESCE(NULLIF(status, ''), 'active'),
    formula_config = COALESCE(formula_config, '{}'::jsonb),
    source_signal_codes = COALESCE(source_signal_codes, '[]'::jsonb),
    quality_thresholds = CASE
        WHEN quality_thresholds IS NULL OR quality_thresholds = '{}'::jsonb THEN
            '{
              "missingRateWarning": 0.0002,
              "missingRateCritical": 0.0050,
              "freshnessWarningSeconds": 300,
              "freshnessCriticalSeconds": 900,
              "volumeDeltaWarningPercent": 20
            }'::jsonb
        ELSE quality_thresholds
    END,
    volume_24h = COALESCE(volume_24h, GREATEST(COALESCE(volume_7d, 0) / 7, 0)),
    volume_7d_avg = COALESCE(volume_7d_avg, GREATEST(COALESCE(volume_7d, 0) / 7, 0))
WHERE signal_type IS NULL
   OR status IS NULL
   OR quality_thresholds IS NULL
   OR quality_thresholds = '{}'::jsonb
   OR volume_24h IS NULL
   OR volume_7d_avg IS NULL;

UPDATE agentops_raw_signals
SET
    quality_status = 'good',
    missing_rate = 0.0005,
    volume_delta_percent = -23.0000,
    volume_24h = GREATEST(COALESCE(volume_7d_avg, 0) * 77 / 100, 1),
    updated_at = NOW()
WHERE code = 'prompt_tokens';

WITH derived_signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, sample_values,
    quality_status, missing_rate, freshness_seconds, volume_7d, duplicate_rate,
    volume_delta_percent, formula, formula_config
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000021'::uuid, 'total_tokens', 'Total Tokens', 'tokens', 'llm_telemetry', 'integer', 'tokens', 'per_run', TRUE,
     'Total LLM token count for a run.', 'data-eng', '["GenAI","Cost"]'::jsonb, '[]'::jsonb, '["prompt_tokens","completion_tokens"]'::jsonb,
     '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":2000},{"runId":"run_01HZ7KST2","agentId":"agent_sales_v2","value":1404}]'::jsonb,
     'good', 0.0006, 60, 15000000, 0.0001, -5.0000, 'prompt_tokens + completion_tokens', '{"operator":"sum","inputs":["prompt_tokens","completion_tokens"]}'::jsonb),
    ('60000000-0000-0000-0000-000000000022'::uuid, 'cost_per_1k_tokens', 'Cost Per 1k Tokens', 'cost', 'billing_records', 'decimal', 'usd', 'per_run', TRUE,
     'Cost normalized by one thousand tokens.', 'finops', '["FinOps","GenAI"]'::jsonb, '[]'::jsonb, '["total_cost_usd","total_tokens"]'::jsonb,
     '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0.0205}]'::jsonb,
     'good', 0.0010, 120, 9600000, 0.0002, 3.0000, '(total_cost_usd / total_tokens) * 1000', '{"operator":"ratio_per_1000","numerator":"total_cost_usd","denominator":"total_tokens"}'::jsonb),
    ('60000000-0000-0000-0000-000000000023'::uuid, 'latency_sec', 'Latency Seconds', 'performance', 'llm_telemetry', 'decimal', 'sec', 'per_run', TRUE,
     'End-to-end run latency in seconds.', 'sre', '["Perf","UX"]'::jsonb, '[]'::jsonb, '["latency_ms"]'::jsonb,
     '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0.842}]'::jsonb,
     'good', 0.0008, 60, 15100000, 0.0001, 1.5000, 'latency_ms / 1000', '{"operator":"divide","input":"latency_ms","by":1000}'::jsonb),
    ('60000000-0000-0000-0000-000000000024'::uuid, 'timeout_rate', 'Timeout Rate', 'tooling', 'tool_execution_traces', 'decimal', 'ratio', 'per_run', TRUE,
     'Share of runs with at least one timeout.', 'sre', '["Reliability","UX"]'::jsonb, '[]'::jsonb, '["timeout_count"]'::jsonb,
     '[{"runId":"run_01HZ7KST5","agentId":"agent_support_v1","value":1.0}]'::jsonb,
     'attention', 0.0034, 120, 8200000, 0.0002, 11.0000, 'COUNT(timeout_count > 0) / COUNT(runs)', '{"operator":"rate","input":"timeout_count","condition":">0"}'::jsonb),
    ('60000000-0000-0000-0000-000000000025'::uuid, 'retry_rate', 'Retry Rate', 'tooling', 'tool_execution_traces', 'decimal', 'ratio', 'per_run', FALSE,
     'Share of runs that required retries.', 'sre', '["Reliability","Efficiency"]'::jsonb, '[]'::jsonb, '["retry_count"]'::jsonb,
     '[{"runId":"run_01HZ7KST3","agentId":"agent_support_v1","value":1.0}]'::jsonb,
     'good', 0.0007, 60, 7900000, 0.0002, -2.0000, 'COUNT(retry_count > 0) / COUNT(runs)', '{"operator":"rate","input":"retry_count","condition":">0"}'::jsonb),
    ('60000000-0000-0000-0000-000000000026'::uuid, 'scenario_pass_rate', 'Scenario Pass Rate', 'scenario', 'scenario_runner', 'decimal', 'ratio', 'per_scenario', TRUE,
     'Share of passed evaluation scenarios.', 'qa-team', '["Quality","Success"]'::jsonb, '[]'::jsonb, '["scenario_pass_flag"]'::jsonb,
     '[{"runId":"eval_01HZ7KST1","scenarioId":"payment_happy_path","value":1.0},{"runId":"eval_01HZ7KST2","scenarioId":"refund_edge_case","value":0.0}]'::jsonb,
     'good', 0.0005, 120, 6200000, 0.0001, 4.0000, 'SUM(scenario_pass_flag) / COUNT(scenarios)', '{"operator":"average","input":"scenario_pass_flag"}'::jsonb),
    ('60000000-0000-0000-0000-000000000027'::uuid, 'unsupported_claim_rate', 'Unsupported Claim Rate', 'model_response', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Share of claims unsupported by retrieved evidence.', 'ml-quality', '["Safety","Quality"]'::jsonb, '[]'::jsonb, '["unsupported_claim_count"]'::jsonb,
     '[{"runId":"run_01HZ7KST9","agentId":"agent_support_v1","value":0.25}]'::jsonb,
     'attention', 0.0042, 120, 4300000, 0.0004, 18.0000, 'unsupported_claim_count / COUNT(claims)', '{"operator":"rate","input":"unsupported_claim_count"}'::jsonb)
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, sample_values, quality_status,
    missing_rate, freshness_seconds, volume_7d, duplicate_rate, last_seen_at,
    signal_type, status, formula, formula_config, source_signal_codes,
    quality_thresholds, volume_24h, volume_7d_avg, volume_delta_percent, changed_by
)
SELECT
    derived_signal_seed.id,
    derived_signal_seed.code,
    derived_signal_seed.display_name,
    derived_signal_seed.category,
    agentops_signal_sources.id,
    derived_signal_seed.data_type,
    derived_signal_seed.unit,
    derived_signal_seed.frequency,
    derived_signal_seed.is_required,
    derived_signal_seed.description,
    derived_signal_seed.owner,
    derived_signal_seed.domains,
    derived_signal_seed.derived_signal_codes,
    derived_signal_seed.sample_values,
    derived_signal_seed.quality_status,
    derived_signal_seed.missing_rate,
    derived_signal_seed.freshness_seconds,
    derived_signal_seed.volume_7d,
    derived_signal_seed.duplicate_rate,
    NOW() - INTERVAL '1 minute',
    'derived',
    'active',
    derived_signal_seed.formula,
    derived_signal_seed.formula_config,
    derived_signal_seed.source_signal_codes,
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    GREATEST(derived_signal_seed.volume_7d / 7, 1),
    GREATEST(derived_signal_seed.volume_7d / 7, 1),
    derived_signal_seed.volume_delta_percent,
    'migration'
FROM derived_signal_seed
JOIN agentops_signal_sources ON agentops_signal_sources.code = derived_signal_seed.source_code
ON CONFLICT (code) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    category = EXCLUDED.category,
    source_id = EXCLUDED.source_id,
    data_type = EXCLUDED.data_type,
    unit = EXCLUDED.unit,
    frequency = EXCLUDED.frequency,
    is_required = EXCLUDED.is_required,
    description = EXCLUDED.description,
    owner = EXCLUDED.owner,
    domains = EXCLUDED.domains,
    derived_signal_codes = EXCLUDED.derived_signal_codes,
    sample_values = EXCLUDED.sample_values,
    quality_status = EXCLUDED.quality_status,
    missing_rate = EXCLUDED.missing_rate,
    freshness_seconds = EXCLUDED.freshness_seconds,
    volume_7d = EXCLUDED.volume_7d,
    duplicate_rate = EXCLUDED.duplicate_rate,
    last_seen_at = EXCLUDED.last_seen_at,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    source_signal_codes = EXCLUDED.source_signal_codes,
    quality_thresholds = EXCLUDED.quality_thresholds,
    volume_24h = EXCLUDED.volume_24h,
    volume_7d_avg = EXCLUDED.volume_7d_avg,
    volume_delta_percent = EXCLUDED.volume_delta_percent,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

WITH derived_metric_seed(signal_code, metric_code, role, confidence) AS (
    VALUES
    ('total_tokens', 'token_waste_rate', 'supporting', 0.900),
    ('cost_per_1k_tokens', 'cost_per_run_usd', 'supporting', 0.760),
    ('latency_sec', 'p95_latency_sec', 'supporting', 0.900),
    ('timeout_rate', 'timeout_rate', 'primary', 0.980),
    ('retry_rate', 'retry_rate', 'primary', 0.960),
    ('scenario_pass_rate', 'scenario_coverage', 'primary', 0.840),
    ('unsupported_claim_rate', 'unsupported_claim_rate', 'primary', 0.980)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    agentops_raw_signals.id,
    agentops_metric_definitions.id,
    derived_metric_seed.role,
    derived_metric_seed.confidence
FROM derived_metric_seed
JOIN agentops_raw_signals ON agentops_raw_signals.code = derived_metric_seed.signal_code
JOIN agentops_metric_definitions ON agentops_metric_definitions.code = derived_metric_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;

INSERT INTO agentops_signal_quality_events (
    source_id, event_type, severity, title, description, payload, detected_at
)
SELECT agentops_signal_sources.id, seed.event_type, seed.severity, seed.title, seed.description, seed.payload, seed.detected_at
FROM (
    VALUES
    ('llm_telemetry', 'volume_anomaly', 'medium', 'Prompt token volume dropped', 'prompt_tokens volume is 23% below the 7 day average.', '{"signalCode":"prompt_tokens","volumeDeltaPercent":-23.0}'::jsonb, NOW() - INTERVAL '24 minutes')
) AS seed(source_code, event_type, severity, title, description, payload, detected_at)
JOIN agentops_signal_sources ON agentops_signal_sources.code = seed.source_code
WHERE NOT EXISTS (
    SELECT 1
    FROM agentops_signal_quality_events existing
    WHERE existing.source_id = agentops_signal_sources.id
      AND existing.event_type = seed.event_type
      AND existing.payload->>'signalCode' = seed.payload->>'signalCode'
      AND existing.resolved_at IS NULL
);
