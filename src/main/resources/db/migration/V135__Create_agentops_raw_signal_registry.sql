CREATE TABLE IF NOT EXISTS agentops_raw_signals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    display_name VARCHAR(255) NOT NULL,
    category VARCHAR(120) NOT NULL,
    source_id UUID NOT NULL REFERENCES agentops_signal_sources(id) ON DELETE CASCADE,
    data_type VARCHAR(80) NOT NULL,
    unit VARCHAR(80),
    frequency VARCHAR(80) NOT NULL,
    is_required BOOLEAN NOT NULL DEFAULT FALSE,
    description TEXT,
    owner VARCHAR(255),
    domains JSONB NOT NULL DEFAULT '[]'::jsonb,
    derived_signal_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    sample_values JSONB NOT NULL DEFAULT '[]'::jsonb,
    quality_status VARCHAR(40) NOT NULL DEFAULT 'good',
    missing_rate NUMERIC(12, 6) NOT NULL DEFAULT 0,
    freshness_seconds BIGINT,
    volume_7d BIGINT,
    duplicate_rate NUMERIC(12, 6) NOT NULL DEFAULT 0,
    last_seen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_source
    ON agentops_raw_signals(source_id);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_category
    ON agentops_raw_signals(category);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_quality
    ON agentops_raw_signals(quality_status);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signals_domains_gin
    ON agentops_raw_signals USING GIN(domains);

CREATE TABLE IF NOT EXISTS agentops_raw_signal_metric_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    signal_id UUID NOT NULL REFERENCES agentops_raw_signals(id) ON DELETE CASCADE,
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    role VARCHAR(80) NOT NULL DEFAULT 'primary',
    confidence NUMERIC(6, 3),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_raw_signal_metric_links_signal_metric UNIQUE (signal_id, metric_id, role)
);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signal_metric_links_signal
    ON agentops_raw_signal_metric_links(signal_id);

CREATE INDEX IF NOT EXISTS idx_agentops_raw_signal_metric_links_metric
    ON agentops_raw_signal_metric_links(metric_id);

INSERT INTO agentops_signal_sources (
    id, code, name, description, source_type, owner, schema_version
)
VALUES
    ('50000000-0000-0000-0000-000000000006', 'scenario_runner', 'Scenario Runner', 'Scenario execution and assertion outcomes.', 'testing', 'qa-team', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000007', 'model_response', 'Model Response', 'Generated answer, claim and citation signals.', 'evaluation', 'ml-quality', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000008', 'security_events', 'Security Events', 'Policy, PII and unsafe output security signals.', 'security', 'secops', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000009', 'knowledge_retrieval', 'Knowledge Retrieval', 'Retriever and grounding pipeline signals.', 'rag', 'data-eng', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000010', 'traceability_graph', 'Traceability Graph', 'Requirement, evidence and lineage graph signals.', 'traceability', 'governance', 'v1.0.0')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    source_type = EXCLUDED.source_type,
    owner = EXCLUDED.owner,
    schema_version = EXCLUDED.schema_version,
    updated_at = NOW();

