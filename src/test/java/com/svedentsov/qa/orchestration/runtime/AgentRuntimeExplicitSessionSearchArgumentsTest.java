package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitSessionSearchArguments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeExplicitSessionSearchArgumentsTest {

    @Test
    void includesExplicitSessionSearchFlagAndOptionalLimit() {
        Map<String, Object> arguments = new AgentRuntimeExplicitSessionSearchArguments("payment retry", 2).toMap();

        assertThat(arguments)
                .containsEntry("query", "payment retry")
                .containsEntry("limit", 2)
                .containsEntry("explicitSessionSearch", true);
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void omitsLimitWhenUserDidNotRequestIt() {
        Map<String, Object> arguments = new AgentRuntimeExplicitSessionSearchArguments("payment retry", null).toMap();

        assertThat(arguments)
                .containsEntry("query", "payment retry")
                .containsEntry("explicitSessionSearch", true)
                .doesNotContainKey("limit");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
