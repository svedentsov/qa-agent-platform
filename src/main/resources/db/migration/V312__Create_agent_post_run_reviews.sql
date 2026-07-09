CREATE TABLE IF NOT EXISTS agent_post_run_reviews
(
    id                       UUID PRIMARY KEY,
    trajectory_id            UUID                     NOT NULL,
    source_task_id           UUID,
    tenant_id                TEXT,
    project_id               TEXT,
    workspace_id             TEXT,
    session_id               TEXT,
    runtime_mode_id          TEXT,
    runtime_mode_fingerprint TEXT                     NOT NULL DEFAULT '',
    reviewer_version         VARCHAR(64)              NOT NULL,
    source                   VARCHAR(80),
    status                   VARCHAR(64)              NOT NULL,
    outcome                  VARCHAR(64),
    failure_type             VARCHAR(128),
    failure_message          TEXT,
    evidence_summary         TEXT,
    candidate_refs_json      TEXT                     NOT NULL DEFAULT '[]',
    retry_count              INTEGER                  NOT NULL DEFAULT 0,
    next_retry_at            TIMESTAMP WITH TIME ZONE,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    started_at               TIMESTAMP WITH TIME ZONE,
    completed_at             TIMESTAMP WITH TIME ZONE,
    updated_at               TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agent_post_run_reviews_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'SKIPPED', 'FAILED_RETRYABLE', 'FAILED_FINAL')),
    CONSTRAINT chk_agent_post_run_reviews_outcome
        CHECK (outcome IS NULL OR outcome IN ('NO_OP', 'CANDIDATES_CREATED', 'BLOCKED_BY_SAFETY', 'SKIPPED_BY_POLICY', 'FAILED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_post_run_reviews_idempotency
    ON agent_post_run_reviews (trajectory_id, reviewer_version, runtime_mode_fingerprint);

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_status_created
    ON agent_post_run_reviews (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_outcome_created
    ON agent_post_run_reviews (outcome, created_at DESC)
    WHERE outcome IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_source_created
    ON agent_post_run_reviews (source, created_at DESC)
    WHERE source IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_scope_status
    ON agent_post_run_reviews (tenant_id, project_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_retry_due
    ON agent_post_run_reviews (next_retry_at ASC)
    WHERE status = 'FAILED_RETRYABLE' AND next_retry_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS agent_post_run_review_audit_events
(
    id           UUID PRIMARY KEY,
    review_id    UUID                     NOT NULL REFERENCES agent_post_run_reviews (id) ON DELETE CASCADE,
    event_type   VARCHAR(80)              NOT NULL,
    actor        TEXT,
    reason       TEXT,
    details_json TEXT                     NOT NULL DEFAULT '{}',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_post_run_review_audit_review_created
    ON agent_post_run_review_audit_events (review_id, created_at DESC);

COMMENT ON TABLE agent_post_run_reviews IS 'Durable post-run self-improvement review records keyed by trajectory, reviewer version and runtime mode fingerprint.';
COMMENT ON TABLE agent_post_run_review_audit_events IS 'Lifecycle audit events for post-run self-improvement reviews.';
