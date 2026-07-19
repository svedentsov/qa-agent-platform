-- Export runtime expectations are derived from the durable export-job state machine, not from
-- audit_events or audit_event_outbox. Existing rows are intentionally not backfilled: only
-- source transitions committed after this migration enter the registered_at observation window.

ALTER TABLE audit_source_expectations
    DROP CONSTRAINT ck_audit_source_expectation_producer,
    ADD CONSTRAINT ck_audit_source_expectation_producer CHECK (producer_id IN (
        'iam-transactional-producer',
        'schedule-projection',
        'audit-retention-receipt-projector',
        'audit-export-service'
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
    ) NOT VALID;

ALTER TABLE audit_source_expectations
    VALIDATE CONSTRAINT ck_audit_source_expectation_contract;

CREATE OR REPLACE FUNCTION audit_expect_export_job_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NEW.status = 'PENDING' THEN
        PERFORM public.audit_register_source_expectation(
            'audit-export-service', 'audit.export.requested', NEW.created_at,
            'audit-export', 'export_job', NEW.job_id::TEXT, 0
        );
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_export_job_insert
AFTER INSERT ON audit_export_jobs
FOR EACH ROW EXECUTE FUNCTION audit_expect_export_job_insert();

CREATE OR REPLACE FUNCTION audit_expect_export_job_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    IF OLD.status = 'PROCESSING' AND NEW.status = 'COMPLETED' THEN
        PERFORM public.audit_register_source_expectation(
            'audit-export-service', 'audit.export.completed', NEW.completed_at,
            'audit-export', 'export_job', NEW.job_id::TEXT, 1
        );
    ELSIF OLD.status = 'PROCESSING' AND NEW.status = 'FAILED' THEN
        PERFORM public.audit_register_source_expectation(
            'audit-export-service', 'audit.export.failed', NEW.updated_at,
            'audit-export', 'export_job', NEW.job_id::TEXT, 1
        );
    ELSIF OLD.status = 'COMPLETED' AND NEW.status = 'DOWNLOADED' THEN
        PERFORM public.audit_register_source_expectation(
            'audit-export-service', 'audit.export.downloaded', NEW.updated_at,
            'audit-export', 'export_job', NEW.job_id::TEXT, 2
        );
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_expect_export_job_transition
AFTER UPDATE OF status ON audit_export_jobs
FOR EACH ROW
WHEN (OLD.status IS DISTINCT FROM NEW.status)
EXECUTE FUNCTION audit_expect_export_job_transition();

REVOKE ALL ON FUNCTION audit_expect_export_job_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_export_job_transition() FROM PUBLIC;

COMMENT ON FUNCTION audit_expect_export_job_insert() IS
    'Registers only the audit.export.requested expectation from a committed PENDING export-job insert.';
COMMENT ON FUNCTION audit_expect_export_job_transition() IS
    'Registers export terminal/download expectations only for guarded production status transitions.';
