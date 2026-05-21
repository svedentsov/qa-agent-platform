CREATE INDEX IF NOT EXISTS idx_agentops_evidence_links_run_updated
    ON agentops_evidence_links(run_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_links_run_status_type
    ON agentops_evidence_links(run_id, relation_status, object_type);

CREATE INDEX IF NOT EXISTS idx_agentops_audit_events_evidence_link_run
    ON agentops_audit_events((details ->> 'runId'), created_at DESC)
    WHERE entity_type = 'evidence_link';
