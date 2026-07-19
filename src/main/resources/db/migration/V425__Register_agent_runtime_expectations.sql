-- Agent runtime completeness is derived from durable domain sources, never from canonical
-- audit_events/audit_event_outbox. Historical rows are intentionally not backfilled.
--
-- One umbrella producer owns the canonical agent lifecycle because the same event taxonomy is
-- projected from native runtime checkpoints, approved AgentOps facts and legacy terminal runs.

ALTER TABLE audit_source_expectations
    DROP CONSTRAINT ck_audit_source_expectation_producer,
    ADD CONSTRAINT ck_audit_source_expectation_producer CHECK (producer_id IN (
        'iam-transactional-producer',
        'schedule-projection',
        'audit-retention-receipt-projector',
        'audit-export-service',
        'agent-runtime-projection'
    )) NOT VALID;

ALTER TABLE audit_source_expectations
    VALIDATE CONSTRAINT ck_audit_source_expectation_producer;

ALTER TABLE audit_source_expectations
    DROP CONSTRAINT ck_audit_source_expectation_contract,
    ADD CONSTRAINT ck_audit_source_expectation_contract CHECK (
        (
            producer_id = 'iam-transactional-producer'
            AND source_system = 'iam'
            AND source_record_type = 'iam_security_audit_events'
            AND (
                (source_sequence = 0 AND expected_event_type IN (
                    'access.bootstrap.completed',
                    'access.user.created',
                    'access.user.profile_updated',
                    'access.user.permissions_replaced',
                    'access.user.temporary_password_reset',
                    'access.user.password_changed',
                    'access.user.sessions_revoked',
                    'access.role.permissions_replaced',
                    'access.recovery.completed'
                ))
                OR (source_sequence = 1 AND expected_event_type = 'access.user.status_changed')
            )
        )
        OR
        (
            producer_id = 'schedule-projection'
            AND source_system = 'schedule'
            AND source_record_type = 'schedule_audit_events'
            AND source_sequence = 0
            AND expected_event_type IN (
                'system.scheduler.job_started',
                'system.scheduler.job_completed',
                'system.scheduler.job_failed'
            )
        )
        OR
        (
            producer_id = 'audit-retention-receipt-projector'
            AND source_system = 'audit_retention'
            AND source_record_type = 'purge_run'
            AND source_sequence = 0
            AND expected_event_type = 'audit.retention.completed'
        )
        OR
        (
            producer_id = 'audit-export-service'
            AND source_system = 'audit-export'
            AND source_record_type = 'export_job'
            AND (
                (source_sequence = 0 AND expected_event_type = 'audit.export.requested')
                OR (source_sequence = 1 AND expected_event_type IN (
                    'audit.export.completed',
                    'audit.export.failed'
                ))
                OR (source_sequence = 2 AND expected_event_type = 'audit.export.downloaded')
            )
        )
        OR
        (
            producer_id = 'agent-runtime-projection'
            AND source_system = 'agent-runtime'
            AND source_record_type = 'agent_runtime_native_events'
            AND (
                (source_sequence = 0 AND expected_event_type IN (
                    'agent.run.requested',
                    'agent.run.completed',
                    'agent.run.cancelled',
                    'agent.run.failed',
                    'agent.run.timed_out',
                    'agent.delegation.started',
                    'agent.approval.requested'
                ))
                OR (source_sequence = 1 AND expected_event_type IN (
                    'agent.run.started',
                    'agent.delegation.completed',
                    'agent.delegation.failed',
                    'agent.approval.approved',
                    'agent.approval.rejected'
                ))
                OR (source_sequence = 2 AND expected_event_type IN (
                    'agent.side_effect.completed',
                    'agent.side_effect.failed'
                ))
            )
        )
        OR
        (
            producer_id = 'agent-runtime-projection'
            AND source_system = 'agentops'
            AND source_record_type = 'agentops_audit_events'
            AND source_sequence = 0
            AND expected_event_type IN (
                'agent.run.requested',
                'agent.run.started',
                'agent.run.completed',
                'agent.run.cancelled',
                'agent.run.failed',
                'agent.run.timed_out',
                'agent.delegation.started',
                'agent.delegation.completed',
                'agent.delegation.failed',
                'agent.approval.requested',
                'agent.approval.approved',
                'agent.approval.rejected',
                'agent.side_effect.completed',
                'agent.side_effect.failed'
            )
        )
        OR
        (
            producer_id = 'agent-runtime-projection'
            AND source_system = 'legacy-agent-history'
            AND source_record_type = 'agent_execution_history'
            AND source_sequence = 0
            AND expected_event_type IN (
                'agent.run.completed',
                'agent.run.failed'
            )
        )
    ) NOT VALID;

