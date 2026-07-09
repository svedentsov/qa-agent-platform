CREATE TABLE IF NOT EXISTS agent_health_scans
(
    id             UUID PRIMARY KEY,
    agent_id       TEXT                     NOT NULL,
    runtime_mode   TEXT,
    project_id     TEXT,
    window_start   TIMESTAMP WITH TIME ZONE NOT NULL,
    window_end     TIMESTAMP WITH TIME ZONE NOT NULL,
    score_json     TEXT                     NOT NULL DEFAULT '{}',
    signal_count   INTEGER                  NOT NULL DEFAULT 0,
    symptom_count  INTEGER                  NOT NULL DEFAULT 0,
    diagnosis_count INTEGER                 NOT NULL DEFAULT 0,
    critical_count INTEGER                  NOT NULL DEFAULT 0,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_health_signals
(
    id                UUID PRIMARY KEY,
    scan_id           UUID                     NOT NULL REFERENCES agent_health_scans (id) ON DELETE CASCADE,
    agent_id          TEXT                     NOT NULL,
    runtime_mode      TEXT,
    type              VARCHAR(60)              NOT NULL,
    severity          VARCHAR(20)              NOT NULL,
    title             TEXT                     NOT NULL,
    summary           TEXT                     NOT NULL,
    measurements_json TEXT                     NOT NULL DEFAULT '{}',
    evidence_json     TEXT                     NOT NULL DEFAULT '[]',
    observed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_agent_health_signals_type
        CHECK (type IN ('TASK_FAILURE', 'TOOL_FAILURE', 'TOOL_LOOP', 'POLICY_VIOLATION', 'APPROVAL_FRICTION', 'LATENCY_SPIKE', 'TOKEN_BLOAT', 'LOW_EVIDENCE', 'MEMORY_STALE', 'SKILL_REGRESSION', 'CAPABILITY_MISMATCH', 'MODEL_PROVIDER_ERROR')),
    CONSTRAINT chk_agent_health_signals_severity
        CHECK (severity IN ('INFO', 'WARNING', 'ERROR', 'CRITICAL'))
);

CREATE TABLE IF NOT EXISTS agent_diagnoses
(
    id                   UUID PRIMARY KEY,
    scan_id              UUID                     NOT NULL REFERENCES agent_health_scans (id) ON DELETE CASCADE,
    status               VARCHAR(40)              NOT NULL,
    category             VARCHAR(60)              NOT NULL,
    severity             VARCHAR(20)              NOT NULL,
    title                TEXT                     NOT NULL,
    explanation          TEXT                     NOT NULL,
    symptoms_json        TEXT                     NOT NULL DEFAULT '[]',
    probable_causes_json TEXT                     NOT NULL DEFAULT '[]',
    evidence_json        TEXT                     NOT NULL DEFAULT '[]',
    confidence           NUMERIC(12, 6)           NOT NULL DEFAULT 0,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agent_diagnoses_status
        CHECK (status IN ('OPEN', 'REVIEW_REQUIRED', 'REPAIR_APPROVED', 'REPAIR_APPLIED', 'VERIFYING', 'RESOLVED', 'PARTIALLY_RESOLVED', 'REGRESSED', 'DISMISSED')),
    CONSTRAINT chk_agent_diagnoses_category
        CHECK (category IN ('RUNTIME_MODE', 'TOOLING', 'MEMORY', 'SKILL', 'PROMPT_BOUNDARY', 'POLICY_APPROVAL', 'MODEL_PROVIDER', 'EVIDENCE_GATHERING', 'WORKFLOW_DESIGN')),
    CONSTRAINT chk_agent_diagnoses_severity
        CHECK (severity IN ('INFO', 'WARNING', 'ERROR', 'CRITICAL'))
);

CREATE TABLE IF NOT EXISTS agent_repair_proposals
(
    id                      UUID PRIMARY KEY,
    diagnosis_id            UUID                     NOT NULL REFERENCES agent_diagnoses (id) ON DELETE CASCADE,
    status                  VARCHAR(40)              NOT NULL,
    action_type             VARCHAR(80)              NOT NULL,
    risk_level              VARCHAR(20)              NOT NULL,
    title                   TEXT                     NOT NULL,
    description             TEXT                     NOT NULL,
    parameters_json         TEXT                     NOT NULL DEFAULT '{}',
    expected_effects_json   TEXT                     NOT NULL DEFAULT '[]',
    verification_steps_json TEXT                     NOT NULL DEFAULT '[]',
    requires_approval       BOOLEAN                  NOT NULL DEFAULT TRUE,
    reviewed_by             TEXT,
    review_reason           TEXT,
    reviewed_at             TIMESTAMP WITH TIME ZONE,
    applied_at              TIMESTAMP WITH TIME ZONE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agent_repair_proposals_status
        CHECK (status IN ('PROPOSED', 'APPROVED', 'REJECTED', 'APPLIED', 'BLOCKED')),
    CONSTRAINT chk_agent_repair_proposals_action
        CHECK (action_type IN ('MARK_MEMORY_STALE', 'REVIEW_MEMORY_SCOPE', 'OPEN_SKILL_CURATOR_PROPOSAL', 'RECHECK_TOOL_SCHEMA', 'TUNE_RUNTIME_MODE', 'ADD_EVIDENCE_CHECK', 'OPEN_INVESTIGATION_TASK')),
    CONSTRAINT chk_agent_repair_proposals_risk
        CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'BLOCKED'))
);

CREATE TABLE IF NOT EXISTS agent_doctor_audit_events
(
    id            UUID PRIMARY KEY,
    scan_id       UUID REFERENCES agent_health_scans (id) ON DELETE CASCADE,
    diagnosis_id  UUID REFERENCES agent_diagnoses (id) ON DELETE CASCADE,
    repair_id     UUID REFERENCES agent_repair_proposals (id) ON DELETE CASCADE,
    event_type    VARCHAR(80)              NOT NULL,
    actor         TEXT,
    reason        TEXT,
    details_json  TEXT                     NOT NULL DEFAULT '{}',
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_health_scans_agent_created
    ON agent_health_scans (agent_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_health_scans_project_created
    ON agent_health_scans (project_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_health_signals_scan
    ON agent_health_signals (scan_id, severity, type);

CREATE INDEX IF NOT EXISTS idx_agent_diagnoses_status_severity
    ON agent_diagnoses (status, severity, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_diagnoses_scan
    ON agent_diagnoses (scan_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_repair_proposals_diagnosis
    ON agent_repair_proposals (diagnosis_id, status);

CREATE INDEX IF NOT EXISTS idx_agent_doctor_audit_diagnosis
    ON agent_doctor_audit_events (diagnosis_id, created_at DESC);

COMMENT ON TABLE agent_health_scans IS 'Agent Doctor health scans built from runtime telemetry and evidence.';
COMMENT ON TABLE agent_health_signals IS 'Normalized health signals extracted from runtime traces.';
COMMENT ON TABLE agent_diagnoses IS 'Explainable agent health diagnoses with evidence and lifecycle.';
COMMENT ON TABLE agent_repair_proposals IS 'Safe repair proposals; they do not directly mutate runtime surfaces.';
COMMENT ON TABLE agent_doctor_audit_events IS 'Audit trail for Doctor scans, diagnoses and repair review.';
