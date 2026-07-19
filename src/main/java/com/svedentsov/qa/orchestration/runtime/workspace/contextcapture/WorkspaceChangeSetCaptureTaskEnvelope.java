package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;

record WorkspaceChangeSetCaptureTaskEnvelope(
        UUID captureId,
        UUID workspaceId,
        UUID runId,
        UUID stepId,
        String inputHash,
        String repositoryId,
        String baseRef,
        String headRef,
        String requestedBy,
        AssistantScope scope
) {
    private static final Set<String> ROOT_FIELDS = Set.of(
            "schemaVersion", "captureId", "workspaceId", "runId", "stepId",
            "capabilityId", "capabilityVersion", "capabilityType", "inputHash", "input");
    private static final Set<String> INPUT_FIELDS = Set.of(
            "repositoryId", "baseRef", "headRef", "requestedBy", "scope");
    private static final Set<String> SCOPE_FIELDS = Set.of(
            "tenantId", "projectId", "sessionId", "workspaceId");

    static WorkspaceChangeSetCaptureTaskEnvelope parse(ObjectMapper mapper, AgentTask task) {
        try {
            JsonNode root = mapper.readTree(task == null ? null : task.getInputPayload());
            if (root == null || !root.isObject() || !fields(root).equals(ROOT_FIELDS)
                    || !TASK_SCHEMA.equals(text(root, "schemaVersion"))
                    || !CAPABILITY_ID.equals(text(root, "capabilityId"))
                    || !CAPABILITY_VERSION.equals(text(root, "capabilityVersion"))
                    || !"TOOL_AGENT".equals(text(root, "capabilityType"))
                    || !root.path("input").isObject()
                    || !fields(root.path("input")).equals(INPUT_FIELDS)
                    || !root.path("input").path("scope").isObject()
                    || !fields(root.path("input").path("scope")).equals(SCOPE_FIELDS)) {
                throw invalid(null);
            }
            JsonNode input = root.path("input");
            JsonNode scope = input.path("scope");
            UUID workspaceId = uuid(root, "workspaceId");
            UUID scopedWorkspaceId = uuid(scope, "workspaceId");
            String inputHash = text(root, "inputHash");
            String repositoryId = text(input, "repositoryId");
            if (!workspaceId.equals(scopedWorkspaceId)
                    || !inputHash.matches("[0-9a-f]{64}")
                    || !repositoryId.matches("local:[0-9a-f]{64}")) {
                throw invalid(null);
            }
            return new WorkspaceChangeSetCaptureTaskEnvelope(
                    uuid(root, "captureId"), workspaceId, uuid(root, "runId"),
                    uuid(root, "stepId"), inputHash, repositoryId,
                    safeRef(text(input, "baseRef"), "baseRef"),
                    safeRef(text(input, "headRef"), "headRef"),
                    text(input, "requestedBy"),
                    new AssistantScope(
                            text(scope, "tenantId"), uuid(scope, "projectId"),
                            uuid(scope, "sessionId"), scopedWorkspaceId));
        } catch (WorkspaceChangeSetCaptureException error) {
            throw error;
        } catch (Exception error) {
            throw invalid(error);
        }
    }

    private static WorkspaceChangeSetCaptureException invalid(Throwable cause) {
        return new WorkspaceChangeSetCaptureException(
                "CONTEXT_CAPTURE_TASK_ENVELOPE_INVALID", cause);
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw invalid(null);
        }
        return value.textValue();
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(text(node, field));
    }
}
