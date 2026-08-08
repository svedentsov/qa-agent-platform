-- Forward-only alignment of the durable provider budget with the application
-- planner. Published configurable profiles may select all fifteen ToV
-- families in addition to the bounded initial, verification and remediation
-- stages. Earlier applied migrations remain immutable.

DO $expand_configurable_evaluator_semantic_budget$
DECLARE
    function_signature REGPROCEDURE :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(function_signature)
      INTO function_definition;

    IF position('row_call_limit := 27' IN function_definition) = 0
       OR position('row_token_limit := 97536' IN function_definition) = 0
       OR position('row_tone_of_voice_calls >= 8' IN function_definition) = 0 THEN
        RAISE EXCEPTION
            'schema-aware semantic budget function is not at the expected v527 definition';
    END IF;

    function_definition := replace(
        function_definition,
        'row_call_limit := 27',
        'row_call_limit := 34'
    );
    function_definition := replace(
        function_definition,
        'row_token_limit := 97536',
        'row_token_limit := 327680'
    );
    function_definition := replace(
        function_definition,
        'row_tone_of_voice_calls >= 8',
        'row_tone_of_voice_calls >= 15'
    );

    EXECUTE function_definition;
END
$expand_configurable_evaluator_semantic_budget$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS
    'Durable schema-aware semantic admission: v3 profiles allow 34 calls, 327680 reserved tokens and 15 ToV family calls per row.';
