-- Standalone diagnostics use the existing serialized ledger and actual run/row
-- anchors. Their execution schema is explicit; no synthetic profile is created.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $admit_diagnostic_semantic_budget$
DECLARE
    signature REGPROCEDURE := 'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    definition TEXT;
    old_query TEXT := $old_query$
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
$old_query$;
    new_query TEXT := $new_query$
    SELECT CASE WHEN run.evaluator_test_run_id IS NULL THEN profile.profile_schema_version
                ELSE 'push-evaluator-test-runtime-v1' END,
           run.total_rows,
           jsonb_array_length(COALESCE(CASE WHEN run.evaluator_test_run_id IS NULL
               THEN run.input_snapshot_json #> '{profileRuntime,evaluatorPublication,bindings}'
               ELSE diagnostic.execution_material->'bindings' END, '[]'::jsonb))
      INTO active_profile_schema, expected_rows, evaluator_binding_count
      FROM public.push_evaluation_runs run
      LEFT JOIN public.push_evaluation_profiles profile
        ON profile.id=run.profile_id AND profile.project_id=run.project_id
      LEFT JOIN public.push_evaluator_test_runs diagnostic
        ON diagnostic.id=run.evaluator_test_run_id AND diagnostic.project_id=run.project_id
     WHERE run.project_id=p_project_id AND run.id=p_run_id
       AND (run.evaluator_test_run_id IS NULL OR (
           diagnostic.id=run.id AND run.profile_id IS NULL AND run.profile_version IS NULL
           AND diagnostic.item_count=run.total_rows AND diagnostic.item_count BETWEEN 1 AND 20
           AND diagnostic.dependency_fingerprint=run.config_fingerprint
           AND diagnostic.dependency_snapshot->>'mechanism'='LLM'
           AND run.input_snapshot_json #> '{evaluatorTestRuntime,material}'=diagnostic.execution_material
           AND run.input_snapshot_json #> '{evaluatorTestRuntime,dependencies}'=diagnostic.dependency_snapshot
       ));
    IF active_profile_schema='push-evaluator-test-runtime-v1' AND (
        evaluator_binding_count IS DISTINCT FROM 1 OR p_semantic_task_type<>'CONFIGURABLE_EVALUATOR_EXECUTE'
        OR NOT EXISTS (
            SELECT 1 FROM public.push_row_evaluations evaluation
            JOIN public.push_evaluator_test_run_items selected
              ON selected.execution_item_id=evaluation.source_row_id AND selected.run_id=evaluation.source_run_id
                 AND selected.project_id=evaluation.project_id
            WHERE evaluation.id=p_row_evaluation_id AND evaluation.project_id=p_project_id
                AND evaluation.source_run_id=p_run_id AND evaluation.profile_version IS NULL
                AND NOT evaluation.contributes_to_batch_verdict
        )) THEN
        RAISE EXCEPTION 'diagnostic budget scope is invalid' USING ERRCODE='23514';
    END IF;
$new_query$;
    old_limits TEXT := $old_limits$
    row_call_limit := 147;
    row_token_limit := 3500000;
$old_limits$;
    new_limits TEXT := $new_limits$
    row_call_limit := CASE WHEN active_profile_schema='push-evaluator-test-runtime-v1' THEN 2 ELSE 147 END;
    row_token_limit := CASE WHEN active_profile_schema='push-evaluator-test-runtime-v1' THEN 49152 ELSE 3500000 END;
$new_limits$;
BEGIN
    SELECT pg_get_functiondef(signature) INTO definition;
    IF position(old_query IN definition)=0 OR position(old_limits IN definition)=0
        OR position('active_profile_schema <> ''push-evaluation-profile-v1''' IN definition)=0
        OR position('run_call_limit := expected_rows::BIGINT * attempts_per_row' IN definition)=0
        OR position('push-semantic-budget:' IN definition)=0 THEN
        RAISE EXCEPTION 'semantic budget function is not at the expected pre-V779 definition';
    END IF;
    definition := replace(definition,old_query,new_query);
    definition := replace(definition,old_limits,new_limits);
    definition := replace(definition,'active_profile_schema <> ''push-evaluation-profile-v1''',
        'active_profile_schema NOT IN (''push-evaluation-profile-v1'', ''push-evaluator-test-runtime-v1'')');
    IF position('IF existing_matches IS NULL THEN' IN definition)=0 THEN
        RAISE EXCEPTION 'semantic budget idempotency boundary is unavailable';
    END IF;
    definition := replace(definition,'IF existing_matches IS NULL THEN',$new_attempt$
    IF existing_matches IS NULL THEN
        IF active_profile_schema='push-evaluator-test-runtime-v1' AND NOT EXISTS (
            SELECT 1 FROM public.push_evaluator_test_runs diagnostic
            JOIN public.push_evaluator_test_run_items selected
              ON selected.run_id=diagnostic.id AND selected.project_id=diagnostic.project_id
            JOIN public.push_row_evaluations evaluation
              ON evaluation.source_row_id=selected.execution_item_id AND evaluation.source_run_id=diagnostic.id
                 AND evaluation.project_id=diagnostic.project_id
            WHERE diagnostic.id=p_run_id AND diagnostic.project_id=p_project_id
                AND diagnostic.status='RUNNING' AND selected.status='RUNNING' AND evaluation.id=p_row_evaluation_id
        ) THEN
            RAISE EXCEPTION 'diagnostic attempt is not active' USING ERRCODE='23514';
        END IF;
$new_attempt$);
    -- Preserve signature, owner, ACL, shared advisory lock, idempotency and usage
    -- settlement. Existing profile ceilings and decisions remain unchanged.
    EXECUTE definition;
END
$admit_diagnostic_semantic_budget$;

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(UUID,UUID,UUID,UUID,UUID,UUID,VARCHAR,INTEGER,INTEGER) IS
    'Shared durable admission from frozen execution cardinality. Standalone diagnostics: 1 evaluator, 1..20 selected rows, at most 2 attempts/49152 reserved tokens per row; no profile or production verdict authority.';
