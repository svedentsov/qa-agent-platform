package com.svedentsov.qa.audit.config;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** PostgreSQL catalog probe. The statement is intentionally SELECT-only. */
@Component
public final class PostgresAuditDatabasePrivilegeProbe implements AuditDatabasePrivilegeProbe {

    public static final String VALIDATION_SQL = """
            WITH protected_roles(role_name) AS (
                VALUES
                    ('qa_runtime'),
                    ('qa_audit_query'),
                    ('qa_audit_retention'),
                    ('qa_audit_retention_operator')
            ),
            expected(role_name, signature) AS (
                VALUES
                    ('qa_runtime', 'public.reserve_workspace_defect_journey_command(uuid,uuid,uuid,character varying,character varying,uuid,character,bigint,character,character varying,character,timestamp with time zone)'),
                    ('qa_runtime', 'public.complete_workspace_defect_journey_command(uuid,uuid,character)'),
                    ('qa_runtime', 'public.append_workspace_regression_ci_receipt(uuid,uuid,uuid,character varying,character varying,character varying,character varying,character varying,integer,character,character,character varying,character varying,character,character,character,character,character,character,character varying,integer,character,character varying,timestamp with time zone,timestamp with time zone,timestamp with time zone,character,character,text)'),
                    ('qa_runtime', 'public.create_local_j3_platform_defect(uuid,character varying,character,uuid,character varying,uuid,uuid,character,character varying,character,character,character,character varying,character varying,text,text,timestamp with time zone)'),
                    ('qa_runtime', 'public.purge_agent_j6_local_dataset(uuid,character varying,character,timestamp with time zone)'),
                    ('qa_runtime', 'public.prepare_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,uuid,uuid,character varying,text,text,jsonb,text,text,timestamp with time zone,timestamp with time zone)'),
                    ('qa_runtime', 'public.confirm_agent_chat_issue_defect_preview(uuid,uuid,uuid,uuid,timestamp with time zone)'),
                    ('qa_runtime', 'public.resolve_push_content_revision_retention(uuid,uuid)'),
                    ('qa_runtime', 'public.purge_push_semantic_clustering_source_data(uuid,uuid,uuid,character varying,uuid)'),
                    ('qa_runtime', 'public.reserve_push_semantic_budget_attempt(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'),
                    ('qa_runtime', 'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'),
                    ('qa_runtime', 'public.record_push_semantic_budget_usage(uuid,integer,integer)'),
                    ('qa_runtime', 'public.stage_push_evaluation_batch(uuid,uuid,uuid,character varying,uuid,integer,integer,integer,character varying,jsonb)'),
                    ('qa_runtime', 'public.promote_push_evaluation_batch(uuid)'),
                    ('qa_runtime', 'public.rotate_push_evaluator_quality_rate_card(uuid,character varying,character varying,character,numeric,numeric,numeric,numeric,timestamp with time zone,character,character varying,timestamp with time zone)'),
                    ('qa_runtime', 'public.reserve_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[])'),
                    ('qa_runtime', 'public.record_push_evaluator_quality_shared_call_v753(uuid,uuid,uuid,uuid,text[],character)'),
                    ('qa_runtime', 'public.lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)'),
                    ('qa_runtime', 'public.validate_golden_source_intent_observation_v870()'),
                    ('qa_audit_retention_operator', 'public.audit_retention_prepare_manifest(text,integer,text,interval)'),
                    ('qa_audit_retention_operator', 'public.audit_retention_apply_manifest(uuid,text,integer,text)')
            ),
            resolved_expected AS (
                SELECT role_name, signature, to_regprocedure(signature) AS function_oid
                  FROM expected
            ),
            reconcile AS (
                SELECT procedure.oid AS function_oid,
                       procedure.proowner AS owner_oid,
                       procedure.prosecdef AS security_definer,
                       procedure.proacl AS acl
                  FROM pg_proc procedure
                 WHERE procedure.oid = to_regprocedure(
                     'public.reconcile_application_security_definer_privileges()'
                 )
            ),
            security_definers AS (
                SELECT procedure.oid AS function_oid,
                       procedure.proowner AS owner_oid,
                       procedure.proacl AS acl
                  FROM pg_proc procedure
                  JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
                 WHERE namespace.nspname = 'public'
                   AND procedure.prosecdef
                   AND NOT EXISTS (
                       SELECT 1
                         FROM pg_depend dependency
                        WHERE dependency.classid = 'pg_proc'::regclass
                          AND dependency.objid = procedure.oid
                          AND dependency.deptype = 'e'
                   )
            ),
            violations(violation_code) AS (
                SELECT 'CURRENT_DATABASE_ROLE_NOT_QA_RUNTIME'
                 WHERE current_user <> 'qa_runtime'
                UNION ALL
                SELECT 'PROTECTED_ROLE_MISSING:' || protected.role_name
                  FROM protected_roles protected
                 WHERE NOT EXISTS (
                     SELECT 1 FROM pg_roles database_role
                      WHERE database_role.rolname = protected.role_name
                 )
                UNION ALL
                SELECT 'ALLOWLIST_FUNCTION_MISSING:' || expected.role_name
                  FROM resolved_expected expected
                 WHERE expected.function_oid IS NULL
                UNION ALL
                SELECT 'RECONCILE_FUNCTION_MISSING'
                 WHERE NOT EXISTS (SELECT 1 FROM reconcile)
                UNION ALL
                SELECT 'RECONCILE_FUNCTION_MUST_BE_SECURITY_INVOKER'
                  FROM reconcile
                 WHERE reconcile.security_definer
                UNION ALL
                SELECT 'ALLOWLIST_FUNCTION_INVALID:' || expected.role_name
                  FROM resolved_expected expected
                  LEFT JOIN security_definers secured
                    ON secured.function_oid = expected.function_oid
                  LEFT JOIN reconcile ON TRUE
                 WHERE expected.function_oid IS NOT NULL
                   AND (
                       secured.function_oid IS NULL
                       OR reconcile.owner_oid IS NULL
                       OR secured.owner_oid <> reconcile.owner_oid
                   )
                UNION ALL
                SELECT 'SECURITY_DEFINER_OWNER_MISMATCH'
                  FROM security_definers secured
                  LEFT JOIN reconcile ON TRUE
                 WHERE reconcile.owner_oid IS NULL
                    OR secured.owner_oid <> reconcile.owner_oid
                UNION ALL
                SELECT 'EFFECTIVE_EXECUTE_MISMATCH:' || protected.role_name
                  FROM protected_roles protected
                  JOIN pg_roles database_role ON database_role.rolname = protected.role_name
                  CROSS JOIN security_definers secured
                 WHERE has_function_privilege(
                           database_role.oid,
                           secured.function_oid,
                           'EXECUTE'
                       )
                       IS DISTINCT FROM EXISTS (
                           SELECT 1
                             FROM resolved_expected expected
                            WHERE expected.role_name = protected.role_name
                              AND expected.function_oid = secured.function_oid
                       )
                UNION ALL
                SELECT 'PUBLIC_SECURITY_DEFINER_EXECUTE_PRESENT'
                  FROM security_definers secured
                  CROSS JOIN LATERAL aclexplode(COALESCE(
                      secured.acl,
                      acldefault('f', secured.owner_oid)
                  )) privilege
                 WHERE privilege.grantee = 0
                   AND privilege.privilege_type = 'EXECUTE'
                UNION ALL
                SELECT 'PROTECTED_ROLE_CAN_RECONCILE:' || protected.role_name
                  FROM protected_roles protected
                  JOIN pg_roles database_role ON database_role.rolname = protected.role_name
                  CROSS JOIN reconcile
                 WHERE has_function_privilege(
                           database_role.oid,
                           reconcile.function_oid,
                           'EXECUTE'
                       )
                UNION ALL
                SELECT 'PUBLIC_CAN_RECONCILE'
                  FROM reconcile
                  CROSS JOIN LATERAL aclexplode(COALESCE(
                      reconcile.acl,
                      acldefault('f', reconcile.owner_oid)
                  )) privilege
                 WHERE privilege.grantee = 0
                   AND privilege.privilege_type = 'EXECUTE'
                UNION ALL
                SELECT 'MIGRATION_OWNER_GLOBAL_FUNCTION_DEFAULT_ACL_MISSING'
                  FROM reconcile
                 WHERE NOT EXISTS (
                     SELECT 1
                       FROM pg_default_acl defaults
                      WHERE defaults.defaclrole = reconcile.owner_oid
                        AND defaults.defaclnamespace = 0
                        AND defaults.defaclobjtype = 'f'
                 )
                UNION ALL
                SELECT 'MIGRATION_OWNER_DEFAULT_PUBLIC_EXECUTE_PRESENT'
                  FROM reconcile
                  JOIN pg_default_acl defaults
                    ON defaults.defaclrole = reconcile.owner_oid
                   AND defaults.defaclnamespace IN (0, 'public'::regnamespace)
                   AND defaults.defaclobjtype = 'f'
                  CROSS JOIN LATERAL aclexplode(defaults.defaclacl) privilege
                 WHERE privilege.grantee = 0
                   AND privilege.privilege_type = 'EXECUTE'
                UNION ALL
                SELECT 'DEFAULT_RUNTIME_EXECUTE_PRESENT'
                  FROM pg_default_acl defaults
                  CROSS JOIN LATERAL aclexplode(defaults.defaclacl) privilege
                  JOIN pg_roles grantee ON grantee.oid = privilege.grantee
                 WHERE defaults.defaclobjtype = 'f'
                   AND defaults.defaclnamespace IN (0, 'public'::regnamespace)
                   AND grantee.rolname = 'qa_runtime'
                   AND privilege.privilege_type = 'EXECUTE'
            )
            SELECT DISTINCT violation_code
              FROM violations
             ORDER BY violation_code
            """;

    private final DatabaseClient databaseClient;

    public PostgresAuditDatabasePrivilegeProbe(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Mono<AuditDatabasePrivilegeAssessment> assess() {
        return databaseClient.sql(VALIDATION_SQL)
                .map((row, metadata) -> row.get("violation_code", String.class))
                .all()
                .collectList()
                .map(AuditDatabasePrivilegeAssessment::new);
    }
}
