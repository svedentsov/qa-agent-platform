package com.svedentsov.qa.tms.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.api.dto.MergeDtos.MergePreviewResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MergePreviewResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesStableMergePreviewErrorContract() throws Exception {
        String json = objectMapper.writeValueAsString(MergePreviewResponse.error("Недостаточно тест-кейсов"));

        assertThat(json)
                .contains("\"success\":false")
                .contains("\"error\":\"Недостаточно тест-кейсов\"")
                .contains("\"proposedTitle\":null");
    }
}
