CREATE TABLE IF NOT EXISTS agent_experience_records
(
    id                 UUID PRIMARY KEY,
    type               VARCHAR(40)              NOT NULL,
    status             VARCHAR(40)              NOT NULL,
    title              TEXT                     NOT NULL,
    summary            TEXT                     NOT NULL,
    lesson             TEXT                     NOT NULL,
    applicability_json TEXT                     NOT NULL DEFAULT '[]',
    constraints_json   TEXT                     NOT NULL DEFAULT '[]',
    scope_json         TEXT                     NOT NULL DEFAULT '{}',
    evidence_json      TEXT                     NOT NULL DEFAULT '{}',
    confidence_json    TEXT                     NOT NULL DEFAULT '{}',
    tags_json          TEXT                     NOT NULL DEFAULT '[]',
    metadata_json      TEXT                     NOT NULL DEFAULT '{}',
    tenant_id          TEXT,
    project_id         TEXT,
    repository         TEXT,
    domain             TEXT,
    global_scope       BOOLEAN                  NOT NULL DEFAULT FALSE,
    confidence_overall NUMERIC(12, 6)           NOT NULL DEFAULT 0,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    expires_at         TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_experience_records_type
        CHECK (type IN ('SUCCESS_PATTERN', 'FAILURE_LESSON', 'DEBUGGING_CLUE', 'PROJECT_FACT', 'TESTING_HEURISTIC', 'DECISION_RATIONALE', 'RISK_OBSERVATION', 'USER_PREFERENCE')),
    CONSTRAINT chk_agent_experience_records_status
        CHECK (status IN ('DRAFT', 'REVIEW_REQUIRED', 'ACTIVE', 'STALE', 'CONTRADICTED', 'ARCHIVED', 'REJECTED'))
);

CREATE TABLE IF NOT EXISTS agent_experience_audit_events
(
    id           UUID PRIMARY KEY,
    record_id    UUID REFERENCES agent_experience_records (id) ON DELETE CASCADE,
    event_type   VARCHAR(80)              NOT NULL,
    actor        TEXT,
    reason       TEXT,
    details_json TEXT                     NOT NULL DEFAULT '{}',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_experience_feedback
(
    id         UUID PRIMARY KEY,
    record_id  UUID                     NOT NULL REFERENCES agent_experience_records (id) ON DELETE CASCADE,
    task_id    UUID,
    rating     VARCHAR(40)              NOT NULL,
    comment    TEXT,
    actor      TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agent_experience_feedback_rating
        CHECK (rating IN ('HELPFUL', 'NOT_HELPFUL', 'STALE', 'UNSAFE', 'WRONG_SCOPE'))
);

CREATE INDEX IF NOT EXISTS idx_agent_experience_records_status_updated
    ON agent_experience_records (status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_experience_records_scope_status
    ON agent_experience_records (tenant_id, project_id, domain, status, confidence_overall DESC);

CREATE INDEX IF NOT EXISTS idx_agent_experience_records_type_status
    ON agent_experience_records (type, status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_experience_audit_record_created
    ON agent_experience_audit_events (record_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_experience_feedback_record_created
    ON agent_experience_feedback (record_id, created_at DESC);

COMMENT ON TABLE agent_experience_records IS 'Evidence-backed working memory records extracted from agent runtime experience.';
COMMENT ON TABLE agent_experience_audit_events IS 'Lifecycle audit for experience memory records.';
COMMENT ON TABLE agent_experience_feedback IS 'Reviewer/runtime feedback for experience memory retrieval quality.';
