package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitSkillViewArguments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeExplicitSkillViewArgumentsTest {

    @Test
    void includesExplicitSkillViewFlagAndRequestedTarget() {
        Map<String, Object> arguments = new AgentRuntimeExplicitSkillViewArguments("skill:api-e2e").toMap();

        assertThat(arguments)
                .containsEntry("explicitSkillView", true)
                .containsEntry("requestedTarget", "skill:api-e2e");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void keepsRequestedTargetKeyForBlankLegacyInput() {
        Map<String, Object> arguments = new AgentRuntimeExplicitSkillViewArguments(null).toMap();

        assertThat(arguments)
                .containsEntry("explicitSkillView", true)
                .containsEntry("requestedTarget", "");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