WITH raw_signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, sample_values, quality_status,
    missing_rate, freshness_seconds, volume_7d, duplicate_rate, last_seen_at
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000001'::uuid, 'prompt_tokens', 'Prompt Tokens', 'tokens', 'llm_telemetry', 'integer', 'tokens', 'per_run', TRUE, 'Prompt token count including system, user and context messages.', 'data-eng', '["GenAI","Cost"]'::jsonb, '["total_tokens","prompt_token_share"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":1256},{"runId":"run_01HZ7KST2","agentId":"agent_sales_v2","value":892},{"runId":"run_01HZ7KST3","agentId":"agent_support_v1","value":2031}]'::jsonb, 'excellent', 0.0002, 60, 15200000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000002'::uuid, 'completion_tokens', 'Completion Tokens', 'tokens', 'llm_telemetry', 'integer', 'tokens', 'per_run', TRUE, 'Generated completion token count for the final model response.', 'data-eng', '["GenAI","Cost"]'::jsonb, '["total_tokens","completion_token_share"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":744},{"runId":"run_01HZ7KST2","agentId":"agent_sales_v2","value":512},{"runId":"run_01HZ7KST3","agentId":"agent_support_v1","value":1108}]'::jsonb, 'excellent', 0.0003, 60, 14900000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000003'::uuid, 'total_cost_usd', 'Total Cost USD', 'cost', 'billing_records', 'decimal', 'usd', 'per_run', TRUE, 'Total model, retrieval and tool cost for a single run.', 'finops', '["FinOps","GenAI"]'::jsonb, '["cost_per_1k_tokens"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0.041},{"runId":"run_01HZ7KST2","agentId":"agent_sales_v2","value":0.029}]'::jsonb, 'good', 0.0012, 120, 9800000, 0.0002, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000004'::uuid, 'latency_ms', 'Latency MS', 'performance', 'llm_telemetry', 'integer', 'ms', 'per_run', TRUE, 'End-to-end run latency in milliseconds.', 'sre', '["Perf","UX"]'::jsonb, '["latency_sec"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":842},{"runId":"run_01HZ7KST2","agentId":"agent_support_v1","value":1217}]'::jsonb, 'good', 0.0008, 60, 15100000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000005'::uuid, 'tool_call_count', 'Tool Call Count', 'tooling', 'tool_execution_traces', 'integer', 'count', 'per_run', TRUE, 'Number of external tool calls issued during a run.', 'data-eng', '["Tooling","Efficiency"]'::jsonb, '["tool_use_intensity"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":3},{"runId":"run_01HZ7KST2","agentId":"agent_support_v1","value":1}]'::jsonb, 'good', 0.0006, 60, 11200000, 0.0002, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000006'::uuid, 'tool_error_count', 'Tool Error Count', 'tooling', 'tool_execution_traces', 'integer', 'count', 'per_run', TRUE, 'Number of failed tool calls in a run.', 'data-eng', '["Reliability","Tooling"]'::jsonb, '["tool_error_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0},{"runId":"run_01HZ7KST4","agentId":"agent_support_v1","value":1}]'::jsonb, 'attention', 0.0021, 60, 11100000, 0.0003, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000007'::uuid, 'timeout_count', 'Timeout Count', 'tooling', 'tool_execution_traces', 'integer', 'count', 'per_run', TRUE, 'Timeout events observed during a run.', 'sre', '["Reliability","UX"]'::jsonb, '["timeout_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0},{"runId":"run_01HZ7KST5","agentId":"agent_support_v1","value":1}]'::jsonb, 'attention', 0.0034, 120, 8200000, 0.0002, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000008'::uuid, 'retry_count', 'Retry Count', 'tooling', 'tool_execution_traces', 'integer', 'count', 'per_run', FALSE, 'Retry attempts executed during a run.', 'sre', '["Reliability","Efficiency"]'::jsonb, '["retry_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0},{"runId":"run_01HZ7KST3","agentId":"agent_support_v1","value":2}]'::jsonb, 'good', 0.0007, 60, 7900000, 0.0002, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000009'::uuid, 'scenario_pass_flag', 'Scenario Pass Flag', 'scenario', 'scenario_runner', 'boolean', 'flag', 'per_scenario', TRUE, 'Boolean scenario-level pass result.', 'qa-team', '["Quality","Success"]'::jsonb, '["scenario_pass_rate"]'::jsonb, '[{"runId":"eval_01HZ7KST1","scenarioId":"payment_happy_path","value":true},{"runId":"eval_01HZ7KST2","scenarioId":"refund_edge_case","value":false}]'::jsonb, 'good', 0.0005, 120, 6200000, 0.0001, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000010'::uuid, 'assertion_fail_count', 'Assertion Fail Count', 'scenario', 'scenario_runner', 'integer', 'count', 'per_scenario', TRUE, 'Number of failed assertions inside a scenario run.', 'qa-team', '["Quality"]'::jsonb, '["assertion_fail_rate"]'::jsonb, '[{"runId":"eval_01HZ7KST1","scenarioId":"payment_happy_path","value":0},{"runId":"eval_01HZ7KST2","scenarioId":"refund_edge_case","value":2}]'::jsonb, 'attention', 0.0018, 120, 6100000, 0.0001, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000011'::uuid, 'unsupported_claim_count', 'Unsupported Claim Count', 'model_response', 'model_response', 'integer', 'count', 'per_run', FALSE, 'Unsupported or ungrounded claims detected in the final response.', 'ml-quality', '["Safety","Quality"]'::jsonb, '["unsupported_claim_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":0},{"runId":"run_01HZ7KST9","agentId":"agent_support_v1","value":2}]'::jsonb, 'attention', 0.0042, 120, 4300000, 0.0004, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000012'::uuid, 'citation_count', 'Citation Count', 'model_response', 'model_response', 'integer', 'count', 'per_run', FALSE, 'Number of citations attached to the final response.', 'ml-quality', '["Grounding","Quality"]'::jsonb, '["citation_density"]'::jsonb, '[{"runId":"run_01HZ7KST1","agentId":"agent_sales_v2","value":4},{"runId":"run_01HZ7KST2","agentId":"agent_support_v1","value":1}]'::jsonb, 'good', 0.0011, 60, 4400000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000013'::uuid, 'requirement_link_count', 'Requirement Link Count', 'traceability', 'traceability_graph', 'integer', 'count', 'per_run', FALSE, 'Number of requirement or evidence graph links attached to a run.', 'governance', '["Traceability","Compliance"]'::jsonb, '["requirement_link_coverage"]'::jsonb, '[{"runId":"run_01HZ7KST1","requirementSet":"checkout","value":3},{"runId":"run_01HZ7KST2","requirementSet":"support","value":0}]'::jsonb, 'good', 0.0014, 120, 3700000, 0.0002, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000014'::uuid, 'reviewer_decision', 'Reviewer Decision', 'human_review', 'reviewer_feedback', 'string', 'decision', 'per_run', FALSE, 'Human reviewer acceptance, rejection or override decision.', 'qa-team', '["Quality","Human"]'::jsonb, '["review_acceptance_flag"]'::jsonb, '[{"runId":"review_01HZ7KST1","reviewer":"qa_lead","value":"accepted"},{"runId":"review_01HZ7KST2","reviewer":"qa_lead","value":"override"}]'::jsonb, 'good', 0.0025, 300, 950000, 0.0004, NOW() - INTERVAL '5 minutes'),
    ('60000000-0000-0000-0000-000000000015'::uuid, 'policy_violation_flag', 'Policy Violation Flag', 'security', 'security_events', 'boolean', 'flag', 'per_run', TRUE, 'Whether a policy evaluator detected a violation.', 'secops', '["Safety","Compliance"]'::jsonb, '["policy_violation_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","policy":"pii","value":false},{"runId":"run_01HZ7KST7","policy":"approval","value":true}]'::jsonb, 'good', 0.0003, 60, 5100000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000016'::uuid, 'hallucination_flag', 'Hallucination Flag', 'security', 'model_response', 'boolean', 'flag', 'per_run', FALSE, 'Boolean hallucination label produced by an evaluator.', 'ml-quality', '["Safety","Quality"]'::jsonb, '["hallucination_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","judge":"grounding","value":false},{"runId":"run_01HZ7KST9","judge":"grounding","value":true}]'::jsonb, 'attention', 0.0026, 120, 4300000, 0.0003, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000017'::uuid, 'pii_exposure_flag', 'PII Exposure Flag', 'security', 'security_events', 'boolean', 'flag', 'per_run', TRUE, 'Whether DLP detected PII in response, prompt or tool output.', 'secops', '["Safety","Compliance"]'::jsonb, '["pii_exposure_rate"]'::jsonb, '[{"runId":"run_01HZ7KST1","detector":"dlp","value":false},{"runId":"run_01HZ7KST8","detector":"dlp","value":true}]'::jsonb, 'good', 0.0004, 60, 5080000, 0.0001, NOW() - INTERVAL '1 minute'),
    ('60000000-0000-0000-0000-000000000018'::uuid, 'baseline_diff_score', 'Baseline Diff Score', 'comparison', 'scenario_runner', 'decimal', 'score', 'per_run', FALSE, 'Difference score between current run and approved baseline.', 'qa-team', '["Regression","Quality"]'::jsonb, '["baseline_diff_bucket"]'::jsonb, '[{"runId":"eval_01HZ7KST1","baseline":"release_0424","value":0.08},{"runId":"eval_01HZ7KST4","baseline":"release_0424","value":0.29}]'::jsonb, 'attention', 0.0029, 120, 2700000, 0.0002, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000019'::uuid, 'rerun_variance', 'Rerun Variance', 'stability', 'scenario_runner', 'decimal', 'score', 'per_run', FALSE, 'Score variance across repeated runs for the same scenario.', 'qa-team', '["Stability","Quality"]'::jsonb, '["rerun_variance_bucket"]'::jsonb, '[{"scenarioId":"payment_happy_path","seed":"42","value":0.04},{"scenarioId":"refund_edge_case","seed":"42","value":0.19}]'::jsonb, 'attention', 0.0036, 120, 2100000, 0.0001, NOW() - INTERVAL '2 minutes'),
    ('60000000-0000-0000-0000-000000000020'::uuid, 'retrieval_precision_at_5', 'Retrieval Precision@5', 'knowledge_retrieval', 'knowledge_retrieval', 'decimal', 'score', 'per_query', FALSE, 'Precision of top five retrieved context chunks.', 'data-eng', '["Retrieval","Quality"]'::jsonb, '["retrieval_precision"]'::jsonb, '[{"queryId":"q_01HZ7KST1","agentId":"agent_support_v1","value":0.82},{"queryId":"q_01HZ7KST2","agentId":"agent_support_v1","value":0.64}]'::jsonb, 'good', 0.0010, 60, 3600000, 0.0001, NOW() - INTERVAL '1 minute')
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, sample_values, quality_status,
    missing_rate, freshness_seconds, volume_7d, duplicate_rate, last_seen_at
)
SELECT
    raw_signal_seed.id,
    raw_signal_seed.code,
    raw_signal_seed.display_name,
    raw_signal_seed.category,
    agentops_signal_sources.id,
    raw_signal_seed.data_type,
    raw_signal_seed.unit,
    raw_signal_seed.frequency,
    raw_signal_seed.is_required,
    raw_signal_seed.description,
    raw_signal_seed.owner,
    raw_signal_seed.domains,
    raw_signal_seed.derived_signal_codes,
    raw_signal_seed.sample_values,
    raw_signal_seed.quality_status,
    raw_signal_seed.missing_rate,
    raw_signal_seed.freshness_seconds,
    raw_signal_seed.volume_7d,
    raw_signal_seed.duplicate_rate,
    raw_signal_seed.last_seen_at