ALTER TABLE audit_source_expectations
    VALIDATE CONSTRAINT ck_audit_source_expectation_contract;

-- Audit migration-slice tests intentionally baseline a minimal pre-V411 schema. Missing source
-- tables are tolerated only when their historical migration was not recorded as applied. A real
-- installation that lost a previously migrated durable boundary fails closed.
DO $audit_agent_source_preflight$
BEGIN
    IF to_regclass('flyway_schema_history') IS NOT NULL THEN
        IF to_regclass('agent_runtime_native_events') IS NULL
           AND EXISTS (
               SELECT 1 FROM flyway_schema_history WHERE version = '332' AND success
           ) THEN
            RAISE EXCEPTION 'agent runtime native events are missing after recorded V332';
        END IF;
        IF to_regclass('agentops_audit_events') IS NULL
           AND EXISTS (
               SELECT 1 FROM flyway_schema_history WHERE version = '115' AND success
           ) THEN
            RAISE EXCEPTION 'AgentOps audit events are missing after recorded V115';
        END IF;
        IF to_regclass('agent_execution_history') IS NULL
           AND EXISTS (
               SELECT 1 FROM flyway_schema_history WHERE version = '59' AND success
           ) THEN
            RAISE EXCEPTION 'legacy agent execution history is missing after recorded V59';
        END IF;
        IF to_regclass('agent_async_delegations') IS NULL
           AND EXISTS (
               SELECT 1 FROM flyway_schema_history WHERE version = '305' AND success
           ) THEN
            RAISE EXCEPTION 'durable agent delegations are missing after recorded V305';
        END IF;
    END IF;
END;
$audit_agent_source_preflight$;

CREATE OR REPLACE FUNCTION audit_expect_agent_runtime_core_event()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    canonical_event_type VARCHAR(160);
    pending_decision_type VARCHAR(80);
    pending_action_safety VARCHAR(32);
