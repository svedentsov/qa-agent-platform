package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimeHashFramingMigrationContractTest {

    private static final String MIGRATION =
            "db/migration/V404__Repair_runtime_hash_framing.sql";

    @Test
    void replacesEveryAffectedRuntimeFunctionWithUnambiguousFraming() throws IOException {
        String sql = migration();
        assertThat(sql).contains(
                "CREATE OR REPLACE FUNCTION agent_runtime_hash_frame_v1(",
                "octet_length(convert_to(p_domain, 'UTF8'))",
                "octet_length(convert_to(item, 'UTF8'))"
        );

        for (String function : List.of(
                "agent_release_selection_hash",
                "agent_release_review_request_hash",
                "agent_release_review_resume_hash",
                "decide_agent_release_gate_review",
                "publish_agent_release_gate_locally",
                "agent_exploratory_review_pause_hash",
                "agent_exploratory_finding_review_decision_hash",
                "agent_exploratory_finding_review_receipt_hash",
                "workspace_j5_dangerous_approval_decision_hash",
                "decide_workspace_j5_dangerous_approval"
        )) {
            assertThat(functionBody(sql, function))
                    .as("latest definition of %s", function)
                    .contains("agent_runtime_hash_frame_v1")
                    .doesNotContain("chr(0)");
        }
    }

    private String migration() throws IOException {
        try (InputStream stream = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertThat(stream).as(MIGRATION).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String functionBody(String sql, String function) {
        String marker = "CREATE OR REPLACE FUNCTION " + function + "(";
        int start = sql.indexOf(marker);
        assertThat(start).as("function %s is present", function).isNotNegative();
        int end = sql.indexOf("\n$$;", start);
        assertThat(end).as("function %s has a complete body", function).isGreaterThan(start);
        return sql.substring(start, end + "\n$$;".length());
    }
}
