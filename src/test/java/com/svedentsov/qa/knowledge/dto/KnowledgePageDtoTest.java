package com.svedentsov.qa.knowledge.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgePageDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void fromConvertsR2dbcJsonToSerializableArtifactPayload() throws Exception {
        KnowledgePage page = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .title("API contract")
                .content("POST /api/payments")
                .editRevision(12L)
                .artifactPayloadJson(Json.of("""
                        {
                          "method": "POST",
                          "path": "/api/payments",
                          "status": 201
                        }
                        """))
                .build();

        KnowledgePageDto dto = KnowledgePageDto.from(page, objectMapper);
        String json = objectMapper.writeValueAsString(dto);

        assertThat(dto.artifactPayload())
                .containsEntry("method", "POST")
                .containsEntry("path", "/api/payments")
                .containsEntry("status", 201);
        assertThat(dto.editRevision()).isEqualTo(12L);
        assertThat(json)
                .contains("\"artifactPayload\"")
                .contains("\"editRevision\":12")
                .doesNotContain("artifactPayloadJson")
                .doesNotContain("JsonByteArrayInput");
    }
}
