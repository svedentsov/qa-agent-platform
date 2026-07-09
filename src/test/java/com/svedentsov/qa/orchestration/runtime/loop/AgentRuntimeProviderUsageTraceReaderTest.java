package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeProviderUsageTraceReaderTest {

    @Test
    void readsProviderUsageFromTraceItem() {
        Map<String, Object> item = Map.of(
                "details", Map.of(
                        "providerUsage", Map.of(
                                "promptTokens", 12L,
                                "completionTokens", 5,
                                "source", "runtime-planner"
                        )
                )
        );

        assertThat(AgentRuntimeProviderUsageTraceReader.fromTraceItem(item))
                .isEqualTo(new AgentRuntimeProviderUsage(12, 5, "runtime-planner"));
    }

    @Test
    void readsStringNumbersAndDefaultsBlankSource() {
        Map<String, Object> item = Map.of(
                "details", Map.of(
                        "providerUsage", Map.of(
                                "promptTokens", "9",
                                "completionTokens", "bad",
                                "source", " "
                        )
                )
        );

        assertThat(AgentRuntimeProviderUsageTraceReader.fromTraceItem(item))
                .isEqualTo(new AgentRuntimeProviderUsage(9, 0, "trace"));
    }

    @Test
    void ignoresItemsWithoutProviderUsage() {
        assertThat(AgentRuntimeProviderUsageTraceReader.fromTraceItem(null)).isNull();
        assertThat(AgentRuntimeProviderUsageTraceReader.fromTraceItem(Map.of())).isNull();
        assertThat(AgentRuntimeProviderUsageTraceReader.fromTraceItem(Map.of("details", Map.of()))).isNull();
    }
}
