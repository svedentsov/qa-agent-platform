-- Shared SECURITY DEFINER row persistence runs with a restricted search_path.
-- Its invoker triggers must not inherit that path (which hides application
-- relations), or the caller's temporary-table precedence. Qualify their exact
-- application relations and retain pg_catalog,pg_temp without adding public
-- to the search path. Preserve signatures, owners and existing execute ACLs.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

DO $pin_diagnostic_guard_resolution$
DECLARE target_function TEXT; is_definer BOOLEAN; result_type OID;
    function_id OID; prior_owner OID; prior_acl ACLITEM[]; definition TEXT;
BEGIN
    FOREACH target_function IN ARRAY ARRAY[
        'guard_push_evaluator_test_run',
        'guard_push_evaluator_test_run_item',
        'check_push_evaluator_test_selection_count',
        'guard_push_diagnostic_operational_run',
        'guard_push_diagnostic_operational_evaluation',
        'reject_push_diagnostic_legacy_queue',
        'guard_push_evaluator_test_work',
        'revoke_cancelled_push_evaluator_test_authority',
        'guard_cancelled_diagnostic_attempt_v784'
    ] LOOP
        SELECT function.oid,function.prosecdef,function.prorettype,function.proowner,function.proacl
            INTO function_id,is_definer,result_type,prior_owner,prior_acl
        FROM pg_catalog.pg_proc function JOIN pg_catalog.pg_namespace schema ON schema.oid=function.pronamespace
        WHERE schema.nspname='public' AND function.proname=target_function AND function.pronargs=0;
        IF NOT FOUND OR is_definer OR result_type<>'pg_catalog.trigger'::regtype THEN
            RAISE EXCEPTION 'Unexpected diagnostic guard security shape: %',target_function;
        END IF;
        definition := pg_get_functiondef(function_id);
        -- Match complete relation/type identifiers, including DECLARE record
        -- types and relations added by later cancellation guard upgrades.
        definition := regexp_replace(definition,
            '\m(push_evaluator_test_runs|push_evaluator_test_run_items|push_quality_datasets|push_quality_dataset_revisions|push_quality_dataset_revision_items|push_evaluator_template_versions|push_evaluation_runs|push_evaluation_rows|push_row_evaluations|push_semantic_stage_attempts|push_semantic_budget_reservations|push_semantic_execution_approvals)\M',
            'public.\1','g');
        definition := replace(definition,'public.public.','public.');
        EXECUTE definition;
        EXECUTE format('ALTER FUNCTION public.%I() SET search_path = pg_catalog, pg_temp',target_function);
        IF EXISTS(SELECT 1 FROM pg_catalog.pg_proc WHERE oid=function_id
            AND prosrc ~* '\m(FROM|JOIN|UPDATE|INTO)[[:space:]]+push_[a-z0-9_]+\M') THEN
            RAISE EXCEPTION 'Diagnostic guard still contains an unqualified application relation: %',target_function;
        END IF;
        IF EXISTS(SELECT 1 FROM pg_catalog.pg_proc WHERE oid=function_id
            AND (proowner IS DISTINCT FROM prior_owner OR proacl IS DISTINCT FROM prior_acl OR prosecdef)) THEN
            RAISE EXCEPTION 'Diagnostic guard owner or execute ACL changed';
        END IF;
    END LOOP;
END;
$pin_diagnostic_guard_resolution$;
