CREATE TABLE IF NOT EXISTS agentops_evidence_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE CASCADE,
    evidence_artifact_id UUID REFERENCES agentops_evidence_artifacts(id) ON DELETE CASCADE,
    metric_code VARCHAR(160),
    signal_code VARCHAR(160),
    object_type VARCHAR(80) NOT NULL,
    object_ref VARCHAR(255) NOT NULL,
    relation_type VARCHAR(80) NOT NULL DEFAULT 'supports',
    relation_status VARCHAR(40) NOT NULL DEFAULT 'unverified',
    coverage_percent NUMERIC(6, 2),
    required BOOLEAN NOT NULL DEFAULT TRUE,
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    reviewer_id VARCHAR(160),
    reviewer_note TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_links_run_metric
    ON agentops_evidence_links(run_id, metric_code, relation_status);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_links_artifact
    ON agentops_evidence_links(evidence_artifact_id);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_links_object
    ON agentops_evidence_links(object_type, object_ref);
