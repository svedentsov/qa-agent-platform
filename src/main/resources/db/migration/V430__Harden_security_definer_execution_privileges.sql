-- V413 intentionally established a broad compatibility baseline for the split
-- runtime role.  That baseline also granted EXECUTE on every existing and future
-- function.  SECURITY DEFINER functions must instead use an explicit, reviewed
-- allowlist because they execute with their owner privileges.
--
-- This owner-only, SECURITY INVOKER function is retained as the idempotent
-- reconciliation entry point for roles provisioned after Flyway.  Operators must
-- invoke it as the same migration owner that owns the application functions.  It
-- is never executable by PUBLIC or any application/runtime Audit role.
CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile$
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
        'public.reserve_workspace_defect_journey_command(uuid,uuid,uuid,character varying,character varying,uuid,character,bigint,character,character varying,character,timestamp with time zone)',
        'public.complete_workspace_defect_journey_command(uuid,uuid,character)',
        'public.append_workspace_regression_ci_receipt(uuid,uuid,uuid,character varying,character varying,character varying,character varying,character varying,integer,character,character,character varying,character varying,character,character,character,character,character,character,character varying,integer,character,character varying,timestamp with time zone,timestamp with time zone,timestamp with time zone,character,character,text)',
        'public.create_local_j3_platform_defect(uuid,character varying,character,uuid,character varying,uuid,uuid,character,character varying,character,character,character,character varying,character varying,text,text,timestamp with time zone)',
        'public.append_j4_local_browser_receipt(character varying,uuid,uuid,uuid,uuid,uuid,character varying,character,text,character,text,character,timestamp with time zone)',
        'public.purge_agent_j6_local_dataset(uuid,character varying,character,timestamp with time zone)'
    ];
    retention_signatures CONSTANT TEXT[] := ARRAY[
        'public.audit_retention_prepare_manifest(text,integer,text,interval)',
        'public.audit_retention_apply_manifest(uuid,text,integer,text)'
    ];
    runtime_oids OID[] := ARRAY[]::OID[];
    retention_oids OID[] := ARRAY[]::OID[];
    signature TEXT;
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    foreign_default_owners TEXT;
    foreign_function_owners TEXT;
    function_record RECORD;
    role_record RECORD;
    object_identity TEXT;
    expected_execute BOOLEAN;
    effective_execute BOOLEAN;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V430 must run as a dedicated migration owner, not protected application role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    -- A foreign owner can keep granting EXECUTE to qa_runtime after this owner is
    -- hardened.  V430 cannot safely repair another owner's default privileges, so
    -- stop with the exact owners that an operator must reconcile first.
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        SELECT string_agg(DISTINCT quote_ident(owner_role.rolname), ', ' ORDER BY quote_ident(owner_role.rolname))
          INTO foreign_default_owners
          FROM pg_default_acl defaults
          JOIN pg_roles owner_role ON owner_role.oid = defaults.defaclrole
          CROSS JOIN LATERAL aclexplode(defaults.defaclacl) privilege
          JOIN pg_roles grantee_role ON grantee_role.oid = privilege.grantee
         WHERE defaults.defaclobjtype = 'f'
           AND defaults.defaclnamespace IN (0, 'public'::REGNAMESPACE)
           AND defaults.defaclrole <> migration_owner
           AND grantee_role.rolname = 'qa_runtime'
           AND privilege.privilege_type = 'EXECUTE';

        IF foreign_default_owners IS NOT NULL THEN
            RAISE EXCEPTION
                'Foreign default function ACL grants EXECUTE to qa_runtime for owner(s): %. Revoke it as each owner before V430',
                foreign_default_owners
                USING ERRCODE = '42501';
        END IF;
    END IF;

    -- All application-owned public SECURITY DEFINER functions must share the
    -- migration owner.  Extension members are explicitly excluded: their ACL and
    -- ownership lifecycle belongs to the extension, not this migration.
    SELECT string_agg(
               format('%I.%I(%s) owned by %I',
                   namespace.nspname,
                   procedure.proname,
                   pg_get_function_identity_arguments(procedure.oid),
                   owner_role.rolname),
               '; ' ORDER BY namespace.nspname, procedure.proname, procedure.oid
           )
      INTO foreign_function_owners
      FROM pg_proc procedure
      JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
      JOIN pg_roles owner_role ON owner_role.oid = procedure.proowner
     WHERE namespace.nspname = 'public'
       AND procedure.prosecdef
       AND procedure.proowner <> migration_owner
       AND NOT EXISTS (
            SELECT 1
              FROM pg_depend dependency
             WHERE dependency.classid = 'pg_proc'::REGCLASS
               AND dependency.objid = procedure.oid
               AND dependency.deptype = 'e'
       );

    IF foreign_function_owners IS NOT NULL THEN
        RAISE EXCEPTION
            'Public non-extension SECURITY DEFINER functions have a foreign owner: %. Align ownership before V430',
            foreign_function_owners
            USING ERRCODE = '42501';
    END IF;

    -- Reduced migration fixtures may omit older application functions.  Existing
    -- allowlist members, however, must be exact SECURITY DEFINER functions owned
    -- by this migration owner.  Full-install tests assert all eight are present.
    FOREACH signature IN ARRAY runtime_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            CONTINUE;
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

        IF function_owner <> migration_owner OR NOT is_security_definer OR is_extension_member THEN
            RAISE EXCEPTION
                'Runtime allowlist signature % must be a migration-owned non-extension SECURITY DEFINER function',
                signature
                USING ERRCODE = '42501';
        END IF;
        runtime_oids := array_append(runtime_oids, resolved_oid);
    END LOOP;

    FOREACH signature IN ARRAY retention_signatures LOOP
        resolved_oid := to_regprocedure(signature)::OID;
        IF resolved_oid IS NULL THEN
            CONTINUE;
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

        IF function_owner <> migration_owner OR NOT is_security_definer OR is_extension_member THEN
            RAISE EXCEPTION
                'Retention allowlist signature % must be a migration-owned non-extension SECURITY DEFINER function',
                signature
                USING ERRCODE = '42501';
        END IF;
        retention_oids := array_append(retention_oids, resolved_oid);
    END LOOP;

    -- PostgreSQL's built-in PUBLIC EXECUTE default is global.  A schema-local
    -- REVOKE cannot override it, so PUBLIC is revoked at owner scope while the
    -- V413 qa_runtime grant is revoked from its schema-local public entry.
    EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I '
        'REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC',
        migration_owner_name
    );
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        EXECUTE format(
            'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public '
            'REVOKE EXECUTE ON FUNCTIONS FROM qa_runtime',
            migration_owner_name
        );
    END IF;

    FOR function_record IN
        SELECT procedure.oid AS function_oid,
               namespace.nspname AS schema_name,
               procedure.proname AS function_name,
               pg_get_function_identity_arguments(procedure.oid) AS identity_arguments
          FROM pg_proc procedure
          JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
         WHERE namespace.nspname = 'public'
           AND procedure.prosecdef
           AND procedure.proowner = migration_owner
           AND NOT EXISTS (
                SELECT 1
                  FROM pg_depend dependency
                 WHERE dependency.classid = 'pg_proc'::REGCLASS
                   AND dependency.objid = procedure.oid
                   AND dependency.deptype = 'e'
           )
         ORDER BY procedure.oid
    LOOP
        object_identity := format(
            '%I.%I(%s)',
            function_record.schema_name,
            function_record.function_name,
            function_record.identity_arguments
        );
        EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC', object_identity);

        FOR role_record IN
            SELECT roles.oid AS role_oid, roles.rolname AS role_name
              FROM pg_roles roles
             WHERE roles.rolname = ANY(protected_roles)
             ORDER BY roles.rolname
        LOOP
            EXECUTE format(
                'REVOKE ALL ON FUNCTION %s FROM %I',
                object_identity,
                role_record.role_name
            );
        END LOOP;
    END LOOP;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        FOREACH resolved_oid IN ARRAY runtime_oids LOOP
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
            EXECUTE format(
                'GRANT EXECUTE ON FUNCTION %s TO qa_runtime',
                object_identity
            );
        END LOOP;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention_operator') THEN
        FOREACH resolved_oid IN ARRAY retention_oids LOOP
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
            EXECUTE format(
                'GRANT EXECUTE ON FUNCTION %s TO qa_audit_retention_operator',
                object_identity
            );
        END LOOP;
    END IF;

    -- Validate effective privileges, not merely direct ACL entries.  This also
    -- catches unsafe role membership that would inherit an owner's or another
    -- role's EXECUTE privilege after the direct REVOKE statements above.
    FOR function_record IN
        SELECT procedure.oid AS function_oid,
               format('%I.%I(%s)',
                   namespace.nspname,
                   procedure.proname,
                   pg_get_function_identity_arguments(procedure.oid)) AS object_identity
          FROM pg_proc procedure
          JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
         WHERE namespace.nspname = 'public'
           AND procedure.prosecdef
           AND procedure.proowner = migration_owner
           AND NOT EXISTS (
                SELECT 1
                  FROM pg_depend dependency
                 WHERE dependency.classid = 'pg_proc'::REGCLASS
                   AND dependency.objid = procedure.oid
                   AND dependency.deptype = 'e'
           )
         ORDER BY procedure.oid
    LOOP
        IF EXISTS (
            SELECT 1
              FROM aclexplode(COALESCE(
                       (SELECT procedure.proacl FROM pg_proc procedure
                         WHERE procedure.oid = function_record.function_oid),
                       acldefault('f', migration_owner)
                   )) privilege
             WHERE privilege.grantee = 0
               AND privilege.privilege_type = 'EXECUTE'
        ) THEN
            RAISE EXCEPTION
                'PUBLIC retains EXECUTE on SECURITY DEFINER function %',
                function_record.object_identity
                USING ERRCODE = '42501';
        END IF;

        FOR role_record IN
            SELECT roles.oid AS role_oid, roles.rolname AS role_name
              FROM pg_roles roles
             WHERE roles.rolname = ANY(protected_roles)
             ORDER BY roles.rolname
        LOOP
            expected_execute := CASE role_record.role_name
                WHEN 'qa_runtime' THEN function_record.function_oid = ANY(runtime_oids)
                WHEN 'qa_audit_retention_operator' THEN
                    function_record.function_oid = ANY(retention_oids)
                ELSE FALSE
            END;
            SELECT has_function_privilege(
                       role_record.role_oid,
                       function_record.function_oid,
                       'EXECUTE'
                   )
              INTO effective_execute;
            IF effective_execute IS DISTINCT FROM expected_execute THEN
                RAISE EXCEPTION
                    'Effective EXECUTE privilege mismatch for role % on function % (expected %, actual %)',
                    role_record.role_name,
                    function_record.object_identity,
                    expected_execute,
                    effective_execute
                    USING ERRCODE = '42501';
            END IF;
        END LOOP;
    END LOOP;

    IF NOT EXISTS (
        SELECT 1
          FROM pg_default_acl defaults
         WHERE defaults.defaclrole = migration_owner
           AND defaults.defaclnamespace = 0
           AND defaults.defaclobjtype = 'f'
    ) OR EXISTS (
        SELECT 1
          FROM pg_default_acl defaults
          CROSS JOIN LATERAL aclexplode(defaults.defaclacl) privilege
          LEFT JOIN pg_roles grantee_role ON grantee_role.oid = privilege.grantee
         WHERE defaults.defaclrole = migration_owner
           AND defaults.defaclnamespace IN (0, 'public'::REGNAMESPACE)
           AND defaults.defaclobjtype = 'f'
           AND privilege.privilege_type = 'EXECUTE'
           AND (privilege.grantee = 0 OR grantee_role.rolname = 'qa_runtime')
    ) THEN
        RAISE EXCEPTION
            'Migration-owner default function ACL still grants EXECUTE to PUBLIC or qa_runtime'
            USING ERRCODE = '42501';
    END IF;
END;
$reconcile$;

REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM PUBLIC;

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
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
            IF has_function_privilege(
                    protected_role,
                    'public.reconcile_application_security_definer_privileges()',
                    'EXECUTE'
            ) THEN
                RAISE EXCEPTION
                    'Protected role % effectively inherits the owner-only V430 reconciliation entry point',
                    protected_role
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$reconcile_entry_point_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION reconcile_application_security_definer_privileges() IS
    'Owner-only idempotent V430 ACL reconciliation. Run as the application migration owner after late role provisioning; application startup must reject missing exact grants until reconciliation succeeds.';
