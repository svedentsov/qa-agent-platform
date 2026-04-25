ALTER TABLE agentops_metric_results
    ADD COLUMN IF NOT EXISTS collector_type VARCHAR(80),
    ADD COLUMN IF NOT EXISTS source_confidence NUMERIC(6, 3),
    ADD COLUMN IF NOT EXISTS missing_data_reason TEXT,
    ADD COLUMN IF NOT EXISTS provenance JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE INDEX IF NOT EXISTS idx_agentops_metric_results_collector_type
    ON agentops_metric_results(collector_type);