BEGIN
    IF NEW.event_type = 'RUN_STARTED' THEN
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection', 'agent.run.requested', NEW.created_at,
            'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 0
        );
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection', 'agent.run.started', NEW.created_at,
            'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 1
        );
    ELSIF NEW.event_type = 'RUN_TERMINAL' THEN
        canonical_event_type := CASE
            WHEN NEW.outcome_status = 'COMPLETED' THEN 'agent.run.completed'
            WHEN NEW.outcome_status IN ('CANCELLED', 'CONTROLLED_STOP')
                THEN 'agent.run.cancelled'
            WHEN NEW.outcome_status = 'TIMEOUT' THEN 'agent.run.timed_out'
            ELSE 'agent.run.failed'
        END;
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection', canonical_event_type, NEW.created_at,
            'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 0
        );

        IF NEW.tool_call_id IS NOT NULL AND NEW.outcome_status = 'CONTROLLED_STOP' THEN
            PERFORM public.audit_register_source_expectation(
                'agent-runtime-projection', 'agent.approval.rejected', NEW.created_at,
                'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 1
            );
        ELSIF NEW.tool_call_id IS NOT NULL
              AND NEW.outcome_status IN ('COMPLETED', 'FAILED') THEN
            PERFORM public.audit_register_source_expectation(
                'agent-runtime-projection', 'agent.approval.approved', NEW.created_at,
                'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 1
            );
            PERFORM public.audit_register_source_expectation(
                'agent-runtime-projection',
                CASE WHEN NEW.outcome_status = 'COMPLETED'
                    THEN 'agent.side_effect.completed'
                    ELSE 'agent.side_effect.failed'
                END,
                NEW.created_at,
                'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 2
            );
        END IF;
    ELSIF NEW.event_type = 'OBSERVATION_COMMITTED' THEN
        IF NEW.outcome_status = 'PENDING_APPROVAL' THEN
            PERFORM public.audit_register_source_expectation(
                'agent-runtime-projection', 'agent.approval.requested', NEW.created_at,
                'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 0
            );
        ELSE
            SELECT decision.decision_type, decision.action_safety
              INTO pending_decision_type, pending_action_safety
              FROM public.agent_runtime_native_events decision
             WHERE decision.run_id = NEW.run_id
               AND decision.tool_call_id = NEW.tool_call_id
               AND decision.event_type = 'DECISION_PENDING';

            -- Delegation side effects are registered by the durable-coordinate helper below.
            -- Waiting for its terminal row makes the event type independent of insert ordering.
            IF pending_action_safety = 'SIDE_EFFECT'
               AND pending_decision_type NOT IN ('CALL_AGENT', 'DELEGATE_TASK') THEN
                PERFORM public.audit_register_source_expectation(
                    'agent-runtime-projection',
                    CASE WHEN NEW.outcome_status IN ('SUCCESS', 'COMPLETED')
                        THEN 'agent.side_effect.completed'
                        ELSE 'agent.side_effect.failed'
                    END,
                    NEW.created_at,
                    'agent-runtime', 'agent_runtime_native_events', NEW.event_id::TEXT, 2
                );
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DO $audit_native_core_trigger$
BEGIN
    IF to_regclass('agent_runtime_native_events') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_expect_agent_runtime_core_event
            AFTER INSERT ON agent_runtime_native_events
            FOR EACH ROW EXECUTE FUNCTION audit_expect_agent_runtime_core_event()
        $trigger$;
    END IF;
END;
$audit_native_core_trigger$;

CREATE OR REPLACE FUNCTION audit_expect_agentops_agent_event()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    canonical_event_type VARCHAR(160);
BEGIN
    canonical_event_type := CASE lower(NEW.action)
        WHEN 'run_requested' THEN 'agent.run.requested'
        WHEN 'run_started' THEN 'agent.run.started'
        WHEN 'run_completed' THEN 'agent.run.completed'
        WHEN 'run_failed' THEN 'agent.run.failed'
        WHEN 'run_cancelled' THEN 'agent.run.cancelled'
        WHEN 'run_timed_out' THEN 'agent.run.timed_out'
        WHEN 'delegation_started' THEN 'agent.delegation.started'
        WHEN 'delegation_completed' THEN 'agent.delegation.completed'
        WHEN 'delegation_failed' THEN 'agent.delegation.failed'
        WHEN 'approval_requested' THEN 'agent.approval.requested'
        WHEN 'approval_approved' THEN 'agent.approval.approved'
        WHEN 'approval_rejected' THEN 'agent.approval.rejected'
        WHEN 'side_effect_completed' THEN 'agent.side_effect.completed'
        WHEN 'side_effect_failed' THEN 'agent.side_effect.failed'
        ELSE NULL
    END;

    IF canonical_event_type IS NOT NULL AND NEW.entity_id IS NOT NULL THEN
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection', canonical_event_type, NEW.created_at,
            'agentops', 'agentops_audit_events', NEW.id::TEXT, 0
        );
    END IF;
    RETURN NEW;
END;
$$;

DO $audit_agentops_expectation_trigger$
BEGIN
    IF to_regclass('agentops_audit_events') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_expect_agentops_agent_event
            AFTER INSERT ON agentops_audit_events
            FOR EACH ROW EXECUTE FUNCTION audit_expect_agentops_agent_event()
        $trigger$;
    END IF;
END;
$audit_agentops_expectation_trigger$;

