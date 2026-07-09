CREATE TABLE IF NOT EXISTS agent_learning_candidates
(
    id                      UUID PRIMARY KEY,
    candidate_type          VARCHAR(40)              NOT NULL,
    status                  VARCHAR(40)              NOT NULL,
    gate_verdict            VARCHAR(40),
    tenant_id               TEXT,
    project_id              UUID,
    workspace_id            TEXT,
    session_id              UUID,
    source_proposal_id      UUID REFERENCES agent_runtime_update_proposals (id) ON DELETE SET NULL,
    source_trajectory_id    UUID REFERENCES agent_runtime_trajectories (id) ON DELETE SET NULL,
    source_execution_id     UUID,
    source_agent            TEXT,
    target_ref              TEXT                     NOT NULL,
    runtime_mode_id         TEXT,
    summary                 TEXT                     NOT NULL,
    rationale               TEXT,
    patch_json              TEXT                     NOT NULL DEFAULT '{}',
    risk_json               TEXT                     NOT NULL DEFAULT '{}',
    evaluation_summary_json TEXT                     NOT NULL DEFAULT '{}',
    promoted_ref            TEXT,
    rollback_ref            TEXT,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    decided_at              TIMESTAMP WITH TIME ZONE,
    decided_by              TEXT,
    decision_reason         TEXT,
    CONSTRAINT chk_agent_learning_candidates_type
        CHECK (candidate_type IN ('MEMORY_ENTRY', 'SKILL_PATCH', 'PROMPT_PATCH', 'TEST_MATRIX_UPDATE', 'MODE_POLICY_TUNING')),
    CONSTRAINT chk_agent_learning_candidates_status
        CHECK (status IN ('DRAFT', 'PENDING_EVALUATION', 'EVALUATING', 'EVALUATED', 'CANARY', 'PROMOTED', 'REJECTED', 'ROLLED_BACK', 'BLOCKED')),
    CONSTRAINT chk_agent_learning_candidates_gate
        CHECK (gate_verdict IS NULL OR gate_verdict IN ('PASSED', 'FAILED', 'NEEDS_REVIEW', 'BLOCKED'))
);

CREATE TABLE IF NOT EXISTS agent_learning_evaluation_runs
(
    id                    UUID PRIMARY KEY,
    candidate_id          UUID                     NOT NULL REFERENCES agent_learning_candidates (id) ON DELETE CASCADE,
    status                VARCHAR(40)              NOT NULL,
    gate_verdict          VARCHAR(40)              NOT NULL,
    trajectory_set_id     TEXT                     NOT NULL,
    baseline_version_ref  TEXT,
    candidate_version_ref TEXT,
    score_before          NUMERIC(12, 6)           NOT NULL DEFAULT 0,
    score_after           NUMERIC(12, 6)           NOT NULL DEFAULT 0,
    score_delta           NUMERIC(12, 6)           NOT NULL DEFAULT 0,
    hard_failures_json    TEXT                     NOT NULL DEFAULT '[]',
    soft_findings_json    TEXT                     NOT NULL DEFAULT '[]',
    summary_json          TEXT                     NOT NULL DEFAULT '{}',
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    finished_at           TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_learning_eval_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'NEEDS_REVIEW', 'FAILED', 'BLOCKED', 'ERROR')),
    CONSTRAINT chk_agent_learning_eval_gate
        CHECK (gate_verdict IN ('PASSED', 'FAILED', 'NEEDS_REVIEW', 'BLOCKED'))
);

CREATE TABLE IF NOT EXISTS agent_learning_candidate_events
(
    id                UUID PRIMARY KEY,
    candidate_id      UUID REFERENCES agent_learning_candidates (id) ON DELETE CASCADE,
    evaluation_run_id UUID REFERENCES agent_learning_evaluation_runs (id) ON DELETE SET NULL,
    event_type        VARCHAR(80)              NOT NULL,
    actor             TEXT,
    details_json      TEXT                     NOT NULL DEFAULT '{}',
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_status_created
    ON agent_learning_candidates (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_type_target_status
    ON agent_learning_candidates (candidate_type, target_ref, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_source_proposal
    ON agent_learning_candidates (source_proposal_id)
    WHERE source_proposal_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_source_trajectory
    ON agent_learning_candidates (source_trajectory_id)
    WHERE source_trajectory_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidates_scope_status
    ON agent_learning_candidates (tenant_id, project_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_learning_evaluation_runs_candidate_created
    ON agent_learning_evaluation_runs (candidate_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_learning_evaluation_runs_verdict_created
    ON agent_learning_evaluation_runs (gate_verdict, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_learning_candidate_events_candidate_created
    ON agent_learning_candidate_events (candidate_id, created_at DESC);

COMMENT ON TABLE agent_learning_candidates IS 'Evidence-backed candidates for memory, skill, prompt, test-matrix and mode-policy learning changes.';
COMMENT ON TABLE agent_learning_evaluation_runs IS 'Offline deterministic evaluations of learning candidates against trajectory evidence.';
COMMENT ON TABLE agent_learning_candidate_events IS 'Audit events for candidate creation, evaluation, promotion, canary and rollback.';

