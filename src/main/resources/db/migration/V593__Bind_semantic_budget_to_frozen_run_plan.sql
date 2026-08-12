-- A configurable profile executes one independent LLM call per evaluator and
-- row. Fixed run-wide limits (2,000 calls / 5M tokens / 2h) silently starved
-- valid large plans even though every row remained within its own bounds.
-- Derive the durable limits from the immutable run snapshot instead.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $bind_semantic_budget_to_frozen_run_plan$
DECLARE
    function_signature REGPROCEDURE :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    function_definition TEXT;
    old_declarations TEXT := $old_declarations$
    active_profile_schema VARCHAR(80);
    row_call_limit INTEGER;
    row_token_limit BIGINT;
$old_declarations$;
    new_declarations TEXT := $new_declarations$
    active_profile_schema VARCHAR(80);
    expected_rows INTEGER;
    evaluator_binding_count INTEGER;
    attempts_per_row INTEGER;
    row_call_limit INTEGER;
    row_token_limit BIGINT;
    run_call_limit BIGINT;
    run_token_limit BIGINT;
    run_wall_time INTERVAL;
    paused_duration INTERVAL;
$new_declarations$;
    old_profile_query TEXT := $old_profile_query$
    SELECT profile.profile_schema_version
      INTO active_profile_schema
      FROM public.push_evaluation_runs run
      JOIN public.push_evaluation_profiles profile
        ON profile.id = run.profile_id
       AND profile.project_id = run.project_id
     WHERE run.project_id = p_project_id
       AND run.id = p_run_id;
$old_profile_query$;
    new_profile_query TEXT := $new_profile_query$
    SELECT profile.profile_schema_version,
           run.total_rows,
           jsonb_array_length(COALESCE(
               run.input_snapshot_json #>
                   '{profileRuntime,evaluatorPublication,bindings}',
               '[]'::jsonb
           ))
      INTO active_profile_schema,
           expected_rows,
           evaluator_binding_count
      FROM public.push_evaluation_runs run
      JOIN public.push_evaluation_profiles profile
        ON profile.id = run.profile_id
       AND profile.project_id = run.project_id
     WHERE run.project_id = p_project_id
       AND run.id = p_run_id;
$new_profile_query$;
    old_profile_limits TEXT := $old_profile_limits$
    row_call_limit := 147;
    row_token_limit := 3500000;
$old_profile_limits$;
    new_profile_limits TEXT := $new_profile_limits$
    IF expected_rows IS NULL
       OR expected_rows < 1
       OR expected_rows > 100000
       OR evaluator_binding_count IS NULL
       OR evaluator_binding_count < 1
       OR evaluator_binding_count > 128 THEN
        RAISE EXCEPTION 'semantic budget run snapshot is invalid'
            USING ERRCODE = '23514';
    END IF;
    row_call_limit := 147;
    row_token_limit := 3500000;
    attempts_per_row := LEAST(128, evaluator_binding_count * 2);
    run_call_limit := expected_rows::BIGINT * attempts_per_row;
    run_token_limit := expected_rows::BIGINT * LEAST(
        3500000::BIGINT,
        evaluator_binding_count::BIGINT * 2 * 24576
    );
    run_wall_time := GREATEST(
        INTERVAL '2 hours',
        (run_call_limit * 90) * INTERVAL '1 second'
    );
$new_profile_limits$;
    old_decision TEXT := $old_decision$
    decision := CASE
        WHEN scope_now > budget_started_at + INTERVAL '2 hours'
            THEN 'WALL_TIME_EXHAUSTED'
        WHEN run_reserved_calls >= 2000
            THEN 'RUN_CALL_BUDGET_EXHAUSTED'
        WHEN run_reserved_tokens + requested_tokens > 5000000
            THEN 'RUN_TOKEN_BUDGET_EXHAUSTED'
$old_decision$;
    new_decision TEXT := $new_decision$
    SELECT COALESCE(
               SUM(resume_event.occurred_at - pause_event.occurred_at),
               INTERVAL '0 seconds'
           )
      INTO paused_duration
      FROM public.push_evaluation_state_events pause_event
      JOIN LATERAL (
          SELECT MIN(resumed.occurred_at) AS occurred_at
            FROM public.push_evaluation_state_events resumed
           WHERE resumed.run_id = pause_event.run_id
             AND resumed.sequence_number > pause_event.sequence_number
             AND resumed.reason_code = 'USER_RESUMED'
      ) resume_event ON resume_event.occurred_at IS NOT NULL
     WHERE pause_event.run_id = p_run_id
       AND pause_event.reason_code = 'USER_PAUSE_REQUESTED';

    decision := CASE
        WHEN scope_now > budget_started_at
            + paused_duration + run_wall_time
            THEN 'WALL_TIME_EXHAUSTED'
        WHEN run_reserved_calls >= run_call_limit
            THEN 'RUN_CALL_BUDGET_EXHAUSTED'
        WHEN run_reserved_tokens + requested_tokens > run_token_limit
            THEN 'RUN_TOKEN_BUDGET_EXHAUSTED'
$new_decision$;
BEGIN
    SELECT pg_get_functiondef(function_signature)
      INTO function_definition;

    IF position(old_declarations IN function_definition) = 0
       OR position(old_profile_query IN function_definition) = 0
       OR position(old_profile_limits IN function_definition) = 0
       OR position(old_decision IN function_definition) = 0 THEN
        RAISE EXCEPTION
            'semantic budget function is not at the expected pre-V593 definition';
    END IF;

    function_definition := replace(
        function_definition,
        old_declarations,
        new_declarations
    );
    function_definition := replace(
        function_definition,
        old_profile_query,
        new_profile_query
    );
    function_definition := replace(
        function_definition,
        old_profile_limits,
        new_profile_limits
    );
    function_definition := replace(
        function_definition,
        old_decision,
        new_decision
    );

    EXECUTE function_definition;
END
$bind_semantic_budget_to_frozen_run_plan$;

DO $assert_frozen_run_plan_budget$
DECLARE
    function_definition TEXT;
BEGIN
    SELECT pg_get_functiondef(
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE
    ) INTO function_definition;

    IF position('run.total_rows' IN function_definition) = 0
       OR position(
           '{profileRuntime,evaluatorPublication,bindings}'
           IN function_definition
       ) = 0
       OR position(
           'run_call_limit := expected_rows::BIGINT * attempts_per_row'
           IN function_definition
       ) = 0
       OR position(
           'run_reserved_tokens + requested_tokens > run_token_limit'
           IN function_definition
       ) = 0
       OR position('USER_PAUSE_REQUESTED' IN function_definition) = 0
       OR position('USER_RESUMED' IN function_definition) = 0
       OR position(
           'row_configurable_evaluator_calls >= 128'
           IN function_definition
       ) = 0
       OR position('p_reserved_input_tokens < 1' IN function_definition) = 0
       OR position('p_reserved_output_tokens < 1' IN function_definition) = 0
       OR position('run_reserved_calls >= 2000' IN function_definition) <> 0
       OR position('requested_tokens > 5000000' IN function_definition) <> 0 THEN
        RAISE EXCEPTION
            'semantic budget is not bound to the frozen run plan';
    END IF;
END
$assert_frozen_run_plan_budget$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS
    'Durable V1 admission derived from immutable row/evaluator cardinality, with one bounded retry per evaluator and paused time excluded.';