CREATE OR REPLACE FUNCTION audit_guard_agentops_expectation_coordinates()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.entity_type IS DISTINCT FROM OLD.entity_type
       OR NEW.entity_id IS DISTINCT FROM OLD.entity_id
       OR NEW.action IS DISTINCT FROM OLD.action
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'AgentOps Audit expectation coordinates are immutable'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

DO $audit_agentops_guard_trigger$
BEGIN
    IF to_regclass('agentops_audit_events') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_guard_agentops_expectation_coordinates
            BEFORE UPDATE OF id, project_id, entity_type, entity_id, action, created_at
            ON agentops_audit_events
            FOR EACH ROW EXECUTE FUNCTION audit_guard_agentops_expectation_coordinates()
        $trigger$;
    END IF;
END;
$audit_agentops_guard_trigger$;

CREATE OR REPLACE FUNCTION audit_expect_legacy_agent_terminal()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NEW.status IN ('SUCCESS', 'FAILURE') THEN
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection',
            CASE WHEN NEW.status = 'SUCCESS'
                THEN 'agent.run.completed'
                ELSE 'agent.run.failed'
            END,
            COALESCE(NEW.completed_at, NEW.started_at, NEW.created_at),
            'legacy-agent-history', 'agent_execution_history', NEW.id::TEXT, 0
        );
    END IF;
    RETURN NEW;
END;
$$;

DO $audit_legacy_expectation_triggers$
BEGIN
    IF to_regclass('agent_execution_history') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_expect_legacy_agent_terminal_insert
            AFTER INSERT ON agent_execution_history
            FOR EACH ROW EXECUTE FUNCTION audit_expect_legacy_agent_terminal()
        $trigger$;
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_expect_legacy_agent_terminal_update
            AFTER UPDATE OF status, completed_at, started_at, created_at
            ON agent_execution_history
            FOR EACH ROW EXECUTE FUNCTION audit_expect_legacy_agent_terminal()
        $trigger$;
    END IF;
END;
$audit_legacy_expectation_triggers$;

CREATE OR REPLACE FUNCTION audit_guard_legacy_agent_expectation_coordinates()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('SUCCESS', 'FAILURE')
       AND (
           NEW.id IS DISTINCT FROM OLD.id
           OR NEW.agent_name IS DISTINCT FROM OLD.agent_name
           OR NEW.execution_id IS DISTINCT FROM OLD.execution_id
           OR NEW.project_id IS DISTINCT FROM OLD.project_id
           OR NEW.test_case_id IS DISTINCT FROM OLD.test_case_id
           OR NEW.status IS DISTINCT FROM OLD.status
           OR NEW.started_at IS DISTINCT FROM OLD.started_at
           OR NEW.completed_at IS DISTINCT FROM OLD.completed_at
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
       ) THEN
        RAISE EXCEPTION 'Legacy agent Audit expectation coordinates are immutable'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

DO $audit_legacy_guard_trigger$
BEGIN
    IF to_regclass('agent_execution_history') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_guard_legacy_agent_expectation_coordinates
            BEFORE UPDATE ON agent_execution_history
            FOR EACH ROW EXECUTE FUNCTION audit_guard_legacy_agent_expectation_coordinates()
        $trigger$;
    END IF;
END;
$audit_legacy_guard_trigger$;

