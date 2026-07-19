-- The related-events query fans out independently by every durable coordinate and then
-- deduplicates a bounded candidate set. Keep the newer agent coordinates on the same indexed
-- path as run_id, execution_id, task_id and causation_event_id.
CREATE INDEX ix_audit_events_tool_call
    ON audit_events (tool_call_id, occurred_at DESC, event_id DESC)
    WHERE tool_call_id IS NOT NULL;

CREATE INDEX ix_audit_events_parent_run
    ON audit_events (parent_run_id, occurred_at DESC, event_id DESC)
    WHERE parent_run_id IS NOT NULL;
