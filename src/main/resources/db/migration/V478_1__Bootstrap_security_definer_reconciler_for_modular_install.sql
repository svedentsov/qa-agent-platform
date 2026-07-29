-- Full installations already own the V464 reconciliation entry point. Reduced
-- Push Quality installations used by module acceptance tests legitimately start
-- at the V466 baseline, so provide an owner-only no-op predecessor for V479.
-- V479 immediately wraps it with the exact Push Quality ACL reconciliation.

DO $bootstrap_security_definer_reconciler$
BEGIN
    IF to_regprocedure(
        'public.reconcile_application_security_definer_privileges()'
    ) IS NULL THEN
        EXECUTE $function$
            CREATE FUNCTION public.reconcile_application_security_definer_privileges()
            RETURNS VOID
            LANGUAGE plpgsql
            SECURITY INVOKER
            SET search_path = pg_catalog, public, pg_temp
            AS $body$
            BEGIN
                NULL;
            END;
            $body$
        $function$;
    END IF;
END;
$bootstrap_security_definer_reconciler$;

REVOKE ALL ON FUNCTION
    public.reconcile_application_security_definer_privileges()
    FROM PUBLIC;

COMMENT ON FUNCTION
    public.reconcile_application_security_definer_privileges() IS
    'Owner-only predecessor for full or modular V479 ACL reconciliation.';
