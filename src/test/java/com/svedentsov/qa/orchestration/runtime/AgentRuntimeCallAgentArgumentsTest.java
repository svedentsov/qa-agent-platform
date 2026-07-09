package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeCallAgentArguments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCallAgentArgumentsTest {

    @Test
    void buildsSlashMentionArgumentsWithExplicitMentionFlagOnly() {
        Map<String, Object> arguments = AgentRuntimeCallAgentArguments.slashMention("/qa run").toMap();

        assertThat(arguments)
                .containsEntry("query", "/qa run")
                .containsEntry("explicitAgentMention", true)
                .doesNotContainKeys("delegatedRuntime", "subtask");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void buildsDelegatedMentionArgumentsWithOptionalSubtask() {
        Map<String, Object> delegated = AgentRuntimeCallAgentArguments
                .delegatedMention(null, "  Проверить отчет  ")
                .toMap();
        Map<String, Object> withoutSubtask = AgentRuntimeCallAgentArguments
                .delegatedMention("Child query", " ")
                .toMap();

        assertThat(delegated)
                .containsEntry("query", "")
                .containsEntry("subtask", "  Проверить отчет  ")
                .containsEntry("delegatedRuntime", true)
                .containsEntry("explicitAgentMention", true);

        assertThat(withoutSubtask)
                .containsEntry("query", "Child query")
                .doesNotContainKey("subtask");
        assertThatThrownBy(() -> delegated.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> withoutSubtask.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
