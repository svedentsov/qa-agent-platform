package com.svedentsov.qa.tms.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GenerateTestCasesAcceptedResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesStableGenerationAcceptedContract() throws Exception {
        UUID draftId = UUID.fromString("4f08f6ed-2f20-4e60-9687-6be54e2e4e99");

        String json = objectMapper.writeValueAsString(GenerateTestCasesAcceptedResponse.inProgress(draftId));

        assertThat(json)
                .contains("\"message\":\"Генерация тест-кейсов запущена\"")
                .contains("\"draftId\":\"4f08f6ed-2f20-4e60-9687-6be54e2e4e99\"")
                .contains("\"status\":\"IN_PROGRESS\"");
    }
}
