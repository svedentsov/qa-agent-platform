-- V879 makes the owner-only SECURITY DEFINER reconciler explicit again.
-- V844 extended the V753 function with the native Golden packet lock by
-- rewriting its stored definition.  Do not repeat that approach: retain the
-- complete V844 body as a named chain link and define the next allowlist here.
-- The V870 trigger function is runtime-owned, but the reconciler itself stays
-- owner-only and never becomes executable by PUBLIC or a protected role.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER FUNCTION public.reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v844;

CREATE OR REPLACE FUNCTION public.reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_golden_source_intent$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    runtime_signatures CONSTANT TEXT[] := ARRAY[
        'public.rotate_push_evaluator_quality_rate_card(uuid,character varying,character varying,character,numeric,numeric,numeric,numeric,timestamp with time zone,character,character varying,timestamp with time zone)',
        'public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])',
        'public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)',
        'public.lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)',
        'public.validate_golden_source_intent_observation_v870()'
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
            'V879 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    -- Preserve the complete V430/V464/V479/V498/V520/V527/V753/V844 chain.
    PERFORM public.reconcile_application_security_definer_privileges_v844();

    FOREACH signature IN ARRAY runtime_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            RAISE EXCEPTION 'V879 runtime allowlist function is missing: %',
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
                'V879 runtime allowlist function is not owner-controlled: %',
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
                ) IS DISTINCT FROM (protected_role = 'qa_runtime') THEN
                    RAISE EXCEPTION
                        'Effective V879 EXECUTE mismatch for role % on %',
                        protected_role,
                        signature
                        USING ERRCODE = '42501';
                END IF;
            END IF;
        END LOOP;
    END LOOP;
END;
$reconcile_golden_source_intent$;

REVOKE ALL ON FUNCTION
    public.reconcile_application_security_definer_privileges_v844()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    public.reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $reconcile_entry_point_acl$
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
                'REVOKE ALL ON FUNCTION public.reconcile_application_security_definer_privileges_v844() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION public.reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges_v844()',
                    'EXECUTE'
            ) OR has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % inherits a V879 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$reconcile_entry_point_acl$;

SELECT public.reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION
    public.reconcile_application_security_definer_privileges_v844() IS
    'Retained V844 ACL reconciliation; invoked only by the V879 owner wrapper.';
COMMENT ON FUNCTION public.reconcile_application_security_definer_privileges() IS
    'Owner-only V879 reconciliation for the V430/V464/V479/V498/V520/V527/V753/V844 chain plus the V870 source-intent validator.';
