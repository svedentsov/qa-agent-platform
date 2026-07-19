package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class RequirementJourneyMigrationContractTest {

    @Test
    void v363DefinesClarificationQualityApprovalAndRealTmsReceiptBoundaries() throws IOException {
        String path = "/db/migration/V363__Create_requirement_to_tests_journey.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_requirement_journeys")
                .contains("CREATE TABLE IF NOT EXISTS agent_requirement_change_sets")
                .contains("CREATE TABLE IF NOT EXISTS agent_requirement_publication_approvals")
                .contains("CREATE TABLE IF NOT EXISTS agent_requirement_tms_publications")
                .contains("CREATE TABLE IF NOT EXISTS agent_requirement_tms_publication_receipts")
                .contains("NEEDS_CLARIFICATION requires explicit questions")
                .contains("J1 duplicate or quality gate did not pass")
                .contains("prepare_agent_requirement_journey")
                .contains("approve_agent_requirement_change_set")
                .contains("claim_agent_requirement_tms_publication")
                .contains("confirm_agent_requirement_tms_publication")
                .contains("release_agent_requirement_tms_publication")
                .contains("idempotency key is not exact")
                .contains("does not confirm the exact requested case set")
                .contains("reject_agent_requirement_journey_mutation")
                .doesNotContain("ON CONFLICT DO UPDATE")
                .doesNotContain("synthetic");
    }

    @Test
    void v379BindsVerifiedContextAndAddsExactPostGenerationApproval() throws IOException {
        String path = "/db/migration/V379__Bind_j1_verified_context_and_change_set_approval.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("verified_context_json")
                .contains("verified_context_hash")
                .contains("agent_requirement_change_set_approval_requests")
                .contains("agent_requirement_change_set_approval_decisions")
                .contains("append_requirement_change_set_approval_request")
                .contains("decide_requirement_change_set_approval")
                .contains("latest_state <> 'READY_FOR_APPROVAL'")
                .contains("change_record.change_set_hash <> LOWER(p_change_set_hash)")
                .contains("request_record.requested_by = BTRIM(p_decided_by)")
                .contains("idx_requirement_change_set_approval_request_change_set")
                .contains("EXTRACT(EPOCH FROM p_requested_at)")
                .contains("EXTRACT(EPOCH FROM p_decided_at)")
                .contains("append-only")
                .doesNotContain("change_set_id     UUID                     NOT NULL UNIQUE")
                .doesNotContain("ON CONFLICT DO UPDATE");
    }
}
