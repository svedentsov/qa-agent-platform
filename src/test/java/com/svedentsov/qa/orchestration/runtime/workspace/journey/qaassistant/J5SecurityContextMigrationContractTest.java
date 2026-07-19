package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class J5SecurityContextMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V406__Create_j5_security_context_capture.sql");

    @Test
    void migrationCreatesFourAtomicVerifiedAppendOnlyContextsWithoutSecretParameters()
            throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "agent_j5_security_context_captures",
                "create_agent_j5_security_context_capture",
                "verified_j5_context_artifact",
                "qa.context.openapi-snapshot",
                "qa.context.code-snapshot",
                "qa.context.access-policy",
                "qa.context.allowed-environment",
                "trg_agent_j5_context_append_only",
                "J5 context idempotency key is bound to different input",
                "J5 stored source is outside scope or was replayed with different data",
                "postgres-j5-context-verifier-v1");
        assertThat(sql).doesNotContain(
                "p_environment_url", "p_base_url", "p_password", "p_secret",
                "p_authorization", "p_fixture_hash", "p_credential");
        assertThat(count(sql, "'CONTEXT', 'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED'"))
                .isEqualTo(4);
        assertThat(sql).doesNotContain("chr(0)");
    }

    private int count(String text, String token) {
        int result = 0;
        int position = 0;
        while ((position = text.indexOf(token, position)) >= 0) {
            result++;
            position += token.length();
        }
        return result;
    }
}
