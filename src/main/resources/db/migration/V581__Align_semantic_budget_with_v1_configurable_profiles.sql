-- The durable ledger still admitted configurable evaluator calls only for the
-- retired V3 profile marker. Align it with the canonical V1 schema and with
-- the application planner's independent-per-evaluator limits.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $align_v1_configurable_evaluator_budget$
DECLARE
    function_signature REGPROCEDURE :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    function_definition TEXT;
    old_profile_gate TEXT := $old_profile_gate$
    IF active_profile_schema IS NULL
       OR active_profile_schema NOT IN (
        'push-evaluation-profile-v1',
        'push-evaluation-profile-v2',
        'push-evaluation-profile-v3'
    ) THEN
        RAISE EXCEPTION 'semantic budget profile schema is unsupported'
            USING ERRCODE = '23514';
    END IF;
    IF active_profile_schema = 'push-evaluation-profile-v3' THEN
        row_call_limit := 44;
        row_token_limit := 770048;
    ELSE
        row_call_limit := 19;
        row_token_limit := 32000;
    END IF;
$old_profile_gate$;
    new_profile_gate TEXT := $new_profile_gate$
    IF active_profile_schema IS NULL
       OR active_profile_schema <> 'push-evaluation-profile-v1' THEN
        RAISE EXCEPTION 'semantic budget profile schema is unsupported'
            USING ERRCODE = '23514';
    END IF;
    row_call_limit := 147;
    row_token_limit := 3500000;
$new_profile_gate$;
BEGIN
    SELECT pg_get_functiondef(function_signature)
      INTO function_definition;

    IF position(old_profile_gate IN function_definition) = 0
       OR position(
           'active_profile_schema <> ''push-evaluation-profile-v3'''
           IN function_definition
       ) = 0
       OR position(
           'row_configurable_evaluator_calls >= 25'
           IN function_definition
       ) = 0 THEN
        RAISE EXCEPTION
            'semantic budget function is not at the expected pre-V581 definition';
    END IF;

    function_definition := replace(
        function_definition,
        old_profile_gate,
        new_profile_gate
    );
    function_definition := replace(
        function_definition,
        'active_profile_schema <> ''push-evaluation-profile-v3''',
        'active_profile_schema <> ''push-evaluation-profile-v1'''
    );
    function_definition := replace(
        function_definition,
        'row_configurable_evaluator_calls >= 25',
        'row_configurable_evaluator_calls >= 128'
    );

    -- pg_get_functiondef returns CREATE OR REPLACE with the existing stable
    -- signature. Executing it in place preserves owner and grants; a global
    -- privilege reconciliation here would unnecessarily inspect unrelated
    -- bounded contexts.
    EXECUTE function_definition;
END
$align_v1_configurable_evaluator_budget$;

DO $assert_v1_configurable_evaluator_budget$
DECLARE
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE
    ) INTO function_definition;

    IF position('push-evaluation-profile-v2' IN function_definition) <> 0
       OR position('push-evaluation-profile-v3' IN function_definition) <> 0
       OR position('row_call_limit := 147' IN function_definition) = 0
       OR position('row_token_limit := 3500000' IN function_definition) = 0
       OR position(
           'row_configurable_evaluator_calls >= 128'
           IN function_definition
       ) = 0 THEN
        RAISE EXCEPTION
            'semantic budget function is not aligned with V1 configurable evaluators';
    END IF;
END
$assert_v1_configurable_evaluator_budget$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS
    'Durable V1 admission for up to 147 separate calls, 3500000 reserved tokens and 128 configurable evaluator calls per row.';
