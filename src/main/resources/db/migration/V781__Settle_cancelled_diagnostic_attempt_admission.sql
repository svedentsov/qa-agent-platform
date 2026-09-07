-- A cancelled diagnostic has no permission for another provider call. Return
-- a typed rejection so the common runtime can terminalize its queued attempt;
-- a SQL exception here would leave that attempt queued forever on recovery.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $settle_cancelled_diagnostic_admission$
DECLARE
    signature REGPROCEDURE := 'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::REGPROCEDURE;
    definition TEXT;
    active_scope TEXT := 'AND diagnostic.status=''RUNNING'' AND selected.status=''RUNNING'' AND evaluation.id=p_row_evaluation_id';
BEGIN
    SELECT pg_get_functiondef(signature) INTO definition;
    IF position(active_scope IN definition)=0 OR position('decision := CASE' IN definition)=0
        OR position('IF existing_matches IS TRUE THEN' IN definition)=0
        OR position('push-semantic-budget:' IN definition)=0 THEN
        RAISE EXCEPTION 'semantic admission is not at the expected pre-V781 definition';
    END IF;
    definition := replace(definition,active_scope,
        'AND ((diagnostic.status=''RUNNING'' AND selected.status=''RUNNING'') OR diagnostic.status IN (''CANCEL_REQUESTED'',''CANCELLED'')) AND evaluation.id=p_row_evaluation_id');
    definition := replace(definition,'IF existing_matches IS TRUE THEN',$cancel_reserved_queue$
    IF existing_matches IS TRUE AND active_profile_schema='push-evaluator-test-runtime-v1' AND EXISTS (
        SELECT 1 FROM public.push_evaluator_test_runs diagnostic
        JOIN public.push_semantic_stage_attempts attempt ON attempt.project_id=diagnostic.project_id AND attempt.run_id=diagnostic.id
        WHERE diagnostic.project_id=p_project_id AND diagnostic.id=p_run_id
            AND diagnostic.status IN ('CANCEL_REQUESTED','CANCELLED') AND attempt.id=p_attempt_id AND attempt.status='QUEUED'
    ) THEN
        decision := 'EXECUTION_CANCELLED';
        replay := FALSE;
        RETURN NEXT;
        RETURN;
    END IF;
    IF existing_matches IS TRUE THEN
$cancel_reserved_queue$);
    definition := replace(definition,'decision := CASE',$cancel_decision$
    decision := CASE
        WHEN active_profile_schema='push-evaluator-test-runtime-v1' AND EXISTS (
            SELECT 1 FROM public.push_evaluator_test_runs diagnostic
            WHERE diagnostic.project_id=p_project_id AND diagnostic.id=p_run_id
                AND diagnostic.status IN ('CANCEL_REQUESTED','CANCELLED')
        ) THEN 'EXECUTION_CANCELLED'
$cancel_decision$);
    -- Retain reservations and actual usage even when a reservation made before
    -- a crash has never reached RUNNING. Replaying it must not start a new call
    -- after cancellation. RUNNING/terminal accounting replays remain unchanged.
    EXECUTE definition;
END
$settle_cancelled_diagnostic_admission$;
