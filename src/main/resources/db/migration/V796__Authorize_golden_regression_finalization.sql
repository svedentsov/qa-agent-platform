-- Regression finalization is distinct from independent release materialization.
-- Retain every existing execution invariant, adding only a curator operation.
DO $$
DECLARE
    existing_definition TEXT;
    updated_definition TEXT;
BEGIN
    SELECT pg_get_constraintdef(oid) INTO STRICT existing_definition
      FROM pg_constraint
     WHERE conrelid='public.push_quality_golden_ai_execution_receipts'::regclass
       AND conname='ck_push_quality_golden_ai_exec_values_v771';
    updated_definition := replace(existing_definition,
        '''MATERIALIZE_RELEASE''',
        '''MATERIALIZE_RELEASE'', ''FINALIZE_REGRESSION''');
    IF updated_definition = existing_definition THEN
        RAISE EXCEPTION 'Expected Golden curator operation constraint is missing';
    END IF;
    ALTER TABLE public.push_quality_golden_ai_execution_receipts
        DROP CONSTRAINT ck_push_quality_golden_ai_exec_values_v771;
    EXECUTE 'ALTER TABLE public.push_quality_golden_ai_execution_receipts ADD CONSTRAINT '
        || 'ck_push_quality_golden_ai_exec_values_v771 ' || updated_definition;
END;
$$;
