package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HierarchicalChecklistBuilderAgentTest {

    private final HierarchicalChecklistBuilderAgent agent = new HierarchicalChecklistBuilderAgent();

    @Test
    void buildsHierarchyForFeature() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "feature", "payment dashboard",
                "context", "authorization status and receipt download"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details()).containsKey("hierarchicalChecklist");
        assertThat(result.summary()).contains("8");
    }
}
