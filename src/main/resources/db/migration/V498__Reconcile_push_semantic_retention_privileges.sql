-- V497 added one owner-executed helper for fenced semantic source cleanup.
-- Extend the chained global reconciler with that exact signature without
-- changing the already-applied V497 migration.

ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v479;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_push_semantic_retention$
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
        'public.purge_push_semantic_clustering_source_data(uuid,uuid,uuid,character varying,uuid)';
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V498 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v479();

    resolved_oid := to_regprocedure(signature)::OID;
    IF resolved_oid IS NULL THEN
        RAISE EXCEPTION
            'V498 Push semantic retention allowlist function is missing: %',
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
            'V498 Push semantic retention function is not an owner-controlled SECURITY DEFINER: %',
            signature
            USING ERRCODE = '42501';
    END IF;

    REVOKE ALL ON FUNCTION
        public.purge_push_semantic_clustering_source_data(
            UUID,
            UUID,
            UUID,
            VARCHAR,
            UUID
        )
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
                    'Effective V498 EXECUTE mismatch for role % on %',
                    protected_role,
                    signature
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$reconcile_push_semantic_retention$;

REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges_v479()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $push_semantic_retention_reconcile_entry_point_acl$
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
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v479() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v479()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V498 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$push_semantic_retention_reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION
    reconcile_application_security_definer_privileges_v479() IS
    'Retained V479 ACL reconciliation; invoked only by the V498 owner wrapper.';
COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only V498 reconciliation for the chained global allowlist plus fenced Push semantic retention.';
