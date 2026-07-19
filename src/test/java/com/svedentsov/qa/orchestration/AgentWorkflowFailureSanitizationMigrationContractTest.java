package com.svedentsov.qa.orchestration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentWorkflowFailureSanitizationMigrationContractTest {

    @Test
    void legacyThrowableMessagesAreSanitizedWithoutRewritingUnrelatedTurns() throws IOException {
        try (var stream = getClass().getResourceAsStream(
                "/db/migration/V334__Sanitize_legacy_agent_workflow_failures.sql"
        )) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("role = 'ASSISTANT'")
                    .contains("runtime_status IN ('FAILED', 'INCOMPLETE')")
                    .contains("content LIKE 'Ошибка агентского сценария:%'")
                    .contains("to_jsonb(legacy.legacy_content)::text")
                    .contains("to_jsonb(legacy.safe_content)::text")
                    .contains("Не удалось завершить агентский сценарий")
                    .doesNotContain("UPDATE async_tasks");
        }
    }
}
