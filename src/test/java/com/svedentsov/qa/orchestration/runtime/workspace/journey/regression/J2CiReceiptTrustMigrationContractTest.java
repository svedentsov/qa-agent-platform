package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class J2CiReceiptTrustMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V389__Separate_trusted_j2_ci_receipts.sql";

    @Test
    void separatesLegacyEvidenceFromReceiptsReverifiedAgainstExactApproval() throws Exception {
        String sql;
        try (InputStream input = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
        }

        assertThat(sql)
            .contains("trust_state varchar(32) not null default 'legacy_unverified'")
            .contains("set trust_state = 'legacy_unverified'")
            .contains("assessment_hash = null")
            .contains("existing.trust_state is distinct from 'verified'")
            .contains("'verified',p_outcome")
            .contains("create view agent_workspace_regression_trusted_ci_receipts")
            .contains("decision.approval_hash = receipt.approval_hash")
            .contains("decision.target_hash = receipt.approval_target_hash")
            .contains("decision.assessment_hash = receipt.assessment_hash")
            .contains("resume.approval_hash = receipt.approval_hash")
            .contains("before insert on agent_workspace_regression_ci_receipts")
            .contains("current_setting('app.j2_ci_receipt_append_id', true)")
            .contains("workspace_regression_ci_claim_approval_hash")
            .contains("resume_event.resume_id is null")
            .contains("link.sequence_no = (")
            .contains("before truncate on agent_workspace_regression_ci_receipts")
            .contains("only through the verified append boundary")
            .contains("security definer")
            .contains("revoke insert, update, delete, truncate");

        assertThat(sql).doesNotContain("set trust_state = 'verified'");
    }
}
