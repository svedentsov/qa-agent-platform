package com.svedentsov.qa.orchestration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentProviderFailureSanitizationMigrationContractTest {

    @Test
    void legacyProviderExceptionsAreSanitizedWithoutTouchingOperatorDiagnostics() throws IOException {
        try (var stream = getClass().getResourceAsStream(
                "/db/migration/V336__Sanitize_legacy_agent_provider_failures.sql"
        )) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("role = 'ASSISTANT'")
                    .contains("runtime_status IS NULL")
                    .contains("runtime_status IN ('CONTROLLED_STOP', 'PROVIDER_ERROR')")
                    .contains("runtime_status = 'PROVIDER_ERROR'")
                    .contains("Планировщик модели не вернул безопасное действие:")
                    .contains("to_jsonb(legacy.legacy_content)::text")
                    .contains("to_jsonb(legacy.legacy_rationale)::text")
                    .contains("Не удалось получить ответ от модели")
                    .doesNotContain("UPDATE async_tasks");
        }
    }
}
