-- Register Push Quality as a closed, privacy-minimal canonical Audit producer.
-- The source receipt coordinates are event-specific so distinct lifecycle facts for one
-- run/export cannot collide under the append-only source identity.

-- V467 used transport-oriented PASSED/FAILED values even though the public domain contract
-- already distinguishes READY from NEEDS_MAPPING. Preserve every existing row while bringing
-- the durable value into the canonical domain vocabulary.
ALTER TABLE push_evaluation_runs
    DROP CONSTRAINT IF EXISTS chk_push_evaluation_runs_preflight;

UPDATE push_evaluation_runs
   SET preflight_status = CASE preflight_status
       WHEN 'PASSED' THEN 'READY'
       WHEN 'FAILED' THEN 'NEEDS_MAPPING'
       ELSE preflight_status
   END
 WHERE preflight_status IN ('PASSED', 'FAILED');

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_preflight
        CHECK (preflight_status IN ('READY', 'NEEDS_MAPPING')) NOT VALID;

ALTER TABLE push_evaluation_runs
    VALIDATE CONSTRAINT chk_push_evaluation_runs_preflight;

DO $pushquality_expectation_producer$
DECLARE
    current_definition TEXT;
BEGIN
    -- Bounded V466 migration fixtures may intentionally omit the pre-existing Audit schema.
    -- A real upgrade always has it; when present, fail closed if its named contract disappeared.
    IF to_regclass('public.audit_source_expectations') IS NOT NULL THEN
        SELECT pg_get_expr(constraint_definition.conbin, constraint_definition.conrelid)
          INTO current_definition
          FROM pg_constraint constraint_definition
         WHERE constraint_definition.conrelid =
                   'public.audit_source_expectations'::regclass
           AND constraint_definition.conname =
                   'ck_audit_source_expectation_producer';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit source expectation producer contract is missing';
        END IF;

        IF position('pushquality-boundary' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_source_expectations '
                || 'DROP CONSTRAINT ck_audit_source_expectation_producer, '
                || 'ADD CONSTRAINT ck_audit_source_expectation_producer '
                || 'CHECK ((%s) OR producer_id = %L) NOT VALID',
                current_definition,
                'pushquality-boundary'
            );
            ALTER TABLE audit_source_expectations
                VALIDATE CONSTRAINT ck_audit_source_expectation_producer;
        END IF;
    END IF;
END;
$pushquality_expectation_producer$;

DO $pushquality_expectation_contract$
DECLARE
    current_definition TEXT;
    pushquality_definition TEXT := $pushquality_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_evaluation_lifecycle_event'
                AND (
                    (
                        expected_event_type = 'pushquality.upload.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:UPLOAD_COMPLETED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.preflight.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:PREFLIGHT_COMPLETED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.preflight.failed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:PREFLIGHT_FAILED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.evaluation.started'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EVALUATION_STARTED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_export_lifecycle_event'
                AND (
                    (
                        expected_event_type = 'pushquality.export.requested'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EXPORT_REQUESTED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.export.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EXPORT_COMPLETED$'
                    )
                )
            )
        )
    $pushquality_check$;
BEGIN
    IF to_regclass('public.audit_source_expectations') IS NOT NULL THEN
        SELECT pg_get_expr(constraint_definition.conbin, constraint_definition.conrelid)
          INTO current_definition
          FROM pg_constraint constraint_definition
         WHERE constraint_definition.conrelid =
                   'public.audit_source_expectations'::regclass
           AND constraint_definition.conname =
                   'ck_audit_source_expectation_contract';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit source expectation shape contract is missing';
        END IF;

        IF position('pushquality-boundary' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_source_expectations '
                || 'DROP CONSTRAINT ck_audit_source_expectation_contract, '
                || 'ADD CONSTRAINT ck_audit_source_expectation_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                pushquality_definition
            );
            ALTER TABLE audit_source_expectations
                VALIDATE CONSTRAINT ck_audit_source_expectation_contract;
        END IF;
    END IF;
END;
$pushquality_expectation_contract$;

