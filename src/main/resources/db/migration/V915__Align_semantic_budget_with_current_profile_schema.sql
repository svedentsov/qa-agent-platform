-- PCQG-E2-18/20: profile publication moved to v2, but semantic admission still
-- rejected that schema before reserving a call. Update both admission guards;
-- retain the separate diagnostic runtime, immutable snapshots and all limits.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $align_current_profile_budget$
DECLARE
    signature REGPROCEDURE := 'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::regprocedure;
    definition TEXT;
    old_guard TEXT := 'active_profile_schema NOT IN (''push-evaluation-profile-v1'', ''push-evaluator-test-runtime-v1'')';
    current_guard TEXT := 'active_profile_schema NOT IN (''push-evaluation-profile-v2'', ''push-evaluator-test-runtime-v1'')';
BEGIN
    SELECT pg_get_functiondef(signature) INTO STRICT definition;
    IF (length(definition) - length(replace(definition, old_guard, ''))) / length(old_guard) <> 2
        OR position('check_push_project_semantic_budget' IN definition) = 0
        OR position('run_call_limit := expected_rows::BIGINT * attempts_per_row' IN definition) = 0
        OR position('push-semantic-budget:' IN definition) = 0 THEN
        RAISE EXCEPTION 'semantic budget function is not at the expected pre-V915 definition';
    END IF;
    -- CREATE OR REPLACE preserves owner and EXECUTE ACL. The rest of the
    -- function (project binding, frozen plan, idempotency, cancellation,
    -- shared quota, usage accounting, SECURITY DEFINER/search_path) is intact.
    EXECUTE replace(definition, old_guard, current_guard);
END
$align_current_profile_budget$;
