-- Forward-only alignment for isolated configurable evaluator execution.
-- Every semantic Tone of Voice rule gets its own provider request, including
-- rules which share a family. Earlier applied migrations remain immutable.

DO $isolate_configurable_evaluator_semantic_calls$
DECLARE
    function_signature REGPROCEDURE :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(function_signature)
      INTO function_definition;

    IF position('row_call_limit := 34' IN function_definition) = 0
       OR position('row_token_limit := 327680' IN function_definition) = 0
       OR position('row_tone_of_voice_calls >= 15' IN function_definition) = 0 THEN
        RAISE EXCEPTION
            'schema-aware semantic budget function is not at the expected v570 definition';
    END IF;

    function_definition := replace(
        function_definition,
        'row_call_limit := 34',
        'row_call_limit := 44'
    );
    function_definition := replace(
        function_definition,
        'row_token_limit := 327680',
        'row_token_limit := 770048'
    );
    function_definition := replace(
        function_definition,
        'row_tone_of_voice_calls >= 15',
        'row_tone_of_voice_calls >= 25'
    );

    EXECUTE function_definition;
END
$isolate_configurable_evaluator_semantic_calls$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS
    'Durable schema-aware admission: v3 profiles allow 44 calls, 770048 reserved tokens and 25 isolated ToV rule calls per row.';
