package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChecklistGeneratorAgentTest {

    private final ChecklistGeneratorAgent agent = new ChecklistGeneratorAgent();

    @Test
    void generatesChecklistForFunctionality() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "functionality", "payment authorization",
                "description", "card payment flow"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details()).containsKey("checklist");
        assertThat(result.summary()).contains("6");
    }
}
