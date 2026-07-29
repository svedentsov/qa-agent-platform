-- V473 introduced one owner-executed helper that the runtime needs in order to
-- finalize immutable content-retention deadlines. Extend the owner-only ACL
-- reconciliation entry point with that exact signature.

ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v464;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_pushquality_retention$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    signature CONSTANT TEXT :=
        'public.resolve_push_content_revision_retention(uuid,uuid)';
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V479 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v464();

    resolved_oid := to_regprocedure(signature)::OID;
    IF resolved_oid IS NULL THEN
        RAISE EXCEPTION
            'V479 Push Quality allowlist function is missing: %',
            signature
            USING ERRCODE = '42501';
    END IF;

    SELECT procedure.proowner,
           procedure.prosecdef,
           EXISTS (
               SELECT 1
                 FROM pg_depend dependency
                WHERE dependency.classid = 'pg_proc'::REGCLASS
                  AND dependency.objid = procedure.oid
                  AND dependency.deptype = 'e'
           )
      INTO function_owner, is_security_definer, is_extension_member
      FROM pg_proc procedure
     WHERE procedure.oid = resolved_oid;

    IF function_owner <> migration_owner
        OR NOT is_security_definer
        OR is_extension_member
    THEN
        RAISE EXCEPTION
            'V479 Push Quality allowlist function is not an owner-controlled SECURITY DEFINER: %',
            signature
            USING ERRCODE = '42501';
    END IF;

    REVOKE ALL ON FUNCTION
        public.resolve_push_content_revision_retention(UUID, UUID)
        FROM PUBLIC;

    FOREACH protected_role IN ARRAY protected_roles LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION %s FROM %I',
                resolved_oid::REGPROCEDURE,
                protected_role
            );
            IF protected_role = 'qa_runtime' THEN
                EXECUTE format(
                    'GRANT EXECUTE ON FUNCTION %s TO %I',
                    resolved_oid::REGPROCEDURE,
                    protected_role
                );
            END IF;
            IF has_function_privilege(
                    protected_role,
                    resolved_oid,
                    'EXECUTE'
                ) IS DISTINCT FROM (protected_role = 'qa_runtime')
            THEN
                RAISE EXCEPTION
                    'Effective V479 EXECUTE mismatch for role % on %',
                    protected_role,
                    signature
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$reconcile_pushquality_retention$;

REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges_v464()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $pushquality_reconcile_entry_point_acl$
DECLARE
    protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v464() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v464()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V479 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$pushquality_reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION reconcile_application_security_definer_privileges_v464() IS
    'Retained V464 ACL reconciliation; invoked only by the V479 owner wrapper.';
COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only V479 reconciliation for the global allowlist plus the Push Quality retention helper.';
