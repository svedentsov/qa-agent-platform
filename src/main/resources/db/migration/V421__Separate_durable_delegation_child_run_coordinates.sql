-- Durable command v3 assigns the child run before launch. The same server-owned coordinate is
-- carried by the runtime context, command, lifecycle row and immutable result. Command v1/v2 rows
-- remain readable so an in-flight deployment can finish without inventing a new historical run id.
DO $$
BEGIN
    IF to_regclass('agent_async_delegations') IS NULL
       OR to_regclass('agent_async_delegation_results') IS NULL THEN
        -- Audit migration-slice tests intentionally baseline an empty pre-V411 schema. Never hide
        -- a missing production table when V305 was actually recorded as applied.
        IF to_regclass('flyway_schema_history') IS NOT NULL
           AND EXISTS (
                SELECT 1
                  FROM flyway_schema_history
                 WHERE version = '305' AND success
           ) THEN
            RAISE EXCEPTION 'durable delegation tables are missing after recorded V305';
        END IF;
        RETURN;
    END IF;

    ALTER TABLE agent_async_delegations
        DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_child_run_coordinates;

    ALTER TABLE agent_async_delegations
        ADD CONSTRAINT chk_agent_async_delegations_child_run_coordinates CHECK (
            delegation_key IS NULL
            OR command_schema_version < 3
            OR delegation_kind = 'PARALLEL_GROUP'
            OR COALESCE((
                child_execution_id IS NOT NULL
                AND parent_run_id IS NOT NULL
                AND NULLIF(BTRIM(command_json ->> 'childRunId'), '') IS NOT NULL
                AND (command_json ->> 'childRunId')::UUID <> child_execution_id
                AND (command_json ->> 'childRunId')::UUID <> parent_run_id
                AND child_run_id = (command_json ->> 'childRunId')::UUID
            ), FALSE)
        ) NOT VALID;

    ALTER TABLE agent_async_delegations
        VALIDATE CONSTRAINT chk_agent_async_delegations_child_run_coordinates;
END;
$$;

-- Replace the V349 compatibility trigger. Legacy commands retain their historical
-- child_execution_id alias; v3+ commands must link the independently assigned child run in both
-- the command and result payloads.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_result_link()
RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM agent_async_delegations delegation
         WHERE delegation.handle_id = NEW.handle_id
           AND delegation.delegation_key IS NOT NULL
           AND delegation.claim_generation = NEW.claim_generation
           AND delegation.child_run_id = NEW.child_run_id
           AND delegation.updated_at = NEW.created_at
           AND (
                (delegation.delegation_kind = 'BACKGROUND_CHILD'
                    AND (
                        (delegation.command_schema_version < 3
                            AND delegation.child_execution_id = NEW.child_run_id)
                        OR (delegation.command_schema_version >= 3
                            AND (delegation.command_json ->> 'childRunId')::UUID = NEW.child_run_id
                            AND delegation.child_execution_id <> NEW.child_run_id
                            AND delegation.parent_run_id <> NEW.child_run_id
                            AND (NEW.result_json ->> 'childRunId')::UUID = NEW.child_run_id)
                    )
                    AND delegation.status = 'REENTRY_PENDING'
                    AND delegation.completed_at IS NULL)
                OR (delegation.delegation_kind IN ('DIRECT_CHILD', 'PARALLEL_CHILD')
                    AND (
                        (delegation.command_schema_version < 3
                            AND delegation.child_execution_id = NEW.child_run_id)
                        OR (delegation.command_schema_version >= 3
                            AND (delegation.command_json ->> 'childRunId')::UUID = NEW.child_run_id
                            AND delegation.child_execution_id <> NEW.child_run_id
                            AND delegation.parent_run_id <> NEW.child_run_id
                            AND (NEW.result_json ->> 'childRunId')::UUID = NEW.child_run_id)
                    )
                    AND delegation.status = NEW.outcome
                    AND delegation.completed_at = NEW.created_at)
                OR (delegation.delegation_kind = 'PARALLEL_GROUP'
                    AND delegation.handle_id = NEW.child_run_id
                    AND delegation.status = NEW.outcome
                    AND delegation.completed_at = NEW.created_at)
           )
    ) THEN
        RAISE EXCEPTION
            'async delegation result is not linked to an exact fenced lifecycle transition'
            USING ERRCODE = '23514',
                  DETAIL = COALESCE((
                      SELECT format(
                          'kind=%s schema=%s key=%s generation=%s childRun=%s updated=%s '
                          || 'commandRun=%s childExecutionDistinct=%s parentRunDistinct=%s '
                          || 'resultRun=%s status=%s completed=%s',
                          delegation.delegation_kind,
                          delegation.command_schema_version,
                          delegation.delegation_key IS NOT NULL,
                          delegation.claim_generation = NEW.claim_generation,
                          delegation.child_run_id = NEW.child_run_id,
                          delegation.updated_at = NEW.created_at,
                          (delegation.command_json ->> 'childRunId')::UUID = NEW.child_run_id,
                          delegation.child_execution_id <> NEW.child_run_id,
                          delegation.parent_run_id <> NEW.child_run_id,
                          (NEW.result_json ->> 'childRunId')::UUID = NEW.child_run_id,
                          delegation.status = NEW.outcome,
                          delegation.completed_at = NEW.created_at)
                      FROM agent_async_delegations delegation
                      WHERE delegation.handle_id = NEW.handle_id
                  ), 'delegation row missing');
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
