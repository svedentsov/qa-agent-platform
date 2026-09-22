-- P2 dataset lifecycle/review receipts: allow only deterministic IDs and labels.
-- No dataset input, oracle, review narrative or model payload enters these contracts.

DO $push_dataset_review_audit_contract$
DECLARE
    current_definition TEXT;
    relation_name TEXT;
    constraint_name TEXT;
    dataset_review_definition TEXT := $push_dataset_review_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_record_type = 'push_dataset_mutation'
        AND source_sequence = 0
        AND (
            (
                expected_event_type = 'pushquality.dataset.restored'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_RESTORED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.deleted'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_DELETED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.item.restored'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_RESTORED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.item.deleted'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_DELETED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.item.labeled'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_LABELED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.item.reviewed'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_REVIEWED$'
            )
            OR (
                expected_event_type = 'pushquality.dataset.item.adjudicated'
                AND source_record_id ~
                    '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_ITEM_ADJUDICATED$'
            )
        )
    $push_dataset_review_check$;
BEGIN
    FOR relation_name, constraint_name IN
        SELECT *
          FROM (VALUES
              ('audit_source_expectations', 'ck_audit_source_expectation_contract'),
              ('audit_runtime_source_receipts', 'ck_audit_runtime_receipt_contract')
          ) AS contracts(relation_name, constraint_name)
    LOOP
        IF to_regclass('public.' || relation_name) IS NULL THEN
            CONTINUE;
        END IF;

        EXECUTE format(
            'SELECT pg_get_expr(contract.conbin, contract.conrelid) '
            || 'FROM pg_constraint contract '
            || 'WHERE contract.conrelid = %L::regclass '
            || 'AND contract.conname = %L',
            'public.' || relation_name,
            constraint_name
        ) INTO current_definition;

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit % shape contract is missing',
                relation_name;
        END IF;

        IF position(
            'pushquality.dataset.item.labeled' IN current_definition
        ) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.%I '
                || 'DROP CONSTRAINT %I, '
                || 'ADD CONSTRAINT %I CHECK ((%s) OR (%s)) NOT VALID',
                relation_name,
                constraint_name,
                constraint_name,
                current_definition,
                dataset_review_definition
            );
            EXECUTE format(
                'ALTER TABLE public.%I VALIDATE CONSTRAINT %I',
                relation_name,
                constraint_name
            );
        END IF;
    END LOOP;
END;
$push_dataset_review_audit_contract$;
