-- Preserve bounded operator diagnostics for assistant failures and make every terminal failure
-- an independently measurable source fact for the canonical Audit projector.

-- Audit/IAM migration verification intentionally boots bounded module schemas which do not
-- contain the orchestration journal. Keep the cross-module projection optional there while
-- still installing the complete contract in the production schema.
DO $assistant_failure_diagnostics_schema$
BEGIN
    IF to_regclass('public.assistant_turn_event_journal') IS NOT NULL THEN
        ALTER TABLE assistant_turn_event_journal
            ADD COLUMN IF NOT EXISTS technical_diagnostics JSONB;

        IF NOT EXISTS (
            SELECT 1
              FROM pg_constraint
             WHERE conrelid = 'public.assistant_turn_event_journal'::regclass
               AND conname = 'chk_assistant_turn_technical_diagnostics'
        ) THEN
            ALTER TABLE assistant_turn_event_journal
                ADD CONSTRAINT chk_assistant_turn_technical_diagnostics CHECK (
                    technical_diagnostics IS NULL
                    OR (
                        jsonb_typeof(technical_diagnostics) = 'object'
                        AND octet_length(technical_diagnostics::text) <= 49152
                    )
                );
        END IF;

        COMMENT ON COLUMN assistant_turn_event_journal.technical_diagnostics IS
            'Restricted bounded diagnostics: exception types, safe messages and stack coordinates only; prompts and responses are forbidden.';
    END IF;
END;
$assistant_failure_diagnostics_schema$;

