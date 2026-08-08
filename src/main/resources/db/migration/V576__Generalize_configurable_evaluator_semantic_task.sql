-- Replace the family-specific semantic task coordinate with the common
-- configurable-evaluator coordinate. Historical migrations remain immutable;
-- this migration updates the resulting schema and any retained exact lineage.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TEMP TABLE configurable_evaluator_task_constraints
ON COMMIT DROP
AS
SELECT constraint_row.conrelid,
       constraint_row.conname,
       pg_get_constraintdef(constraint_row.oid) AS definition
  FROM pg_constraint constraint_row
 WHERE constraint_row.contype = 'c'
   AND pg_get_constraintdef(constraint_row.oid)
       LIKE '%TONE_OF_VOICE_EVALUATE%';

DO $drop_family_specific_task_constraints$
DECLARE
    constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT *
          FROM configurable_evaluator_task_constraints
         ORDER BY conrelid::REGCLASS::TEXT, conname
    LOOP
        EXECUTE format(
            'ALTER TABLE %s DROP CONSTRAINT %I',
            constraint_row.conrelid::REGCLASS,
            constraint_row.conname
        );
    END LOOP;
END
$drop_family_specific_task_constraints$;

DO $replace_family_specific_task_values$
DECLARE
    task_column RECORD;
BEGIN
    FOR task_column IN
        SELECT table_schema, table_name, column_name
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name LIKE 'push\_%' ESCAPE '\'
           AND column_name IN ('task_type', 'semantic_task_type')
         ORDER BY table_name, column_name
    LOOP
        EXECUTE format(
            'UPDATE %I.%I SET %I = $1 WHERE %I = $2',
            task_column.table_schema,
            task_column.table_name,
            task_column.column_name,
            task_column.column_name
        ) USING
            'CONFIGURABLE_EVALUATOR_EXECUTE',
            'TONE_OF_VOICE_EVALUATE';
    END LOOP;
END
$replace_family_specific_task_values$;

DO $restore_generic_task_constraints$
DECLARE
    constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT *
          FROM configurable_evaluator_task_constraints
         ORDER BY conrelid::REGCLASS::TEXT, conname
    LOOP
        EXECUTE format(
            'ALTER TABLE %s ADD CONSTRAINT %I %s',
            constraint_row.conrelid::REGCLASS,
            constraint_row.conname,
            replace(
                constraint_row.definition,
                'TONE_OF_VOICE_EVALUATE',
                'CONFIGURABLE_EVALUATOR_EXECUTE'
            )
        );
    END LOOP;
END
$restore_generic_task_constraints$;

-- The budget function is recreated with the same stable signature so callers
-- do not need a second public database API. Its returned counters, decisions
-- and task admission are renamed to describe all configurable evaluators.
DO $generalize_configurable_evaluator_budget$
DECLARE
    function_signature REGPROCEDURE :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(function_signature)
      INTO function_definition;

    IF position('TONE_OF_VOICE_EVALUATE' IN function_definition) = 0
       OR position('row_tone_of_voice_calls >= 25' IN function_definition) = 0
       OR position('row_call_limit := 44' IN function_definition) = 0
       OR position('row_token_limit := 770048' IN function_definition) = 0 THEN
        RAISE EXCEPTION
            'semantic budget function is not at the expected v571 definition';
    END IF;

    function_definition := replace(
        function_definition,
        'TONE_OF_VOICE_TASK_NOT_ADMITTED',
        'CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED'
    );
    function_definition := replace(
        function_definition,
        'TONE_OF_VOICE_CALL_BUDGET_EXHAUSTED',
        'CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED'
    );
    function_definition := replace(
        function_definition,
        'TONE_OF_VOICE_EVALUATE',
        'CONFIGURABLE_EVALUATOR_EXECUTE'
    );
    function_definition := replace(
        function_definition,
        'tone_of_voice',
        'configurable_evaluator'
    );

    DROP FUNCTION public.reserve_push_semantic_budget_attempt_schema_aware(
        UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
    );
    EXECUTE function_definition;

    -- Reapply the existing exact-role grant and owner/security checks to the
    -- recreated function with its unchanged signature.
    PERFORM public.reconcile_application_security_definer_privileges();
END
$generalize_configurable_evaluator_budget$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS
    'Durable schema-aware admission: managed profiles allow 44 calls, 770048 reserved tokens and 25 isolated configurable evaluator calls per row.';

DO $assert_family_specific_task_removed$
DECLARE
    task_column RECORD;
    remaining BIGINT;
BEGIN
    IF EXISTS (
        SELECT 1
          FROM pg_constraint constraint_row
         WHERE constraint_row.contype = 'c'
           AND pg_get_constraintdef(constraint_row.oid)
               LIKE '%TONE_OF_VOICE_EVALUATE%'
    ) THEN
        RAISE EXCEPTION
            'family-specific semantic task constraint remains after v576';
    END IF;

    FOR task_column IN
        SELECT table_schema, table_name, column_name
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name LIKE 'push\_%' ESCAPE '\'
           AND column_name IN ('task_type', 'semantic_task_type')
         ORDER BY table_name, column_name
    LOOP
        EXECUTE format(
            'SELECT count(*) FROM %I.%I WHERE %I = $1',
            task_column.table_schema,
            task_column.table_name,
            task_column.column_name
        ) INTO remaining USING 'TONE_OF_VOICE_EVALUATE';
        IF remaining <> 0 THEN
            RAISE EXCEPTION
                'family-specific semantic task rows remain in %.%',
                task_column.table_name,
                task_column.column_name;
        END IF;
    END LOOP;
END
$assert_family_specific_task_removed$;
