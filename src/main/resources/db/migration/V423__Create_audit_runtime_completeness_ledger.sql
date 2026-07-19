-- Runtime completeness must start outside the canonical Audit writer.  This ledger is populated
-- from independent, durable source rows; audit_events and audit_event_outbox are deliberately not
-- accepted as expectation sources because they cannot expose an omitted producer call.
--
-- Historical source rows are intentionally not backfilled in this migration.  Production rollout
-- observes a bounded post-migration window first; any historical backfill requires a separately
-- approved, resumable operator command and domain-owner mapping approval.

CREATE TABLE audit_source_expectations (
    producer_id          VARCHAR(100) NOT NULL,
    expected_event_type  VARCHAR(160) NOT NULL,
    expected_at          TIMESTAMPTZ NOT NULL,
    source_system        VARCHAR(80) NOT NULL,
    source_record_type   VARCHAR(100) NOT NULL,
    source_record_id     VARCHAR(200) NOT NULL,
    source_sequence      BIGINT NOT NULL,
    registered_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    PRIMARY KEY (source_system, source_record_type, source_record_id, source_sequence),
    CONSTRAINT ck_audit_source_expectation_producer CHECK (producer_id IN (
        'iam-transactional-producer',
        'schedule-projection',
        'audit-retention-receipt-projector'
    )),
    CONSTRAINT ck_audit_source_expectation_event_type CHECK (
        expected_event_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,}$'
    ),
    CONSTRAINT ck_audit_source_expectation_source_id CHECK (
        btrim(source_record_id) <> '' AND source_record_id !~ E'[\r\n]'
    ),
    CONSTRAINT ck_audit_source_expectation_sequence CHECK (source_sequence >= 0),
    CONSTRAINT ck_audit_source_expectation_contract CHECK (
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
    )
);

CREATE INDEX ix_audit_source_expectations_window
    ON audit_source_expectations (registered_at, producer_id);
CREATE INDEX ix_audit_source_expectations_producer_window
    ON audit_source_expectations (producer_id, registered_at);

CREATE OR REPLACE FUNCTION audit_reject_source_expectation_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Audit source expectations are append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_source_expectations_append_only
BEFORE UPDATE OR DELETE ON audit_source_expectations
FOR EACH ROW EXECUTE FUNCTION audit_reject_source_expectation_mutation();

CREATE TRIGGER trg_audit_source_expectations_reject_truncate
BEFORE TRUNCATE ON audit_source_expectations
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_source_expectation_mutation();

