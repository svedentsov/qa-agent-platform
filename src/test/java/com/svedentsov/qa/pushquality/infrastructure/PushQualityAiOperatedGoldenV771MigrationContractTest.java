package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityAiOperatedGoldenV771MigrationContractTest {

    private static final String MIGRATION =
        "V771__Add_ai_operated_per_evaluator_golden_authority.sql";
    private static final String OPENAPI =
        "/openapi/push-evaluator-quality-v1.json";

    @Test
    void modelsFiveServicePrincipalsWithoutHumanMemberships() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "authority_model IN ('HUMAN_INDEPENDENT', 'AI_OPERATED')",
            "CREATE TABLE push_quality_golden_ai_principal_grants",
            "'CURATOR', 'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR'",
            "'QA_LEAD'",
            "principal.account_type = 'SERVICE'",
            "principal.identity_source = 'SERVICE'",
            "NOT principal.interactive_login_allowed",
            "principal_type IN ('HUMAN', 'AI_AGENT')",
            "principal_type = 'HUMAN'",
            "membership_id IS NOT NULL",
            "principal_type = 'AI_AGENT'",
            "membership_id IS NULL",
            "ai_principal_grant_id IS NOT NULL",
            "trg_push_quality_golden_ai_role_reject_v771",
            "trg_push_quality_golden_ai_permission_reject_v771",
            "trg_push_quality_golden_ai_identity_guard_v771"
        );
        assertThat(sql).doesNotContain(
            "INSERT INTO project_memberships",
            "INSERT INTO iam_role_permissions",
            "INSERT INTO iam_user_roles"
        );
    }

    @Test
    void sealsReceiptsBeforeSubjectsWithStrictOperationRoles()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "CREATE TABLE push_quality_golden_ai_execution_receipts",
            "trg_push_quality_golden_ai_exec_immutable_v771",
            "push_quality_golden_record_ai_execution_v771(",
            "SECURITY INVOKER",
            "pg_advisory_xact_lock",
            "output_hash is the canonical subject_hash",
            "workflow_role = 'CURATOR'",
            "workflow_role IN ('REVIEWER_A', 'REVIEWER_B')",
            "workflow_role = 'ADJUDICATOR'",
            "workflow_role = 'QA_LEAD'",
            "receipt.operation_type = 'MATERIALIZE_RELEASE'",
            "receipt.operation_type = 'DECIDE_RELEASE'"
        );
    }

    @Test
    void usesIndependentControlWithoutClaimingProductionOrHumanReview()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "CREATE TABLE push_quality_golden_dataset_ai_control_evidence",
            "control_dataset.purpose = 'HELD_OUT'",
            "control_revision.contamination_status = 'CLEAN'",
            "candidate.dataset_id <> NEW.dataset_id",
            "binding.evaluator_version_id",
            "= NEW.anchor_evaluator_version_id",
            "'INDEPENDENT_CONTROL'",
            "'CONTROL_READY'",
            "matched_oracle_count = item_count",
            "decision_execution_receipt_id",
            "control_evidence_id"
        );
        assertThat(section(sql,
            "CREATE FUNCTION validate_push_quality_golden_ai_control_v771()",
            "CREATE TRIGGER trg_push_quality_golden_ai_control_insert_v771"
        )).doesNotContain("PRODUCTION");
    }

    @Test
    void preservesOriginalHumanExactReplayBranch() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "IF NEW.authority_model = 'HUMAN_INDEPENDENT' THEN",
            "lead.principal_type = 'HUMAN'",
            "JOIN push_quality_golden_dataset_replay_evidence replay",
            "replay.request_fingerprint = NEW.request_fingerprint",
            "replay.idempotency_key_hash = NEW.idempotency_key_hash",
            "replay_type = 'INITIAL_BASELINE'",
            "'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE'"
        );
    }

    @Test
    void documentsVendorNeutralExecutionAndIndependentControl() throws Exception {
        String contract = resource(OPENAPI);

        assertThat(contract).contains(
            "PushQualityGoldenAiExecutionV1",
            "receiptId",
            "principalGrantId",
            "attestationStrength",
            "AI_OPERATED",
            "INDEPENDENT_CONTROL"
        );
        assertThat(contract).doesNotContain("recordPushQualityGoldenIndependentControlV1",
            "RecordPushQualityGoldenIndependentControlRequestV1", "PushQualityGoldenIndependentControlEvidenceV1");
    }

    private static String section(String value, String start, String end) {
        int from = value.indexOf(start);
        int to = value.indexOf(end, from);
        assertThat(from).isGreaterThanOrEqualTo(0);
        assertThat(to).isGreaterThan(from);
        return value.substring(from, to);
    }

    private String migration() throws Exception {
        return resource("/db/migration/" + MIGRATION);
    }

    private String resource(String name) throws Exception {
        try (var input = getClass().getResourceAsStream(name)) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
