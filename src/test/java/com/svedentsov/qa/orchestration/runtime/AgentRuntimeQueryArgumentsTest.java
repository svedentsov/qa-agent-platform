package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeQueryArguments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeQueryArgumentsTest {

    @Test
    void exportsQueryArgumentContract() {
        Map<String, Object> arguments = AgentRuntimeQueryArguments.fromQuery("проверь сценарий").toMap();

        assertThat(arguments)
                .containsOnlyKeys("query")
                .containsEntry("query", "проверь сценарий");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
