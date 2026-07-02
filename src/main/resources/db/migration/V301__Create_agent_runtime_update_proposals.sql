CREATE TABLE IF NOT EXISTS agent_runtime_update_proposals
(
    id                  UUID PRIMARY KEY,
    proposal_type       VARCHAR(40)              NOT NULL,
    status              VARCHAR(20)              NOT NULL,
    tenant_id           TEXT,
    project_id          UUID,
    workspace_id        TEXT,
    session_id          UUID,
    source_execution_id UUID,
    source_agent        TEXT,
    target_ref          TEXT,
    summary             TEXT                     NOT NULL,
    rationale           TEXT,
    payload_json        TEXT                     NOT NULL DEFAULT '{}',
    details_json        TEXT                     NOT NULL DEFAULT '{}',
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    decided_at          TIMESTAMP WITH TIME ZONE,
    decided_by          TEXT,
    decision_reason     TEXT,
    CONSTRAINT chk_agent_runtime_update_proposals_type
        CHECK (proposal_type IN ('MEMORY_UPDATE', 'SKILL_UPDATE')),
    CONSTRAINT chk_agent_runtime_update_proposals_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_runtime_update_proposals_type'
    ) THEN
        ALTER TABLE agent_runtime_update_proposals
            ADD CONSTRAINT chk_agent_runtime_update_proposals_type
            CHECK (proposal_type IN ('MEMORY_UPDATE', 'SKILL_UPDATE')) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_runtime_update_proposals_status'
    ) THEN
        ALTER TABLE agent_runtime_update_proposals
            ADD CONSTRAINT chk_agent_runtime_update_proposals_status
            CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_update_proposals_session_status
    ON agent_runtime_update_proposals (session_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_update_proposals_scope_status
    ON agent_runtime_update_proposals (tenant_id, project_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_update_proposals_target_status
    ON agent_runtime_update_proposals (proposal_type, target_ref, status, created_at DESC);
