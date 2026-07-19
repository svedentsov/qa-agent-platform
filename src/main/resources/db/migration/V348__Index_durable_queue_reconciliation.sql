-- Read-only ORCH-304 monitoring aggregates by bounded status/time columns only.
-- These indexes do not change queue state or introduce a shared queue table.

CREATE INDEX IF NOT EXISTS idx_agent_runtime_tasks_queue_snapshot
    ON agent_runtime_tasks(status, updated_at, id);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_native_runs_queue_snapshot
    ON agent_runtime_native_runs(status, updated_at, run_id);

CREATE INDEX IF NOT EXISTS idx_agent_source_ingestion_queue_snapshot
    ON agent_source_ingestion_outbox(status, stage, updated_at, event_id);

CREATE INDEX IF NOT EXISTS idx_conversation_projection_published_delivery
    ON conversation_projection_outbox(event_type, event_id)
    WHERE status = 'PUBLISHED';

COMMENT ON INDEX idx_agent_runtime_tasks_queue_snapshot IS
    'Supports bounded ORCH-304 taskboard depth/age reconciliation without payload scans.';

COMMENT ON INDEX idx_agent_runtime_native_runs_queue_snapshot IS
    'Supports bounded ORCH-304 recovery state/age reconciliation without transcript payload scans.';

COMMENT ON INDEX idx_agent_source_ingestion_queue_snapshot IS
    'Supports bounded ORCH-304 source outbox state/age reconciliation without source payload scans.';

COMMENT ON INDEX idx_conversation_projection_published_delivery IS
    'Supports ORCH-304 verification that published projection events have all required inbox receipts.';
