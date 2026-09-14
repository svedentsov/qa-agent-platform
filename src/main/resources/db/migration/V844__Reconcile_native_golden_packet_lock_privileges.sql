-- The narrowly fenced native packet lock is a deliberate runtime capability.
-- Keep the owner-only ACL reconciler and the production startup probe in agreement.
SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';
DO $$
DECLARE definition TEXT;
    anchor TEXT := quote_literal('public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)');
    addition TEXT := quote_literal('public.lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)');
BEGIN
    SELECT pg_get_functiondef('public.reconcile_application_security_definer_privileges()'::regprocedure) INTO definition;
    IF definition IS NULL OR (length(definition)-length(replace(definition,anchor,'')))/length(anchor)<>1
        OR position(addition IN definition)>0 THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_PRIVILEGE_RECONCILER_SHAPE_CHANGED' USING ERRCODE='23514';
    END IF;
    EXECUTE replace(definition,anchor,anchor||','||E'\n        '||addition);
END $$;
SELECT public.reconcile_application_security_definer_privileges();
COMMENT ON FUNCTION public.reconcile_application_security_definer_privileges() IS
    'Owner-only global capability reconciliation, including the exact live-run-fenced native Golden packet lock. No runtime/PUBLIC access to reconciliation.';
