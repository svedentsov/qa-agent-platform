-- Execution-regression reviews have their own finalized dataset and do not
-- belong to the independent source corpus. Their local ordinals must not shift
-- the contiguous executable release order. All existing lineage checks remain.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';
DO $migration$
DECLARE
    definition TEXT;
    anchor TEXT := 'AND ordered_wave.golden_dataset_id = ordered_unit.golden_dataset_id';
BEGIN
    SELECT pg_get_functiondef('public.validate_push_quality_golden_ds_release_v769()'::regprocedure)
      INTO definition;
    IF definition IS NULL OR (length(definition)-length(replace(definition,anchor,'')))/length(anchor) <> 1 THEN
        RAISE EXCEPTION 'GOLDEN_RELEASE_ORDER_VALIDATOR_SHAPE_CHANGED' USING ERRCODE='23514';
    END IF;
    definition := replace(definition, anchor, anchor || E'\n           AND ordered_wave.source_purpose = ''INDEPENDENT_SOURCE''');
    EXECUTE definition;
END $migration$;