ALTER TABLE audit_source_expectations
    DROP CONSTRAINT ck_audit_source_expectation_producer,
    ADD CONSTRAINT ck_audit_source_expectation_producer CHECK (producer_id IN (
        'iam-transactional-producer',
        'schedule-projection',
        'audit-retention-receipt-projector',
        'audit-export-service',
        'agent-runtime-projection',
        'assistant-turn-projection',
        'authentication-boundary',
        'authorization-boundary',
        'system-settings-boundary',
        'integration-boundary',
        'audit-sensitive-view-boundary'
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
        OR (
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
        OR (
            producer_id = 'audit-retention-receipt-projector'
            AND source_system = 'audit_retention'
            AND source_record_type = 'purge_run'
            AND source_sequence = 0
            AND expected_event_type = 'audit.retention.completed'
        )
        OR (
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
        OR (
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
        OR (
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
        OR (
            producer_id = 'agent-runtime-projection'
            AND source_system = 'legacy-agent-history'
            AND source_record_type = 'agent_execution_history'
            AND source_sequence = 0
            AND expected_event_type IN ('agent.run.completed', 'agent.run.failed')
        )
        OR (
            producer_id = 'assistant-turn-projection'
            AND source_system = 'assistant-runtime'
            AND source_record_type = 'assistant_turn_event_journal'
            AND source_sequence = 0
            AND expected_event_type = 'assistant.turn.failed'
        )
        OR (
            producer_id = 'authentication-boundary'
            AND source_system = 'auth'
            AND source_sequence = 0
            AND (
                (source_record_type = 'login_attempt' AND expected_event_type IN (
                    'auth.login.succeeded', 'auth.login.failed', 'auth.login.throttled'
                ))
                OR (source_record_type = 'reauthentication_attempt' AND expected_event_type IN (
                    'auth.reauthentication.succeeded', 'auth.login.failed', 'auth.login.throttled'
                ))
                OR (source_record_type = 'logout_request'
                    AND expected_event_type = 'auth.logout.completed')
            )
        )
        OR (
            producer_id = 'authorization-boundary'
            AND source_system = 'iam'
            AND source_record_type = 'authorization_decision'
            AND source_sequence = 0
            AND expected_event_type = 'authorization.request.denied'
        )
        OR (
            producer_id = 'system-settings-boundary'
            AND source_system = 'settings'
            AND source_record_type = 'system_settings_mutation'
            AND source_sequence = 0
            AND expected_event_type = 'system.settings.updated'
        )
        OR (
            producer_id = 'integration-boundary'
            AND source_system = 'integration'
            AND source_sequence = 0
            AND (
                (source_record_type = 'integration_configuration_mutation'
                    AND expected_event_type = 'integration.configuration.updated')
                OR (source_record_type = 'integration_delivery_attempt'
                    AND expected_event_type IN (
                        'integration.delivery.completed', 'integration.delivery.failed'
                    ))
            )
        )
        OR (
            producer_id = 'audit-sensitive-view-boundary'
            AND source_system = 'audit-api'
            AND source_record_type = 'sensitive_view'
            AND source_sequence = 0
            AND expected_event_type = 'audit.event.sensitive_viewed'
        )
    ) NOT VALID;

ALTER TABLE audit_source_expectations
    VALIDATE CONSTRAINT ck_audit_source_expectation_contract;

CREATE OR REPLACE FUNCTION audit_expect_assistant_turn_failure()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NEW.event_type = 'failed' AND NEW.terminal THEN
        PERFORM public.audit_register_source_expectation(
            'assistant-turn-projection',
            'assistant.turn.failed',
            COALESCE((NEW.envelope_json ->> 'occurredAt')::timestamptz, NEW.created_at),
            'assistant-runtime',
            'assistant_turn_event_journal',
            NEW.event_id::text,
            0
        );
    END IF;
    RETURN NEW;
END;
$$;

DO $assistant_failure_expectation_trigger$
BEGIN
    IF to_regclass('public.assistant_turn_event_journal') IS NOT NULL
       AND NOT EXISTS (
           SELECT 1
             FROM pg_trigger trigger_definition
             JOIN pg_class relation_definition
               ON relation_definition.oid = trigger_definition.tgrelid
             JOIN pg_namespace relation_namespace
               ON relation_namespace.oid = relation_definition.relnamespace
            WHERE relation_namespace.nspname = 'public'
              AND relation_definition.relname = 'assistant_turn_event_journal'
              AND trigger_definition.tgname = 'trg_audit_expect_assistant_turn_failure'
              AND NOT trigger_definition.tgisinternal
       ) THEN
        CREATE TRIGGER trg_audit_expect_assistant_turn_failure
        AFTER INSERT ON assistant_turn_event_journal
        FOR EACH ROW EXECUTE FUNCTION audit_expect_assistant_turn_failure();
    END IF;
END;
$assistant_failure_expectation_trigger$;

-- Existing terminal failures are intentionally projected as well. They cannot gain a missing
-- historical stack trace, but the UI can state that limitation explicitly.
DO $assistant_failure_expectation_backfill$
BEGIN
    IF to_regclass('public.assistant_turn_event_journal') IS NOT NULL THEN
        PERFORM audit_register_source_expectation(
            'assistant-turn-projection',
            'assistant.turn.failed',
            COALESCE((journal.envelope_json ->> 'occurredAt')::timestamptz, journal.created_at),
            'assistant-runtime',
            'assistant_turn_event_journal',
            journal.event_id::text,
            0
        )
        FROM assistant_turn_event_journal journal
        WHERE journal.event_type = 'failed'
          AND journal.terminal = TRUE;
    END IF;
END;
$assistant_failure_expectation_backfill$;

REVOKE ALL ON FUNCTION audit_expect_assistant_turn_failure() FROM PUBLIC;

DO $assistant_failure_diagnostics_privileges$
BEGIN
    IF to_regclass('public.assistant_turn_event_journal') IS NOT NULL
       AND EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE assistant_turn_event_journal TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE assistant_turn_event_journal FROM qa_runtime;
    END IF;

    IF to_regclass('public.assistant_turn_event_journal') IS NOT NULL
       AND EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        GRANT SELECT ON TABLE assistant_turn_event_journal TO qa_audit_query;
    END IF;
END;
$assistant_failure_diagnostics_privileges$;
