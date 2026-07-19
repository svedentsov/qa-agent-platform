-- Close the remaining runtime-completeness gap with privacy-minimal source receipts written at
-- domain boundaries before canonical Audit producers. Receipts contain no actor, target, IP,
-- credential, setting value or integration payload. Historical operations are not backfilled.

ALTER TABLE audit_source_expectations
    DROP CONSTRAINT ck_audit_source_expectation_producer,
    ADD CONSTRAINT ck_audit_source_expectation_producer CHECK (producer_id IN (
        'iam-transactional-producer',
        'schedule-projection',
        'audit-retention-receipt-projector',
        'audit-export-service',
        'agent-runtime-projection',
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
            AND expected_event_type IN (
                'agent.run.completed',
                'agent.run.failed'
            )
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

CREATE TABLE audit_runtime_source_receipts (
    producer_id          VARCHAR(100) NOT NULL,
    expected_event_type  VARCHAR(160) NOT NULL,
    occurred_at          TIMESTAMPTZ NOT NULL,
    source_system        VARCHAR(80) NOT NULL,
    source_record_type   VARCHAR(100) NOT NULL,
    source_record_id     VARCHAR(200) NOT NULL,
    source_sequence      BIGINT NOT NULL,
    registered_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    PRIMARY KEY (source_system, source_record_type, source_record_id, source_sequence),
    CONSTRAINT ck_audit_runtime_receipt_producer CHECK (producer_id IN (
        'authentication-boundary',
        'authorization-boundary',
        'system-settings-boundary',
        'integration-boundary',
        'audit-sensitive-view-boundary'
    )),
    CONSTRAINT ck_audit_runtime_receipt_event_type CHECK (
        expected_event_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,}$'
    ),
    CONSTRAINT ck_audit_runtime_receipt_source_id CHECK (
        btrim(source_record_id) <> '' AND source_record_id !~ E'[\r\n]'
    ),
    CONSTRAINT ck_audit_runtime_receipt_sequence CHECK (source_sequence = 0),
    CONSTRAINT ck_audit_runtime_receipt_contract CHECK (
        (
            producer_id = 'authentication-boundary'
            AND source_system = 'auth'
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
            AND expected_event_type = 'authorization.request.denied'
        )
        OR (
            producer_id = 'system-settings-boundary'
            AND source_system = 'settings'
            AND source_record_type = 'system_settings_mutation'
            AND expected_event_type = 'system.settings.updated'
        )
        OR (
            producer_id = 'integration-boundary'
            AND source_system = 'integration'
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
            AND expected_event_type = 'audit.event.sensitive_viewed'
        )
    )
);

CREATE INDEX ix_audit_runtime_source_receipts_registered
    ON audit_runtime_source_receipts (registered_at, producer_id);

CREATE OR REPLACE FUNCTION audit_reject_runtime_source_receipt_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Audit runtime source receipts are append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_runtime_source_receipts_append_only
BEFORE UPDATE OR DELETE ON audit_runtime_source_receipts
FOR EACH ROW EXECUTE FUNCTION audit_reject_runtime_source_receipt_mutation();

CREATE TRIGGER trg_audit_runtime_source_receipts_reject_truncate
BEFORE TRUNCATE ON audit_runtime_source_receipts
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_runtime_source_receipt_mutation();

CREATE OR REPLACE FUNCTION audit_expect_runtime_source_receipt()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    PERFORM public.audit_register_source_expectation(
        NEW.producer_id,
        NEW.expected_event_type,
        NEW.occurred_at,
        NEW.source_system,
        NEW.source_record_type,
        NEW.source_record_id,
        NEW.source_sequence
    );
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_runtime_source_receipt
AFTER INSERT ON audit_runtime_source_receipts
FOR EACH ROW EXECUTE FUNCTION audit_expect_runtime_source_receipt();

REVOKE ALL ON FUNCTION audit_reject_runtime_source_receipt_mutation() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_runtime_source_receipt() FROM PUBLIC;

DO $audit_runtime_source_receipt_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE audit_runtime_source_receipts TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE audit_runtime_source_receipts FROM qa_runtime;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        GRANT SELECT ON TABLE audit_runtime_source_receipts TO qa_audit_query;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_runtime_source_receipts
            FROM qa_audit_query;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        REVOKE ALL ON TABLE audit_runtime_source_receipts FROM qa_audit_retention;
    END IF;
END;
$audit_runtime_source_receipt_privileges$;

COMMENT ON TABLE audit_runtime_source_receipts IS
    'Append-only privacy-minimal source facts written outside canonical Audit producers.';
COMMENT ON COLUMN audit_runtime_source_receipts.source_record_id IS
    'Stable technical UUID/coordinate only; actor, target, payload and display values are forbidden.';
