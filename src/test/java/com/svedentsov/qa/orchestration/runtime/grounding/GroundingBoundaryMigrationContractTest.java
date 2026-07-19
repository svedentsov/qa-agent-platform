package com.svedentsov.qa.orchestration.runtime.grounding;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GroundingBoundaryMigrationContractTest {

    @Test
    void migrationDefinesTypedBackfillAtomicDerivationAndAppendOnlyProtection() throws IOException {
        String sql = resource("/db/migration/V353__Create_grounding_boundary_assessments.sql");

        assertThat(sql)
                .contains("agent_runtime_evidence_assessments")
                .contains("'UNKNOWN',\n    'UNKNOWN'")
                .contains("'NOT_ASSESSED'")
                .contains("AFTER INSERT ON agent_runtime_evidence")
                .contains("derive_agent_runtime_evidence_assessment")
                .contains("binding.active = TRUE")
                .contains("binding.deactivated_at IS NULL")
                .contains("PINNED_SNAPSHOT")
                .contains("agent_runtime_evidence_claims")
                .contains("normalization_rule_version")
                .contains("comparison_scope")
                .contains("claim_fingerprint")
                .contains("agent_runtime_contradiction_receipts")
                .contains("BEFORE UPDATE OR DELETE ON agent_runtime_evidence_assessments")
                .contains("BEFORE UPDATE OR DELETE ON agent_runtime_evidence_claims")
                .contains("BEFORE UPDATE OR DELETE ON agent_runtime_contradiction_receipts");
    }

    private static String resource(String path) throws IOException {
        try (InputStream input = GroundingBoundaryMigrationContractTest.class
                .getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("Missing resource: " + path);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
