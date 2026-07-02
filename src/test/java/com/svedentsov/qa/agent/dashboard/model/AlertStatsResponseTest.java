package com.svedentsov.qa.agent.dashboard.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AlertStatsResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesStableAlertStatsContract() throws Exception {
        String json = objectMapper.writeValueAsString(new AlertStatsResponse(6, 3, 2, 1, 1, 2));

        assertThat(json)
                .contains("\"total\":6")
                .contains("\"active\":3")
                .contains("\"acknowledged\":2")
                .contains("\"resolved\":1")
                .contains("\"critical\":1")
                .contains("\"warning\":2");
    }
}
