package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureArtifactCodec.VerifiedArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetScmResolver.ResolvedChangeSet;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceChangeSetCapturePayloadBoundaryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final UUID CAPTURE_ID = UUID.fromString("81000000-0000-0000-0000-000000000001");
    private static final UUID WORKSPACE_ID = UUID.fromString("81000000-0000-0000-0000-000000000002");
    private static final UUID RUN_ID = UUID.fromString("81000000-0000-0000-0000-000000000003");
    private static final UUID STEP_ID = UUID.fromString("81000000-0000-0000-0000-000000000004");
    private static final UUID PROJECT_ID = UUID.fromString("81000000-0000-0000-0000-000000000005");
    private static final UUID SESSION_ID = UUID.fromString("81000000-0000-0000-0000-000000000006");
    private static final String INPUT_HASH = "a".repeat(64);
    private static final String REPOSITORY_ID = "local:" + "b".repeat(64);
    private static final String BASE_COMMIT = "c".repeat(40);
    private static final String HEAD_COMMIT = "d".repeat(40);
    private static final Instant OBSERVED_AT = Instant.parse("2026-07-14T10:00:00Z");

    @Test
    void taskEnvelopeAcceptsOnlyTheExactServerOwnedShape() throws Exception {
        ObjectNode valid = validEnvelope();
        WorkspaceChangeSetCaptureTaskEnvelope parsed = parse(valid);
        assertThat(parsed.captureId()).isEqualTo(CAPTURE_ID);
        assertThat(parsed.workspaceId()).isEqualTo(WORKSPACE_ID);
        assertThat(parsed.repositoryId()).isEqualTo(REPOSITORY_ID);
        assertThat(parsed.scope().projectId()).isEqualTo(PROJECT_ID);

        assertInvalidTask(null);
        AgentTask malformed = new AgentTask();
        malformed.setInputPayload("{");
        assertInvalidTask(malformed);
        for (JsonNode root : List.of(MAPPER.nullNode(), MAPPER.createArrayNode(), MAPPER.createObjectNode())) {
            assertInvalid(root);
        }
        assertInvalid(valid.deepCopy().put("extra", "x"));
        assertInvalid(valid.deepCopy().put("schemaVersion", "wrong"));
        assertInvalid(valid.deepCopy().put("capabilityId", "wrong"));
        assertInvalid(valid.deepCopy().put("capabilityVersion", "wrong"));
        assertInvalid(valid.deepCopy().put("capabilityType", "wrong"));
        assertInvalid(valid.deepCopy().put("input", "wrong"));

        ObjectNode missingInputField = valid.deepCopy();
        ((ObjectNode) missingInputField.path("input")).remove("repositoryId");
        assertInvalid(missingInputField);
        ObjectNode extraInputField = valid.deepCopy();
        ((ObjectNode) extraInputField.path("input")).put("extra", "x");
        assertInvalid(extraInputField);
        ObjectNode nonObjectScope = valid.deepCopy();
        ((ObjectNode) nonObjectScope.path("input")).put("scope", "wrong");
        assertInvalid(nonObjectScope);
        ObjectNode missingScopeField = valid.deepCopy();
        ((ObjectNode) missingScopeField.path("input").path("scope")).remove("tenantId");
        assertInvalid(missingScopeField);
        ObjectNode extraScopeField = valid.deepCopy();
        ((ObjectNode) extraScopeField.path("input").path("scope")).put("extra", "x");
        assertInvalid(extraScopeField);

        ObjectNode workspaceMismatch = valid.deepCopy();
        ((ObjectNode) workspaceMismatch.path("input").path("scope"))
                .put("workspaceId", UUID.randomUUID().toString());
        assertInvalid(workspaceMismatch);
        assertInvalid(valid.deepCopy().put("inputHash", "x"));
        ObjectNode invalidRepository = valid.deepCopy();
        ((ObjectNode) invalidRepository.path("input")).put("repositoryId", "x");
        assertInvalid(invalidRepository);
        ObjectNode invalidBaseRef = valid.deepCopy();
        ((ObjectNode) invalidBaseRef.path("input")).put("baseRef", "../main");
        assertInvalid(invalidBaseRef);
        ObjectNode invalidUuid = valid.deepCopy().put("runId", "not-a-uuid");
        assertInvalid(invalidUuid);
        ObjectNode missingText = valid.deepCopy();
        ((ObjectNode) missingText.path("input")).remove("requestedBy");
        assertInvalid(missingText);
        ObjectNode nonText = valid.deepCopy();
        ((ObjectNode) nonText.path("input")).put("requestedBy", 1);
        assertInvalid(nonText);
        ObjectNode blankText = valid.deepCopy();
        ((ObjectNode) blankText.path("input")).put("requestedBy", " ");
        assertInvalid(blankText);
    }

    @Test
    void successArtifactIsDeterministicAndVerificationRejectsEveryBindingMutation() throws Exception {
        WorkspaceChangeSetCaptureArtifactCodec codec = new WorkspaceChangeSetCaptureArtifactCodec(MAPPER);
        WorkspaceChangeSetCaptureTaskEnvelope envelope = parse(validEnvelope());
        String evidenceHash = WorkspaceChangeSetCaptureHashing.evidenceHash(
                INPUT_HASH, BASE_COMMIT, HEAD_COMMIT, OBSERVED_AT);
        ResolvedChangeSet resolved = new ResolvedChangeSet(
                REPOSITORY_ID, "main", BASE_COMMIT, "HEAD", HEAD_COMMIT,
                OBSERVED_AT, evidenceHash);
        String payload = codec.success(resolved);
        VerifiedArtifact verified = codec.verifySuccess(envelope, payload);
        assertThat(verified.payloadJson()).isEqualTo(payload);
        assertThat(verified.observedAt()).isEqualTo(OBSERVED_AT);
        assertThat(verified.evidenceHash()).isEqualTo(evidenceHash);

        ObjectNode valid = (ObjectNode) MAPPER.readTree(payload);
        for (JsonNode malformed : List.of(
                MAPPER.nullNode(), MAPPER.createArrayNode(), MAPPER.createObjectNode(),
                valid.deepCopy().put("extra", "x"),
                valid.deepCopy().put("schemaVersion", "wrong"),
                valid.deepCopy().put("repositoryId", "local:" + "e".repeat(64)),
                valid.deepCopy().put("baseRef", "other"),
                valid.deepCopy().put("headRef", "other"),
                valid.deepCopy().put("baseCommit", "x"),
                valid.deepCopy().put("headCommit", "x"),
                valid.deepCopy().put("headCommit", BASE_COMMIT),
                valid.deepCopy().put("observedAt", "not-an-instant"),
                valid.deepCopy().put("evidenceHash", "e".repeat(64)))) {
            assertInvalidArtifact(codec, envelope, malformed.toString());
        }
        ObjectNode missing = valid.deepCopy();
        missing.remove("baseCommit");
        assertInvalidArtifact(codec, envelope, missing.toString());
        ObjectNode nonText = valid.deepCopy().put("baseCommit", 1);
        assertInvalidArtifact(codec, envelope, nonText.toString());
        ObjectNode blank = valid.deepCopy().put("baseCommit", " ");
        assertInvalidArtifact(codec, envelope, blank.toString());
        assertInvalidArtifact(codec, envelope, "{");
    }

    @Test
    void failureCodesAreAllowlistedAndEncodingFailuresRemainTyped() {
        WorkspaceChangeSetCaptureArtifactCodec codec = new WorkspaceChangeSetCaptureArtifactCodec(MAPPER);
        assertThat(codec.safeFailureCode("CONTEXT_CAPTURE_FAILED:REF.1"))
                .isEqualTo("CONTEXT_CAPTURE_FAILED:REF.1");
        for (String invalid : new String[]{null, "", "lowercase", "BAD SPACE", "A".repeat(161)}) {
            assertThat(codec.safeFailureCode(invalid)).isEqualTo("CONTEXT_CAPTURE_FAILED");
        }
        assertThat(codec.failure(null)).contains("CONTEXT_CAPTURE_FAILED");

        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.copy()).thenReturn(failing);
        when(failing.findAndRegisterModules()).thenReturn(failing);
        when(failing.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)).thenReturn(failing);
        try {
            when(failing.writeValueAsString(any())).thenThrow(new IllegalStateException("encoding"));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
        WorkspaceChangeSetCaptureArtifactCodec failingCodec =
                new WorkspaceChangeSetCaptureArtifactCodec(failing);
        assertThatThrownBy(() -> failingCodec.failure("FAIL"))
                .isInstanceOf(WorkspaceChangeSetCaptureException.class)
                .hasMessage("CONTEXT_CAPTURE_ARTIFACT_ENCODING_FAILED")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    private WorkspaceChangeSetCaptureTaskEnvelope parse(ObjectNode root) throws Exception {
        AgentTask task = new AgentTask();
        task.setInputPayload(MAPPER.writeValueAsString(root));
        return WorkspaceChangeSetCaptureTaskEnvelope.parse(MAPPER, task);
    }

    private void assertInvalid(JsonNode root) {
        assertThatThrownBy(() -> {
            AgentTask task = new AgentTask();
            task.setInputPayload(MAPPER.writeValueAsString(root));
            WorkspaceChangeSetCaptureTaskEnvelope.parse(MAPPER, task);
        }).isInstanceOf(WorkspaceChangeSetCaptureException.class)
                .hasMessage("CONTEXT_CAPTURE_TASK_ENVELOPE_INVALID");
    }

    private void assertInvalidTask(AgentTask task) {
        assertThatThrownBy(() -> WorkspaceChangeSetCaptureTaskEnvelope.parse(MAPPER, task))
                .isInstanceOf(WorkspaceChangeSetCaptureException.class)
                .hasMessage("CONTEXT_CAPTURE_TASK_ENVELOPE_INVALID");
    }

    private void assertInvalidArtifact(WorkspaceChangeSetCaptureArtifactCodec codec,
                                       WorkspaceChangeSetCaptureTaskEnvelope envelope,
                                       String payload) {
        assertThatThrownBy(() -> codec.verifySuccess(envelope, payload))
                .isInstanceOf(WorkspaceChangeSetCaptureException.class)
                .hasMessage("CONTEXT_CAPTURE_ARTIFACT_INVALID");
    }

    private ObjectNode validEnvelope() {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schemaVersion", TASK_SCHEMA);
        root.put("captureId", CAPTURE_ID.toString());
        root.put("workspaceId", WORKSPACE_ID.toString());
        root.put("runId", RUN_ID.toString());
        root.put("stepId", STEP_ID.toString());
        root.put("capabilityId", CAPABILITY_ID);
        root.put("capabilityVersion", CAPABILITY_VERSION);
        root.put("capabilityType", "TOOL_AGENT");
        root.put("inputHash", INPUT_HASH);
        ObjectNode input = root.putObject("input");
        input.put("repositoryId", REPOSITORY_ID);
        input.put("baseRef", "main");
        input.put("headRef", "HEAD");
        input.put("requestedBy", "qa-user");
        ObjectNode scope = input.putObject("scope");
        scope.put("tenantId", "tenant-a");
        scope.put("projectId", PROJECT_ID.toString());
        scope.put("sessionId", SESSION_ID.toString());
        scope.put("workspaceId", WORKSPACE_ID.toString());
        return root;
    }
}
