package com.svedentsov.qa.iam.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IamAuditRepositoryTest {

    @Test
    void metadataSerializationFailureIsFailClosedBeforeDatabaseMutation() throws Exception {
        DatabaseClient databaseClient = mock(DatabaseClient.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        when(objectMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") { });
        IamAuditRepository repository = new IamAuditRepository(databaseClient, objectMapper);
        IamAuditEvent event = new IamAuditEvent(
                Instant.now(), "USER_ACCESS_REPLACED", "SUCCESS",
                UUID.randomUUID(), "operator", "HUMAN",
                "USER", UUID.randomUUID(), "target", "approved change",
                "correlation", "127.0.0.1", Map.of("before", Map.of("roles", "USER"))
        );

        assertThatThrownBy(() -> repository.append(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to serialize IAM audit metadata")
                .hasMessageNotContaining("operator")
                .hasMessageNotContaining("target");
        verifyNoInteractions(databaseClient);
    }
}
