package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeSessionSearchArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSessionSearchArgumentsTest {

    @Test
    void normalizesPrimarySessionSearchArguments() {
        AgentRuntimeSessionSearchArguments arguments = AgentRuntimeSessionSearchArguments.from(
                AgentRuntimeDecision.sessionSearch(Map.of(
                        "query", "  payment retry  ",
                        "role", "  USER  ",
                        "limit", "3"
                ), "need prior context"),
                "fallback query"
        );

        assertThat(arguments.query()).isEqualTo("payment retry");
        assertThat(arguments.role()).isEqualTo("USER");
        assertThat(arguments.limit()).isEqualTo(3);
    }

    @Test
    void normalizesLegacyAliasArgumentsAndCapsLimit() {
        AgentRuntimeSessionSearchArguments arguments = AgentRuntimeSessionSearchArguments.from(
                AgentRuntimeDecision.sessionSearch(Map.of(
                        "q", "  refund timeout  ",
                        "type", "  ASSISTANT  ",
                        "limit", "99"
                ), "need alias context"),
                "fallback query"
        );

        assertThat(arguments.query()).isEqualTo("refund timeout");
        assertThat(arguments.role()).isEqualTo("ASSISTANT");
        assertThat(arguments.limit()).isEqualTo(10);
    }

    @Test
    void usesTextAliasBeforeRequestFallbackAndDefaultsInvalidLimit() {
        AgentRuntimeSessionSearchArguments arguments = AgentRuntimeSessionSearchArguments.from(
                AgentRuntimeDecision.sessionSearch(Map.of(
                        "text", "  release blocker  ",
                        "limit", "not-a-number"
                ), "need text alias"),
                "fallback query"
        );

        assertThat(arguments.query()).isEqualTo("release blocker");
        assertThat(arguments.role()).isEmpty();
        assertThat(arguments.limit()).isEqualTo(5);
    }

    @Test
    void usesRequestQueryFallbackAndFloorsLimit() {
        AgentRuntimeSessionSearchArguments arguments = AgentRuntimeSessionSearchArguments.from(
                AgentRuntimeDecision.sessionSearch(Map.of("limit", "-4"), "need fallback"),
                "  user request query  "
        );

        assertThat(arguments.query()).isEqualTo("user request query");
        assertThat(arguments.role()).isEmpty();
        assertThat(arguments.limit()).isEqualTo(1);
    }
}
