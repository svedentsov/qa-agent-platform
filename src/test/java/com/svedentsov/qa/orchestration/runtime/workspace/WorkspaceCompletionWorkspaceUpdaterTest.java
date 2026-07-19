package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionException;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class WorkspaceCompletionWorkspaceUpdaterTest {

    @Test
    void rejectsBadChecksumBeforeAnyWorkspaceWrite() {
        DatabaseClient database = mock(DatabaseClient.class);
        WorkspaceCompletionWorkspaceUpdater updater =
                new WorkspaceCompletionWorkspaceUpdater(database, new ObjectMapper());
        WorkspaceExecutionContracts.CompletionMessage message = message(
                canonicalPayload(false), "0".repeat(64));

        StepVerifier.create(updater.consume(message))
                .expectError(WorkspaceExecutionException.class)
                .verify();

        verifyNoInteractions(database);
    }

    @Test
    void rejectsUnknownCompletionFieldsBeforeAnyWorkspaceWrite() {
        DatabaseClient database = mock(DatabaseClient.class);
        WorkspaceCompletionWorkspaceUpdater updater =
                new WorkspaceCompletionWorkspaceUpdater(database, new ObjectMapper());
        String payload = canonicalPayload(true);
        WorkspaceExecutionContracts.CompletionMessage message = message(payload, sha256(payload));

        StepVerifier.create(updater.consume(message))
                .expectError(WorkspaceExecutionException.class)
                .verify();

        verifyNoInteractions(database);
    }

    private WorkspaceExecutionContracts.CompletionMessage message(String payload, String hash) {
        ObjectMapper mapper = new ObjectMapper();
        try {
            var root = mapper.readTree(payload);
            return new WorkspaceExecutionContracts.CompletionMessage(
                    UUID.fromString(root.path("eventId").asText()),
                    UUID.fromString(root.path("runId").asText()),
                    UUID.fromString(root.path("workspaceId").asText()),
                    UUID.fromString(root.path("boardId").asText()),
                    "WORKSPACE_RUN_COMPLETED",
                    hash,
                    payload,
                    UUID.randomUUID());
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private String canonicalPayload(boolean extraField) {
        String extra = extraField ? ",\"untrusted\":true" : "";
        return """
                {"schemaVersion":"workspace-completion-v1","eventId":"%s","runId":"%s",\
                "workspaceId":"%s","boardId":"%s","status":"SUCCEEDED",\
                "completedAt":"%s"%s}
                """.formatted(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Instant.parse("2026-07-11T12:00:00Z"), extra).replace("\\\n", "");
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