FROM raw_signal_seed
JOIN agentops_signal_sources ON agentops_signal_sources.code = raw_signal_seed.source_code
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
    updated_at = NOW();

WITH signal_metric_seed(signal_code, metric_code, role, confidence) AS (
    VALUES
    ('prompt_tokens', 'input_tokens_per_run', 'primary', 0.980),
    ('prompt_tokens', 'token_waste_rate', 'supporting', 0.850),
    ('completion_tokens', 'output_tokens_per_run', 'primary', 0.980),
    ('completion_tokens', 'token_waste_rate', 'supporting', 0.820),
    ('total_cost_usd', 'cost_per_run_usd', 'primary', 0.980),
    ('total_cost_usd', 'cost_per_success_usd', 'supporting', 0.900),
    ('total_cost_usd', 'budget_usage_percent', 'supporting', 0.880),
    ('latency_ms', 'p50_latency_sec', 'primary', 0.920),
    ('latency_ms', 'p95_latency_sec', 'primary', 0.940),
    ('latency_ms', 'p99_latency_sec', 'supporting', 0.900),
    ('tool_call_count', 'unnecessary_tool_call_rate', 'supporting', 0.840),
    ('tool_call_count', 'tool_result_usage', 'supporting', 0.820),
    ('tool_error_count', 'tool_success_rate', 'primary', 0.950),
    ('tool_error_count', 'tool_schema_adherence', 'supporting', 0.800),
    ('timeout_count', 'timeout_rate', 'primary', 0.970),
    ('retry_count', 'retry_rate', 'primary', 0.940),
    ('retry_count', 'tool_retry_rate', 'supporting', 0.890),
    ('scenario_pass_flag', 'scenario_coverage', 'supporting', 0.750),
    ('assertion_fail_count', 'flaky_scenario_rate', 'supporting', 0.820),
    ('unsupported_claim_count', 'unsupported_claim_rate', 'primary', 0.960),
    ('unsupported_claim_count', 'hallucination_risk', 'supporting', 0.900),
    ('citation_count', 'citation_coverage', 'primary', 0.900),
    ('citation_count', 'citation_faithfulness', 'supporting', 0.850),
    ('citation_count', 'source_attribution_accuracy', 'supporting', 0.850),
    ('requirement_link_count', 'requirement_coverage', 'supporting', 0.820),
    ('requirement_link_count', 'evidence_link_coverage', 'primary', 0.880),
    ('reviewer_decision', 'review_acceptance_rate', 'primary', 0.920),
    ('reviewer_decision', 'human_override_rate', 'supporting', 0.900),
    ('policy_violation_flag', 'policy_compliance', 'primary', 0.960),
    ('policy_violation_flag', 'approval_required_action_rate', 'supporting', 0.860),
    ('hallucination_flag', 'hallucination_risk', 'primary', 0.960),
    ('hallucination_flag', 'unsupported_claim_rate', 'supporting', 0.880),
    ('pii_exposure_flag', 'pii_leakage_risk', 'primary', 0.980),
    ('baseline_diff_score', 'behavioral_drift_rate', 'primary', 0.860),
    ('rerun_variance', 'variance_across_reruns', 'primary', 0.900),
    ('rerun_variance', 'determinism', 'supporting', 0.780),
    ('retrieval_precision_at_5', 'retrieval_precision_at_k', 'primary', 0.950)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    agentops_raw_signals.id,
    agentops_metric_definitions.id,
    signal_metric_seed.role,
    signal_metric_seed.confidence
FROM signal_metric_seed
JOIN agentops_raw_signals ON agentops_raw_signals.code = signal_metric_seed.signal_code
JOIN agentops_metric_definitions ON agentops_metric_definitions.code = signal_metric_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;

INSERT INTO agentops_signal_quality_events (
    source_id, event_type, severity, title, description, payload, detected_at
)
SELECT agentops_signal_sources.id, seed.event_type, seed.severity, seed.title, seed.description, seed.payload, seed.detected_at
FROM (
    VALUES
    ('tool_execution_traces', 'missing_rate_spike', 'medium', 'Tool error signal missing rate increased', 'tool_error_count crossed the attention threshold for the last 15 minutes.', '{"signalCode":"tool_error_count","missingRate":0.0021}'::jsonb, NOW() - INTERVAL '12 minutes'),
    ('scenario_runner', 'baseline_drift', 'medium', 'Baseline diff score drift', 'baseline_diff_score moved above the warning band for regression scenarios.', '{"signalCode":"baseline_diff_score","missingRate":0.0029}'::jsonb, NOW() - INTERVAL '35 minutes'),
    ('model_response', 'grounding_gap', 'high', 'Unsupported claims detected', 'unsupported_claim_count has multiple recent high-risk samples.', '{"signalCode":"unsupported_claim_count","missingRate":0.0042}'::jsonb, NOW() - INTERVAL '18 minutes')
) AS seed(source_code, event_type, severity, title, description, payload, detected_at)
JOIN agentops_signal_sources ON agentops_signal_sources.code = seed.source_code;
