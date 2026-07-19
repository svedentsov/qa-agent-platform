-- Repair the production recovery claim introduced by V378. The original local variable
-- `claimed_at` collided with the column of the same name under PL/pgSQL name resolution,
-- so even an empty pending queue failed before returning its first row.
CREATE OR REPLACE FUNCTION claim_pending_agent_improvement_canary_rollbacks(
    p_owner_id VARCHAR,
    p_limit INTEGER,
    p_lease_seconds INTEGER
)
RETURNS TABLE(command_json TEXT)
LANGUAGE plpgsql
AS $$
DECLARE
    pending agent_improvement_canary_rollback_commands%ROWTYPE;
    v_claimed_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_owner_id IS NULL OR btrim(p_owner_id) = '' OR length(p_owner_id) > 160
       OR p_limit < 1 OR p_limit > 200
       OR p_lease_seconds < 5 OR p_lease_seconds > 3600 THEN
        RAISE EXCEPTION 'Invalid canary rollback recovery claim' USING ERRCODE = '22023';
    END IF;
    FOR pending IN
        SELECT command.*
        FROM agent_improvement_canary_rollback_commands command
        WHERE NOT EXISTS (
            SELECT 1 FROM agent_improvement_canary_rollback_receipts receipt
            WHERE receipt.rollback_id = command.rollback_id
        )
          AND NOT EXISTS (
            SELECT 1 FROM agent_improvement_canary_rollback_recovery_claims claim_record
            WHERE claim_record.rollback_id = command.rollback_id
              AND claim_record.lease_until > v_claimed_at
        )
        ORDER BY command.requested_at, command.rollback_id
        LIMIT p_limit
        FOR UPDATE SKIP LOCKED
    LOOP
        INSERT INTO agent_improvement_canary_rollback_recovery_claims(
            rollback_id, owner_id, claimed_at, lease_until
        ) VALUES (
            pending.rollback_id, btrim(p_owner_id), v_claimed_at,
            v_claimed_at + make_interval(secs => p_lease_seconds)
        );
        command_json := pending.command_json;
        RETURN NEXT;
    END LOOP;
END;
$$;

COMMENT ON FUNCTION claim_pending_agent_improvement_canary_rollbacks(VARCHAR, INTEGER, INTEGER) IS
    'Claims pending immutable canary rollback commands without ambiguous PL/pgSQL variable resolution.';