-- The native event and durable delegation can be committed in either order. This helper mirrors
-- AgentRuntimeAuditProjectionRepository's exact, conflict-free coordinate join and is safe to
-- re-run because source identity plus source_sequence is the expectation primary key.
CREATE OR REPLACE FUNCTION audit_register_agent_delegation_expectations(
    requested_run_id UUID,
    requested_tool_call_id UUID
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    candidate RECORD;
    terminal_event_type VARCHAR(160);
    side_effect_event_type VARCHAR(160);
    terminal_occurred_at TIMESTAMPTZ;
BEGIN
    IF requested_run_id IS NULL OR requested_tool_call_id IS NULL THEN
        RETURN;
    END IF;

    FOR candidate IN
        SELECT decision.event_id AS decision_event_id,
               decision.created_at AS decision_created_at,
               decision.action_safety,
               observation.event_id AS observation_event_id,
               observation.outcome_status AS observation_status,
               observation.created_at AS observation_created_at,
               delegation.status AS delegation_status,
               delegation.completed_at AS delegation_completed_at
          FROM public.agent_runtime_native_events decision
     LEFT JOIN public.agent_runtime_native_events observation
            ON observation.run_id = decision.run_id
           AND observation.tool_call_id = decision.tool_call_id
           AND observation.event_type = 'OBSERVATION_COMMITTED'
          JOIN LATERAL (
               SELECT durable.handle_id,
                      durable.status,
                      durable.completed_at
                 FROM public.agent_async_delegations durable
                WHERE durable.parent_run_id = decision.run_id
                  AND durable.task_id = decision.task_id
                  AND durable.child_run_id IS NOT NULL
                  AND durable.child_run_id <> durable.parent_run_id
                  AND durable.child_execution_id <> durable.parent_execution_id
                  AND durable.child_run_id <> durable.child_execution_id
                  AND durable.parent_execution_id::TEXT = COALESCE(
                      decision.payload #>> '{observation,details,parentExecutionId}',
                      observation.payload #>> '{observation,details,parentExecutionId}'
                  )
                  AND durable.child_execution_id::TEXT = COALESCE(
                      decision.payload #>> '{observation,details,childExecutionId}',
                      observation.payload #>> '{observation,details,childExecutionId}'
                  )
                  AND NOT EXISTS (
                      SELECT 1
                        FROM public.agent_async_delegations conflicting
                       WHERE conflicting.handle_id <> durable.handle_id
                         AND conflicting.parent_run_id = durable.parent_run_id
                         AND conflicting.parent_execution_id = durable.parent_execution_id
                         AND conflicting.child_execution_id = durable.child_execution_id
                         AND conflicting.child_run_id IS DISTINCT FROM durable.child_run_id
                  )
                ORDER BY durable.created_at, durable.handle_id
                LIMIT 1
          ) delegation ON TRUE
         WHERE decision.run_id = requested_run_id
           AND decision.tool_call_id = requested_tool_call_id
           AND decision.event_type = 'DECISION_PENDING'
           AND decision.decision_type IN ('CALL_AGENT', 'DELEGATE_TASK')
    LOOP
        PERFORM public.audit_register_source_expectation(
            'agent-runtime-projection', 'agent.delegation.started',
            candidate.decision_created_at,
            'agent-runtime', 'agent_runtime_native_events',
            candidate.decision_event_id::TEXT, 0
        );

        IF candidate.observation_event_id IS NOT NULL
           AND candidate.observation_status <> 'PENDING_APPROVAL'
           AND candidate.delegation_status IN (
               'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED'
           ) THEN
            terminal_event_type := CASE
                WHEN candidate.delegation_status = 'SUCCEEDED'
                    THEN 'agent.delegation.completed'
                ELSE 'agent.delegation.failed'
            END;
            terminal_occurred_at := COALESCE(
                candidate.delegation_completed_at,
                candidate.observation_created_at
            );
            PERFORM public.audit_register_source_expectation(
                'agent-runtime-projection', terminal_event_type, terminal_occurred_at,
                'agent-runtime', 'agent_runtime_native_events',
                candidate.observation_event_id::TEXT, 1
            );

            IF candidate.action_safety = 'SIDE_EFFECT' THEN
                side_effect_event_type := CASE
                    WHEN candidate.delegation_status = 'SUCCEEDED'
                        THEN 'agent.side_effect.completed'
                    ELSE 'agent.side_effect.failed'
                END;
                PERFORM public.audit_register_source_expectation(
                    'agent-runtime-projection', side_effect_event_type, terminal_occurred_at,
                    'agent-runtime', 'agent_runtime_native_events',
                    candidate.observation_event_id::TEXT, 2
                );
            END IF;
        END IF;
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION audit_recheck_agent_delegation_from_native()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NEW.event_type IN ('DECISION_PENDING', 'OBSERVATION_COMMITTED') THEN
        PERFORM public.audit_register_agent_delegation_expectations(
            NEW.run_id, NEW.tool_call_id
        );
    END IF;
    RETURN NEW;
END;
$$;

-- Deferred execution sees the final native decision/observation set of the transaction.
DO $audit_native_delegation_trigger$
BEGIN
    IF to_regclass('agent_runtime_native_events') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE CONSTRAINT TRIGGER trg_audit_recheck_agent_delegation_from_native
            AFTER INSERT ON agent_runtime_native_events
            DEFERRABLE INITIALLY DEFERRED
            FOR EACH ROW EXECUTE FUNCTION audit_recheck_agent_delegation_from_native()
        $trigger$;
    END IF;
END;
$audit_native_delegation_trigger$;

CREATE OR REPLACE FUNCTION audit_recheck_agent_delegation_from_durable()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    matched_tool_call_id UUID;
BEGIN
    IF NEW.parent_run_id IS NULL
       OR NEW.parent_execution_id IS NULL
       OR NEW.child_execution_id IS NULL
       OR NEW.task_id IS NULL THEN
        RETURN NEW;
    END IF;

    FOR matched_tool_call_id IN
        SELECT DISTINCT decision.tool_call_id
          FROM public.agent_runtime_native_events decision
     LEFT JOIN public.agent_runtime_native_events observation
            ON observation.run_id = decision.run_id
           AND observation.tool_call_id = decision.tool_call_id
           AND observation.event_type = 'OBSERVATION_COMMITTED'
         WHERE decision.run_id = NEW.parent_run_id
           AND decision.task_id = NEW.task_id
           AND decision.event_type = 'DECISION_PENDING'
           AND decision.decision_type IN ('CALL_AGENT', 'DELEGATE_TASK')
           AND NEW.parent_execution_id::TEXT = COALESCE(
               decision.payload #>> '{observation,details,parentExecutionId}',
               observation.payload #>> '{observation,details,parentExecutionId}'
           )
           AND NEW.child_execution_id::TEXT = COALESCE(
               decision.payload #>> '{observation,details,childExecutionId}',
               observation.payload #>> '{observation,details,childExecutionId}'
           )
    LOOP
        PERFORM public.audit_register_agent_delegation_expectations(
            NEW.parent_run_id, matched_tool_call_id
        );
    END LOOP;
    RETURN NEW;
END;
$$;

DO $audit_durable_delegation_trigger$
BEGIN
    IF to_regclass('agent_async_delegations') IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_audit_recheck_agent_delegation_from_durable
            AFTER INSERT OR UPDATE OF
                status, completed_at, parent_run_id, parent_execution_id,
                child_run_id, child_execution_id, task_id
            ON agent_async_delegations
            FOR EACH ROW EXECUTE FUNCTION audit_recheck_agent_delegation_from_durable()
        $trigger$;
    END IF;
END;
$audit_durable_delegation_trigger$;

REVOKE ALL ON FUNCTION audit_expect_agent_runtime_core_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_agentops_agent_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_guard_agentops_expectation_coordinates() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_legacy_agent_terminal() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_guard_legacy_agent_expectation_coordinates() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_register_agent_delegation_expectations(UUID, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_recheck_agent_delegation_from_native() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_recheck_agent_delegation_from_durable() FROM PUBLIC;

COMMENT ON FUNCTION audit_register_agent_delegation_expectations(UUID, UUID) IS
    'Idempotently registers delegation expectations only from an exact, conflict-free native/durable coordinate chain.';
COMMENT ON FUNCTION audit_expect_agent_runtime_core_event() IS
    'Registers deterministic run, approval and non-delegation side-effect expectations from append-only native checkpoints.';
COMMENT ON FUNCTION audit_expect_agentops_agent_event() IS
    'Registers supported AgentOps lifecycle expectations without copying actor, details or display values.';
COMMENT ON FUNCTION audit_expect_legacy_agent_terminal() IS
    'Registers only SUCCESS/FAILURE legacy terminal expectations with privacy-minimal source coordinates.';
