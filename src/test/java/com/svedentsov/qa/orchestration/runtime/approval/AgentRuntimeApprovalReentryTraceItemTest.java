package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalReentryTraceItemTest {

    @Test
    void exportsApprovalReentryTraceItemInStableOrderWithoutTimestamp() {
        assertThat(new AgentRuntimeApprovalReentryTraceItem(
                AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_RESULT_REENTERED,
                "Результат подтвержденного выполнения агентского режима добавлен в историю чата.",
                Map.of("approvalId", "approval-1")
        ).toMap())
                .containsExactly(
                        Map.entry("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_RESULT_REENTERED),
                        Map.entry("message", "Результат подтвержденного выполнения агентского режима добавлен в историю чата."),
                        Map.entry("details", Map.of("approvalId", "approval-1"))
                )
                .doesNotContainKey("timestamp");
    }

    @Test
    void normalizesMissingValues() {
        assertThat(new AgentRuntimeApprovalReentryTraceItem(null, null, null).toMap())
                .containsExactly(
                        Map.entry("event", ""),
                        Map.entry("message", ""),
                        Map.entry("details", Map.of())
                );
    }

    @Test
    void redactsMessageAndDetailsBeforeExportingTraceItem() {
        String secret = "TOKEN_SECRET_APPROVAL_TRACE_ITEM_20260630";

        Map<String, Object> item = new AgentRuntimeApprovalReentryTraceItem(
                AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_RESULT_REENTERED,
                "approved token=" + secret,
                Map.of(
                        "target", "gated-agent " + secret,
                        "authorization", "Bearer " + secret,
                        "safeMetricCount", 2,
                        "nested", Map.of("reason", "token=" + secret)
                )
        ).toMap();

        assertThat(item.get("message").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(item.get("details").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED)
                .contains("safeMetricCount=2");
        assertThatThrownBy(() -> item.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(item.get("details")).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}
