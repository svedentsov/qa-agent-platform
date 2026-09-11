package com.svedentsov.qa.audit.config;

import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class AuditDatabasePrivilegeProbeContractTest {

    private static final Pattern MUTATING_SQL = Pattern.compile(
            "(?i)\\b(insert|update|delete|truncate|grant|revoke|alter|create|drop)\\b"
    );

    @Test
    void startupProbeIsSelectOnlyAndChecksEveryFailClosedBoundary() {
        String sql = PostgresAuditDatabasePrivilegeProbe.VALIDATION_SQL;

        assertThat(MUTATING_SQL.matcher(sql).find()).isFalse();
        assertThat(sql)
                .contains("current_user <> 'qa_runtime'")
                .contains("PROTECTED_ROLE_MISSING")
                .contains("ALLOWLIST_FUNCTION_MISSING")
                .contains("ALLOWLIST_FUNCTION_INVALID")
                .contains("SECURITY_DEFINER_OWNER_MISMATCH")
                .contains("EFFECTIVE_EXECUTE_MISMATCH")
                .contains("PUBLIC_SECURITY_DEFINER_EXECUTE_PRESENT")
                .contains("PROTECTED_ROLE_CAN_RECONCILE")
                .contains("PUBLIC_CAN_RECONCILE")
                .contains("MIGRATION_OWNER_GLOBAL_FUNCTION_DEFAULT_ACL_MISSING")
                .contains("MIGRATION_OWNER_DEFAULT_PUBLIC_EXECUTE_PRESENT")
                .contains("DEFAULT_RUNTIME_EXECUTE_PRESENT")
                .contains("dependency.deptype = 'e'")
                .contains("has_function_privilege(")
                .contains("SELECT DISTINCT violation_code");
    }

    @Test
    void startupProbeUsesTheNineteenRuntimeAndTwoRetentionExactSignatures() {
        String sql = PostgresAuditDatabasePrivilegeProbe.VALIDATION_SQL;

        assertThat(occurrences(sql, "('qa_runtime', 'public.")).isEqualTo(19);
        assertThat(occurrences(sql, "('qa_audit_retention_operator', 'public.")).isEqualTo(2);
        assertThat(sql)
                .contains("lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)")
                .contains("prepare_agent_chat_issue_defect_preview")
                .contains("confirm_agent_chat_issue_defect_preview")
                .contains(
                        "purge_push_semantic_clustering_source_data"
                                + "(uuid,uuid,uuid,character varying,uuid)"
                )
                .contains("reserve_push_semantic_budget_attempt")
                .contains(
                        "reserve_push_semantic_budget_attempt_schema_aware"
                )
                .contains("record_push_semantic_budget_usage")
                .contains("stage_push_evaluation_batch")
                .contains("promote_push_evaluation_batch")
                .contains(
                        "rotate_push_evaluator_quality_rate_card"
                                + "(uuid,character varying,character varying,character,"
                                + "numeric,numeric,numeric,numeric,timestamp with time zone,"
                                + "character,character varying,timestamp with time zone)"
                )
                .contains(
                        "reserve_push_evaluator_quality_shared_call_v753"
                                + "(uuid,uuid,uuid,uuid,text[])"
                )
                .contains(
                        "record_push_evaluator_quality_shared_call_v753"
                                + "(uuid,uuid,uuid,uuid,text[],character)"
                );
        assertThat(sql).doesNotContain("audit_register_source_expectation(character");
    }

    private int occurrences(String value, String fragment) {
        return (value.length() - value.replace(fragment, "").length()) / fragment.length();
    }
}
