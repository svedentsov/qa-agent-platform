DO $agent_tms_create_idempotency$
BEGIN
    IF to_regclass('public.test_cases') IS NOT NULL THEN
        ALTER TABLE test_cases
            ADD COLUMN IF NOT EXISTS agent_creation_turn_id UUID;

        CREATE UNIQUE INDEX IF NOT EXISTS ux_test_cases_agent_creation_turn_id
            ON test_cases (agent_creation_turn_id)
            WHERE agent_creation_turn_id IS NOT NULL;

        COMMENT ON COLUMN test_cases.agent_creation_turn_id IS
            'Accepted immutable USER turn that created this case through the deterministic agent command.';
    END IF;
END;
$agent_tms_create_idempotency$;
