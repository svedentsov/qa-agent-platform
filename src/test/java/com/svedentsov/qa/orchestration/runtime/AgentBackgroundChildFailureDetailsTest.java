package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundChildFailureDetailsTest {

    @Test
    void exportsFailureDetailsForDurableBackgroundChild() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();

        Map<String, Object> details = new AgentBackgroundChildFailureDetails(
                "read-only-checklist",
                parentExecutionId,
                childExecutionId,
                handleId,
                new IllegalStateException("boom")
        ).toMap();

        assertThat(details)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("asyncDelegationHandleId", handleId.toString())
                .containsEntry("errorType", IllegalStateException.class.getSimpleName());
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingFailureDetails() {
        String secret = "TOKEN_SECRET_BACKGROUND_CHILD_FAILURE_20260630";

        Map<String, Object> details = new AgentBackgroundChildFailureDetails(
                "read-only-checklist token=" + secret,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new IllegalStateException("boom")
        ).toMap();

        assertThat(details.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsRussianFallbackWhenFailureTypeIsUnknown() {
        Map<String, Object> details = new AgentBackgroundChildFailureDetails(
                "read-only-checklist",
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null
        ).toMap();

        assertThat(details).containsEntry("errorType", "Неизвестный тип ошибки");
    }
}
