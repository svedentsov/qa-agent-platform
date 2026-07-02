package com.svedentsov.qa.tms.agent.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentIntegrationStatusResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesStableIntegrationStatusContract() throws Exception {
        String json = objectMapper.writeValueAsString(new AgentIntegrationStatusResponse(7, "ACTIVE"));

        assertThat(json)
                .contains("\"totalConfigs\":7")
                .contains("\"status\":\"ACTIVE\"");
    }
}
