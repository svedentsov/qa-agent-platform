package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.MessageDto;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeMessageSummaryTest {

    @Test
    void fromTrimsAndTruncatesPlannerVisibleContent() {
        AgentRuntimeMessageSummary summary = AgentRuntimeMessageSummary.from(
                new MessageDto("USER", " 1234567890 "),
                6
        );

        assertThat(summary.type()).isEqualTo("user");
        assertThat(summary.content()).isEqualTo("12345...");
        assertThat(summary.truncated()).isTrue();
        assertThat(summary.summaryLine()).isEqualTo("user: 12345...");
    }

    @Test
    void fromUsesFallbackTypeWhenRoleIsMissing() {
        AgentRuntimeMessageSummary summary = AgentRuntimeMessageSummary.from(
                null,
                100,
                "UNKNOWN"
        );

        assertThat(summary.type()).isEqualTo("UNKNOWN");
        assertThat(summary.content()).isEmpty();
        assertThat(summary.truncated()).isFalse();
    }
}
