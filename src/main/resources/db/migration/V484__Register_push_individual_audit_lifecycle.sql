-- Extend the closed Push Quality Audit source contract with the immutable
-- individual row command and terminal-attempt lifecycle.

DO $push_row_expectation_contract$
DECLARE
    current_definition TEXT;
    row_definition TEXT := $push_row_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_row_evaluation_command'
                AND (
                    (
                        expected_event_type =
                            'pushquality.row_evaluation.started'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_STARTED$'
                    )
                    OR (
                        expected_event_type =
                            'pushquality.row_evaluation.retry_requested'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_RETRY_REQUESTED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_row_evaluation_attempt'
                AND (
                    (
                        expected_event_type =
                            'pushquality.row_evaluation.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_COMPLETED$'
                    )
                    OR (
                        expected_event_type =
                            'pushquality.row_evaluation.failed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_FAILED$'
                    )
                )
            )
        )
    $push_row_check$;
BEGIN
    IF to_regclass('public.audit_source_expectations') IS NOT NULL THEN
        SELECT pg_get_expr(
                       constraint_definition.conbin,
                       constraint_definition.conrelid
               )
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

        IF position(
                'pushquality.row_evaluation.started'
                IN current_definition
        ) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_source_expectations '
                || 'DROP CONSTRAINT ck_audit_source_expectation_contract, '
                || 'ADD CONSTRAINT ck_audit_source_expectation_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                row_definition
            );
            ALTER TABLE audit_source_expectations
                VALIDATE CONSTRAINT ck_audit_source_expectation_contract;
        END IF;
    END IF;
END;
$push_row_expectation_contract$;

DO $push_row_receipt_contract$
DECLARE
    current_definition TEXT;
    row_definition TEXT := $push_row_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_row_evaluation_command'
                AND (
                    (
                        expected_event_type =
                            'pushquality.row_evaluation.started'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_STARTED$'
                    )
                    OR (
                        expected_event_type =
                            'pushquality.row_evaluation.retry_requested'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_RETRY_REQUESTED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_row_evaluation_attempt'
                AND (
                    (
                        expected_event_type =
                            'pushquality.row_evaluation.completed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_COMPLETED$'
                    )
                    OR (
                        expected_event_type =
                            'pushquality.row_evaluation.failed'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:ROW_EVALUATION_FAILED$'
                    )
                )
            )
        )
    $push_row_check$;
BEGIN
    IF to_regclass('public.audit_runtime_source_receipts') IS NOT NULL THEN
        SELECT pg_get_expr(
                       constraint_definition.conbin,
                       constraint_definition.conrelid
               )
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

        IF position(
                'pushquality.row_evaluation.started'
                IN current_definition
        ) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_runtime_source_receipts '
                || 'DROP CONSTRAINT ck_audit_runtime_receipt_contract, '
                || 'ADD CONSTRAINT ck_audit_runtime_receipt_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                row_definition
            );
            ALTER TABLE audit_runtime_source_receipts
                VALIDATE CONSTRAINT ck_audit_runtime_receipt_contract;
        END IF;
    END IF;
END;
$push_row_receipt_contract$;
