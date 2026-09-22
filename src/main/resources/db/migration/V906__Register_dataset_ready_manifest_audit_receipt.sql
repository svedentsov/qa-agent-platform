-- P2 immutable ready-manifest receipt: only safe manifest coordinates are allowed.
-- It carries no input, oracle, review narrative, trace or model payload.

DO $push_dataset_ready_manifest_audit_contract$
DECLARE
    current_definition TEXT;
    relation_name TEXT;
    constraint_name TEXT;
    ready_manifest_definition TEXT := $push_dataset_ready_manifest_check$
        producer_id = 'pushquality-boundary'
        AND source_system = 'pushquality'
        AND source_record_type = 'push_dataset_manifest'
        AND source_sequence = 0
        AND expected_event_type = 'pushquality.dataset.ready.published'
        AND source_record_id ~
            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}:DATASET_READY_PUBLISHED$'
    $push_dataset_ready_manifest_check$;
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
            'pushquality.dataset.ready.published' IN current_definition
        ) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.%I '
                || 'DROP CONSTRAINT %I, '
                || 'ADD CONSTRAINT %I CHECK ((%s) OR (%s)) NOT VALID',
                relation_name,
                constraint_name,
                constraint_name,
                current_definition,
                ready_manifest_definition
            );
            EXECUTE format(
                'ALTER TABLE public.%I VALIDATE CONSTRAINT %I',
                relation_name,
                constraint_name
            );
        END IF;
    END LOOP;
END;
$push_dataset_ready_manifest_audit_contract$;
