package com.svedentsov.qa.web.api.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSourceHandle;
import com.svedentsov.qa.assistant.contract.AssistantSourceLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FileResponseTest {

    @Test
    void publicJsonContainsLineageButNeverOwnerOrStorageLocator() throws Exception {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-07-09T10:00:00Z");
        AssistantSourceHandle source = new AssistantSourceHandle(
                sourceId,
                versionId,
                "requirements.md",
                List.of("requirements"),
                "b".repeat(64),
                "text/markdown",
                42L,
                AssistantSourceLifecycleStatus.READY,
                null,
                null,
                createdAt,
                createdAt
        );
        FileResponse response = new FileResponse(
                UUID.randomUUID(),
                "requirements.md",
                "text/markdown",
                42L,
                OffsetDateTime.parse("2026-07-09T10:00:00Z"),
                OffsetDateTime.parse("2026-07-09T10:01:00Z"),
                null,
                null,
                source,
                7L
        );

        JsonNode json = new ObjectMapper().findAndRegisterModules().valueToTree(response);

        assertThat(json.path("source").path("sourceId").asText()).isEqualTo(sourceId.toString());
        assertThat(json.path("source").path("versionId").asText()).isEqualTo(versionId.toString());
        assertThat(json.path("source").path("contentHash").asText()).isEqualTo("b".repeat(64));
        assertThat(json.path("sourceVersionNumber").asLong()).isEqualTo(7L);
        assertThat(json.has("userName")).isFalse();
        assertThat(json.has("filePath")).isFalse();
        assertThat(json.toString()).doesNotContain("storageUri", "ownerId", "tenantId");
    }
}
