package com.svedentsov.qa.tms.agent.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentCollaborationDashboardResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesStableDashboardContract() throws Exception {
        String json = objectMapper.writeValueAsString(new AgentCollaborationDashboardResponse(
                3,
                2,
                1,
                List.of(),
                4,
                List.of()
        ));

        assertThat(json)
                .contains("\"activeMappings\":3")
                .contains("\"pendingDelegations\":2")
                .contains("\"pendingApprovals\":1")
                .contains("\"recentEvents\":[]")
                .contains("\"activeAgentsCount\":4")
                .contains("\"activeAgents\":[]");
    }
}
