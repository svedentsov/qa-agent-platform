-- V510 and V511 added four owner-controlled Push Quality SECURITY DEFINER
-- functions. Extend the chained global allowlist so future reconciliation and
-- the production startup probe agree on their exact qa_runtime privileges.

ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v498;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_push_runtime_functions$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    allowed_signatures CONSTANT TEXT[] := ARRAY[
        'public.reserve_push_semantic_budget_attempt(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)',
        'public.record_push_semantic_budget_usage(uuid,integer,integer)',
        'public.stage_push_evaluation_batch(uuid,uuid,uuid,character varying,uuid,integer,integer,integer,character varying,jsonb)',
        'public.promote_push_evaluation_batch(uuid)'
    ];
    signature TEXT;
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V520 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v498();

    FOREACH signature IN ARRAY allowed_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            RAISE EXCEPTION
                'V520 Push runtime allowlist function is missing: %',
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
                'V520 Push runtime function is not an owner-controlled SECURITY DEFINER: %',
                signature
                USING ERRCODE = '42501';
        END IF;

        EXECUTE format(
            'REVOKE ALL ON FUNCTION %s FROM PUBLIC',
            resolved_oid::REGPROCEDURE
        );

        FOREACH protected_role IN ARRAY protected_roles LOOP
            IF EXISTS (
                SELECT 1 FROM pg_roles WHERE rolname = protected_role
            ) THEN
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
                        'Effective V520 EXECUTE mismatch for role % on %',
                        protected_role,
                        signature
                        USING ERRCODE = '42501';
                END IF;
            END IF;
        END LOOP;
    END LOOP;
END;
$reconcile_push_runtime_functions$;

REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges_v498()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $push_runtime_reconcile_entry_point_acl$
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
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v498() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v498()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V520 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$push_runtime_reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION
    reconcile_application_security_definer_privileges_v498() IS
    'Retained V498 ACL reconciliation; invoked only by the V520 owner wrapper.';
COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only V520 reconciliation for the global allowlist plus Push runtime budget and batch functions.';
