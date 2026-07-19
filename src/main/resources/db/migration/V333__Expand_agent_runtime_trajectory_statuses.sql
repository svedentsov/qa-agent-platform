ALTER TABLE agent_runtime_trajectories
    DROP CONSTRAINT IF EXISTS chk_agent_runtime_trajectories_status;

ALTER TABLE agent_runtime_trajectories
    ADD CONSTRAINT chk_agent_runtime_trajectories_status
        CHECK (status IN (
            'COMPLETED',
            'PENDING_APPROVAL',
            'CONTROLLED_STOP',
            'PROVIDER_ERROR',
            'BUDGET_EXHAUSTED',
            'TIMEOUT',
            'CANCELLED',
            'INCOMPLETE',
            'FAILED',
            'FALLBACK',
            'RECOVERABLE_FAILURE'
        )) NOT VALID;

COMMENT ON CONSTRAINT chk_agent_runtime_trajectories_status ON agent_runtime_trajectories IS
    'Допустимые точные итоги AgentRuntimeStatus и legacy-статусы траекторий.';
