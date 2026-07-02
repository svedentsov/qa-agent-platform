package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentChildRuntimeUnavailableDetailsTest {

    @Test
    void exportsStableUnavailableRuntimeDetails() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        Map<String, Object> details = new AgentChildRuntimeUnavailableDetails(
                "root-cause-analyzer",
                parentExecutionId,
                childExecutionId
        ).toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("childRuntimeUnavailable", true)
                .containsEntry("legacyChildFallbackRemoved", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingUnavailableRuntimeDetails() {
        String secret = "TOKEN_SECRET_CHILD_RUNTIME_UNAVAILABLE_20260630";

        Map<String, Object> details = new AgentChildRuntimeUnavailableDetails(
                "root-cause-analyzer token=" + secret,
                UUID.randomUUID(),
                UUID.randomUUID()
        ).toMap();

        assertThat(details.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