DO $pushquality_receipt_producer$
DECLARE
    current_definition TEXT;
BEGIN
    IF to_regclass('public.audit_runtime_source_receipts') IS NOT NULL THEN
        SELECT pg_get_expr(constraint_definition.conbin, constraint_definition.conrelid)
          INTO current_definition
          FROM pg_constraint constraint_definition
         WHERE constraint_definition.conrelid =
                   'public.audit_runtime_source_receipts'::regclass
           AND constraint_definition.conname =
                   'ck_audit_runtime_receipt_producer';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit runtime receipt producer contract is missing';
        END IF;

        IF position('pushquality-boundary' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_runtime_source_receipts '
                || 'DROP CONSTRAINT ck_audit_runtime_receipt_producer, '
                || 'ADD CONSTRAINT ck_audit_runtime_receipt_producer '
                || 'CHECK ((%s) OR producer_id = %L) NOT VALID',
                current_definition,
                'pushquality-boundary'
            );
            ALTER TABLE audit_runtime_source_receipts
                VALIDATE CONSTRAINT ck_audit_runtime_receipt_producer;
        END IF;
    END IF;
END;
$pushquality_receipt_producer$;

DO $pushquality_receipt_contract$
DECLARE
    current_definition TEXT;
    pushquality_definition TEXT := $pushquality_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_evaluation_lifecycle_event'
                AND (
                    (
                        expected_event_type = 'pushquality.upload.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:UPLOAD_COMPLETED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.preflight.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:PREFLIGHT_COMPLETED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.preflight.failed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:PREFLIGHT_FAILED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.evaluation.started'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EVALUATION_STARTED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_export_lifecycle_event'
                AND (
                    (
                        expected_event_type = 'pushquality.export.requested'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EXPORT_REQUESTED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.export.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:EXPORT_COMPLETED$'
                    )
                )
            )
        )
    $pushquality_check$;
BEGIN
    IF to_regclass('public.audit_runtime_source_receipts') IS NOT NULL THEN
        SELECT pg_get_expr(constraint_definition.conbin, constraint_definition.conrelid)
          INTO current_definition
          FROM pg_constraint constraint_definition
         WHERE constraint_definition.conrelid =
                   'public.audit_runtime_source_receipts'::regclass
           AND constraint_definition.conname =
                   'ck_audit_runtime_receipt_contract';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit runtime receipt shape contract is missing';
        END IF;

        IF position('pushquality-boundary' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_runtime_source_receipts '
                || 'DROP CONSTRAINT ck_audit_runtime_receipt_contract, '
                || 'ADD CONSTRAINT ck_audit_runtime_receipt_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                pushquality_definition
            );
            ALTER TABLE audit_runtime_source_receipts
                VALIDATE CONSTRAINT ck_audit_runtime_receipt_contract;
        END IF;
    END IF;
END;
$pushquality_receipt_contract$;

DO $pushquality_audit_retention$
BEGIN
    IF to_regclass('public.audit_retention_policies') IS NOT NULL THEN
        INSERT INTO audit_retention_policies (
            retention_class, retain_for, enabled, updated_by, policy_version
        ) VALUES (
            'PUSH_QUALITY_AUDIT',
            INTERVAL '365 days',
            TRUE,
            'PCQG-E0-08_APPROVED',
            1
        )
        ON CONFLICT (retention_class) DO UPDATE
           SET retain_for = EXCLUDED.retain_for,
               enabled = EXCLUDED.enabled,
               updated_by = EXCLUDED.updated_by
         WHERE audit_retention_policies.retain_for IS DISTINCT FROM EXCLUDED.retain_for
            OR audit_retention_policies.enabled IS DISTINCT FROM EXCLUDED.enabled
            OR audit_retention_policies.updated_by IS DISTINCT FROM EXCLUDED.updated_by;
    END IF;
END;
$pushquality_audit_retention$;

COMMENT ON CONSTRAINT chk_push_evaluation_runs_preflight ON push_evaluation_runs IS
    'Canonical preflight outcome: READY permits explicit start; NEEDS_MAPPING keeps a draft editable.';
