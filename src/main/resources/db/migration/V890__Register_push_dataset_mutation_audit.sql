-- Register content-free canonical dataset mutation sources for the Push Quality Audit boundary.
-- Source coordinates are deterministic technical UUIDs plus fixed lifecycle labels; dataset values,
-- oracle content and model exchange payloads never enter either ledger.

DO $push_dataset_expectation_contract$
DECLARE
    current_definition TEXT;
    dataset_definition TEXT := $push_dataset_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_dataset_mutation'
                AND (
                    (
                        expected_event_type = 'pushquality.dataset.created'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_CREATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.updated'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_UPDATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.archived'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ARCHIVED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.created'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_CREATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.updated'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_UPDATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.archived'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_ARCHIVED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_dataset_revision'
                AND expected_event_type = 'pushquality.dataset.revision.created'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_REVISION_CREATED$'
            )
        )
    $push_dataset_check$;
BEGIN
    IF to_regclass('public.audit_source_expectations') IS NOT NULL THEN
        SELECT pg_get_expr(contract.conbin, contract.conrelid)
          INTO current_definition
          FROM pg_constraint contract
         WHERE contract.conrelid = 'public.audit_source_expectations'::regclass
           AND contract.conname = 'ck_audit_source_expectation_contract';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION 'Required Audit source expectation shape contract is missing';
        END IF;

        IF position('pushquality.dataset.created' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_source_expectations '
                || 'DROP CONSTRAINT ck_audit_source_expectation_contract, '
                || 'ADD CONSTRAINT ck_audit_source_expectation_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                dataset_definition
            );
            ALTER TABLE audit_source_expectations
                VALIDATE CONSTRAINT ck_audit_source_expectation_contract;
        END IF;
    END IF;
END;
$push_dataset_expectation_contract$;

DO $push_dataset_receipt_contract$
DECLARE
    current_definition TEXT;
    dataset_definition TEXT := $push_dataset_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_sequence = 0
        AND (
            (
                source_record_type = 'push_dataset_mutation'
                AND (
                    (
                        expected_event_type = 'pushquality.dataset.created'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_CREATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.updated'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_UPDATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.archived'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ARCHIVED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.created'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_CREATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.updated'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_UPDATED$'
                    )
                    OR (
                        expected_event_type = 'pushquality.dataset.item.archived'
                        AND source_record_id ~
                            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_ARCHIVED$'
                    )
                )
            )
            OR (
                source_record_type = 'push_dataset_revision'
                AND expected_event_type = 'pushquality.dataset.revision.created'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_REVISION_CREATED$'
            )
        )
    $push_dataset_check$;
BEGIN
    IF to_regclass('public.audit_runtime_source_receipts') IS NOT NULL THEN
        SELECT pg_get_expr(contract.conbin, contract.conrelid)
          INTO current_definition
          FROM pg_constraint contract
         WHERE contract.conrelid = 'public.audit_runtime_source_receipts'::regclass
           AND contract.conname = 'ck_audit_runtime_receipt_contract';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION 'Required Audit runtime receipt shape contract is missing';
        END IF;

        IF position('pushquality.dataset.created' IN current_definition) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_runtime_source_receipts '
                || 'DROP CONSTRAINT ck_audit_runtime_receipt_contract, '
                || 'ADD CONSTRAINT ck_audit_runtime_receipt_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                dataset_definition
            );
            ALTER TABLE audit_runtime_source_receipts
                VALIDATE CONSTRAINT ck_audit_runtime_receipt_contract;
        END IF;
    END IF;
END;
$push_dataset_receipt_contract$;