CREATE OR REPLACE FUNCTION audit_register_source_expectation(
    expected_producer_id VARCHAR,
    expected_type VARCHAR,
    occurred_at TIMESTAMPTZ,
    expected_source_system VARCHAR,
    expected_source_record_type VARCHAR,
    expected_source_record_id VARCHAR,
    expected_source_sequence BIGINT
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    inserted_rows INTEGER;
BEGIN
    INSERT INTO public.audit_source_expectations (
        producer_id, expected_event_type, expected_at,
        source_system, source_record_type, source_record_id, source_sequence
    ) VALUES (
        expected_producer_id, expected_type, occurred_at,
        expected_source_system, expected_source_record_type,
        expected_source_record_id, expected_source_sequence
    )
    ON CONFLICT (source_system, source_record_type, source_record_id, source_sequence)
    DO NOTHING;

    GET DIAGNOSTICS inserted_rows = ROW_COUNT;
    IF inserted_rows = 0 AND NOT EXISTS (
        SELECT 1
          FROM public.audit_source_expectations expectation
         WHERE expectation.source_system = expected_source_system
           AND expectation.source_record_type = expected_source_record_type
           AND expectation.source_record_id = expected_source_record_id
           AND expectation.source_sequence = expected_source_sequence
           AND expectation.producer_id = expected_producer_id
           AND expectation.expected_event_type = expected_type
           AND expectation.expected_at = occurred_at
    ) THEN
        RAISE EXCEPTION 'Audit source identity was reused with a different expectation'
            USING ERRCODE = '23505';
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION audit_expect_iam_security_event()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    canonical_event_type VARCHAR(160);
BEGIN
    canonical_event_type := CASE NEW.event_type
        WHEN 'INITIAL_ADMIN_BOOTSTRAPPED' THEN 'access.bootstrap.completed'
        WHEN 'EMERGENCY_ADMIN_RECOVERED' THEN 'access.recovery.completed'
        WHEN 'USER_CREATED' THEN 'access.user.created'
        WHEN 'USER_PROFILE_UPDATED' THEN 'access.user.profile_updated'
        WHEN 'USER_ACCESS_REPLACED' THEN 'access.user.permissions_replaced'
        WHEN 'USER_TEMPORARY_PASSWORD_RESET' THEN 'access.user.temporary_password_reset'
        WHEN 'USER_PASSWORD_CHANGED' THEN 'access.user.password_changed'
        WHEN 'USER_SESSIONS_REVOKED' THEN 'access.user.sessions_revoked'
        WHEN 'ROLE_PERMISSIONS_REPLACED' THEN 'access.role.permissions_replaced'
        ELSE NULL
    END;

    IF canonical_event_type IS NOT NULL THEN
        PERFORM public.audit_register_source_expectation(
            'iam-transactional-producer', canonical_event_type, NEW.occurred_at,
            'iam', 'iam_security_audit_events', NEW.id::TEXT, 0
        );
    END IF;

    IF NEW.event_type = 'USER_PROFILE_UPDATED'
       AND (NEW.metadata #>> '{before,status}')
           IS DISTINCT FROM (NEW.metadata #>> '{after,status}')
    THEN
        PERFORM public.audit_register_source_expectation(
            'iam-transactional-producer', 'access.user.status_changed', NEW.occurred_at,
            'iam', 'iam_security_audit_events', NEW.id::TEXT, 1
        );
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_iam_security_event
AFTER INSERT ON iam_security_audit_events
FOR EACH ROW EXECUTE FUNCTION audit_expect_iam_security_event();

CREATE OR REPLACE FUNCTION audit_expect_schedule_event()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    canonical_event_type VARCHAR(160);
BEGIN
    canonical_event_type := CASE NEW.action
        WHEN 'execute' THEN 'system.scheduler.job_started'
        WHEN 'retry' THEN 'system.scheduler.job_started'
        WHEN 'complete' THEN 'system.scheduler.job_completed'
        WHEN 'complete_with_warnings' THEN 'system.scheduler.job_completed'
        WHEN 'fail' THEN 'system.scheduler.job_failed'
        WHEN 'retry_exhausted' THEN 'system.scheduler.job_failed'
        WHEN 'cancel' THEN 'system.scheduler.job_failed'
        -- The mapper's fail-closed default is a failed scheduler event.  Registering the same
        -- expectation here ensures a newly introduced/invalid source action cannot disappear
        -- merely because the asynchronous projector has not learned it yet.
        ELSE 'system.scheduler.job_failed'
    END;

    IF canonical_event_type IS NOT NULL THEN
        PERFORM public.audit_register_source_expectation(
            'schedule-projection', canonical_event_type, NEW.created_at,
            'schedule', 'schedule_audit_events', NEW.id::TEXT, 0
        );
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_schedule_event
AFTER INSERT ON schedule_audit_events
FOR EACH ROW EXECUTE FUNCTION audit_expect_schedule_event();

CREATE OR REPLACE FUNCTION audit_guard_schedule_expectation_coordinates()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
            OR NEW.action IS DISTINCT FROM OLD.action
            OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Schedule Audit expectation coordinates are immutable' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_guard_schedule_expectation_coordinates
BEFORE UPDATE OF id, action, created_at ON schedule_audit_events
FOR EACH ROW EXECUTE FUNCTION audit_guard_schedule_expectation_coordinates();

CREATE OR REPLACE FUNCTION audit_expect_retention_receipt()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    PERFORM public.audit_register_source_expectation(
        'audit-retention-receipt-projector', 'audit.retention.completed', NEW.executed_at,
        'audit_retention', 'purge_run', NEW.run_id::TEXT, 0
    );
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_retention_receipt
AFTER INSERT ON audit_retention_purge_runs
FOR EACH ROW EXECUTE FUNCTION audit_expect_retention_receipt();

REVOKE ALL ON FUNCTION audit_register_source_expectation(
    VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR, VARCHAR, VARCHAR, BIGINT
) FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_iam_security_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_schedule_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_retention_receipt() FROM PUBLIC;

DO $audit_runtime_completeness_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT ON TABLE audit_source_expectations TO qa_runtime;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_source_expectations FROM qa_runtime;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        GRANT SELECT ON TABLE audit_source_expectations TO qa_audit_query;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_source_expectations FROM qa_audit_query;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        REVOKE ALL ON TABLE audit_source_expectations FROM qa_audit_retention;
    END IF;
END;
$audit_runtime_completeness_privileges$;

COMMENT ON TABLE audit_source_expectations IS
    'Privacy-minimal append-only expected source identities registered outside canonical Audit producers.';
COMMENT ON COLUMN audit_source_expectations.source_record_id IS
    'Stable technical source coordinate only; actor, target, request payload and display values are forbidden.';
