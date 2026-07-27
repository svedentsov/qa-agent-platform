-- V463 introduced two owner-executed, chat-bound Issue mutation functions. Extend the
-- owner-only V430 reconciliation entry point without weakening its deny-by-default scan.
-- The retained V430 implementation first revokes every non-V430 grant; this wrapper then
-- validates and grants only the two exact V463 signatures to qa_runtime.

ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v430;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_chat_issue_defect$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    chat_issue_signatures CONSTANT TEXT[] := ARRAY[
        'public.prepare_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,uuid,uuid,character varying,text,text,jsonb,text,text,timestamp with time zone,timestamp with time zone)',
        'public.confirm_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,timestamp with time zone)'
    ];
    signature TEXT;
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    object_identity TEXT;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V464 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v430();

    FOREACH signature IN ARRAY chat_issue_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            RAISE EXCEPTION
                'V464 chat Issue allowlist function is missing: %',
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
           OR is_extension_member THEN
            RAISE EXCEPTION
                'V464 signature % must be a migration-owned non-extension SECURITY DEFINER function',
                signature
                USING ERRCODE = '42501';
        END IF;

        SELECT format(
                   '%I.%I(%s)',
                   namespace.nspname,
                   procedure.proname,
                   pg_get_function_identity_arguments(procedure.oid)
               )
          INTO object_identity
          FROM pg_proc procedure
          JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
         WHERE procedure.oid = resolved_oid;

        EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC', object_identity);
        FOREACH protected_role IN ARRAY protected_roles LOOP
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
                EXECUTE format(
                    'REVOKE ALL ON FUNCTION %s FROM %I',
                    object_identity,
                    protected_role
                );
            END IF;
        END LOOP;
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
            EXECUTE format(
                'GRANT EXECUTE ON FUNCTION %s TO qa_runtime',
                object_identity
            );
        END IF;
    END LOOP;

    FOREACH signature IN ARRAY chat_issue_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF EXISTS (
            SELECT 1
              FROM aclexplode(COALESCE(
                       (SELECT procedure.proacl
                          FROM pg_proc procedure
                         WHERE procedure.oid = resolved_oid),
                       acldefault('f', migration_owner)
                   )) privilege
             WHERE privilege.grantee = 0
               AND privilege.privilege_type = 'EXECUTE'
        ) THEN
            RAISE EXCEPTION
                'PUBLIC retains EXECUTE on V464 function %',
                signature
                USING ERRCODE = '42501';
        END IF;

        FOREACH protected_role IN ARRAY protected_roles LOOP
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role)
               AND has_function_privilege(
                       protected_role,
                       resolved_oid,
                       'EXECUTE'
                   ) IS DISTINCT FROM (protected_role = 'qa_runtime') THEN
                RAISE EXCEPTION
                    'Effective V464 EXECUTE mismatch for role % on %',
                    protected_role,
                    signature
                    USING ERRCODE = '42501';
            END IF;
        END LOOP;
    END LOOP;
END;
$reconcile_chat_issue_defect$;

REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v430()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $chat_issue_reconcile_entry_point_acl$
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
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v430() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v430()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V464 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$chat_issue_reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION reconcile_application_security_definer_privileges_v430() IS
    'Retained V430 deny-by-default reconciliation implementation; invoked only by the V464 owner wrapper.';
COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only V464 reconciliation for the V430 allowlist plus chat-confirmed Issue defect functions.';
