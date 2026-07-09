CREATE TABLE IF NOT EXISTS agent_skill_candidates
(
    id                   UUID PRIMARY KEY,
    title                VARCHAR(180)             NOT NULL,
    summary              TEXT                     NOT NULL,
    proposed_body        TEXT                     NOT NULL,
    source               VARCHAR(40)              NOT NULL,
    status               VARCHAR(40)              NOT NULL,
    source_trajectory_id UUID,
    source_task_id       UUID,
    source_session_id    UUID,
    project_id           TEXT,
    domain               VARCHAR(120),
    proposed_scope_json  TEXT                     NOT NULL DEFAULT '{}',
    evidence_json        TEXT                     NOT NULL DEFAULT '{}',
    safety_json          TEXT                     NOT NULL DEFAULT '{}',
    duplicates_json      TEXT                     NOT NULL DEFAULT '{}',
    score_json           TEXT                     NOT NULL DEFAULT '{}',
    metadata_json        TEXT                     NOT NULL DEFAULT '{}',
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agent_skill_candidates_source
        CHECK (source IN ('RUNTIME_TRAJECTORY', 'TASK_RESULT', 'BACKGROUND_CURATOR', 'MANUAL_SEED')),
    CONSTRAINT chk_agent_skill_candidates_status
        CHECK (status IN ('EXTRACTED', 'DRAFT', 'BLOCKED_BY_SAFETY', 'PROMOTED', 'SUPERSEDED'))
);

CREATE TABLE IF NOT EXISTS agent_skill_proposals
(
    id                      UUID PRIMARY KEY,
    candidate_id            UUID REFERENCES agent_skill_candidates (id) ON DELETE SET NULL,
    action                  VARCHAR(40)              NOT NULL,
    status                  VARCHAR(40)              NOT NULL,
    target_skill_id         UUID REFERENCES skills (id) ON DELETE SET NULL,
    target_skill_version_id UUID REFERENCES skill_versions (id) ON DELETE SET NULL,
    target_skill_slug       VARCHAR(120),
    title                   VARCHAR(180)             NOT NULL,
    summary                 TEXT                     NOT NULL,
    proposed_skill_md       TEXT                     NOT NULL,
    diff_text               TEXT                     NOT NULL DEFAULT '',
    score_json              TEXT                     NOT NULL DEFAULT '{}',
    review_json             TEXT                     NOT NULL DEFAULT '{}',
    provenance_json         TEXT                     NOT NULL DEFAULT '{}',
    safety_json             TEXT                     NOT NULL DEFAULT '{}',
    duplicates_json         TEXT                     NOT NULL DEFAULT '{}',
    metadata_json           TEXT                     NOT NULL DEFAULT '{}',
    final_skill_id          UUID REFERENCES skills (id) ON DELETE SET NULL,
    final_skill_version_id  UUID REFERENCES skill_versions (id) ON DELETE SET NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    decided_at              TIMESTAMP WITH TIME ZONE,
    decided_by              TEXT,
    decision_reason         TEXT,
    applied_at              TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_skill_proposals_action
        CHECK (action IN ('CREATE', 'UPDATE', 'MERGE', 'DEPRECATE', 'REJECT')),
    CONSTRAINT chk_agent_skill_proposals_status
        CHECK (status IN ('DRAFT', 'READY_FOR_REVIEW', 'CHANGES_REQUESTED', 'APPROVED', 'APPLIED', 'REJECTED', 'SUPERSEDED'))
);

CREATE TABLE IF NOT EXISTS agent_skill_curator_audit_events
(
    id           UUID PRIMARY KEY,
    event_type   VARCHAR(80)              NOT NULL,
    candidate_id UUID REFERENCES agent_skill_candidates (id) ON DELETE SET NULL,
    proposal_id  UUID REFERENCES agent_skill_proposals (id) ON DELETE SET NULL,
    actor        TEXT,
    details_json TEXT                     NOT NULL DEFAULT '{}',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_skill_candidates_status_created
    ON agent_skill_candidates (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_skill_candidates_trajectory
    ON agent_skill_candidates (source_trajectory_id)
    WHERE source_trajectory_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_skill_proposals_status_created
    ON agent_skill_proposals (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_skill_proposals_target_status
    ON agent_skill_proposals (target_skill_id, status, created_at DESC)
    WHERE target_skill_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_skill_curator_audit_proposal
    ON agent_skill_curator_audit_events (proposal_id, created_at DESC)
    WHERE proposal_id IS NOT NULL;

COMMENT ON TABLE agent_skill_candidates IS 'Недоверенные кандидаты навыков, извлеченные из runtime/task evidence или фоновой проверки.';
COMMENT ON TABLE agent_skill_proposals IS 'Проверяемые предложения изменения библиотеки skills; запись в skills допускается только после APPROVED.';
COMMENT ON TABLE agent_skill_curator_audit_events IS 'Аудит извлечения, review decisions и применения Agent Skill Curator.';
