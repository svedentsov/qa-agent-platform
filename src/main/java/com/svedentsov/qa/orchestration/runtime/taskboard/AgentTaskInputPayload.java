package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonObjectPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная оболочка над JSON-полезной нагрузкой задачи доски.
 *
 * <p>Класс оставляет сам JSON-контракт на основе карты для API и хранения, но локализует чтение
 * `inputPayload`, извлечение sessionId и выбор пользовательского текста задачи.</p>
 */
public record AgentTaskInputPayload(Map<String, Object> values) {

    private static final String SESSION_ID_KEY = "sessionId";
    private static final String QUERY_KEY = "query";
    private static final String TASK_KEY = "task";
    private static final String PROMPT_KEY = "prompt";
    private static final String CONTEXT_KEY = "context";
    private static final String RAG_OPTIONS_KEY = "ragOptions";
    private static final String FILE_IDS_KEY = "fileIds";
    private static final String KNOWLEDGE_PAGE_IDS_KEY = "knowledgePageIds";
    private static final String AGENT_MENTIONS_KEY = "agentMentions";
    private static final String MODEL_NAME_KEY = "modelName";
    private static final String MODEL_KEY = "model";
    private static final String TASK_WORKSPACE_ID_KEY = "taskWorkspaceId";
    private static final String TASK_WORKSPACE_PATH_KEY = "taskWorkspacePath";
    private static final String TASK_WORKSPACE_RUNTIME_MODE_ID_KEY = "taskWorkspaceRuntimeModeId";
    private static final String TASK_WORKSPACE_RUNTIME_MODE_FINGERPRINT_KEY = "taskWorkspaceRuntimeModeFingerprint";
    private static final String WORKSPACE_CAPABILITY_ID_KEY = "workspaceCapabilityId";
    private static final String WORKSPACE_CAPABILITY_VERSION_KEY = "workspaceCapabilityVersion";
    private static final String WORKSPACE_CAPABILITY_TYPE_KEY = "workspaceCapabilityType";

    public AgentTaskInputPayload {
        values = AgentRuntimeImmutableMaps.copyNestedStringKeys(values);
    }

    public static AgentTaskInputPayload fromApi(Map<String, Object> input) {
        return new AgentTaskInputPayload(input);
    }

    static AgentTaskInputPayload fromTask(AgentTask task, ObjectMapper objectMapper) throws JsonProcessingException {
        String raw = task == null ? null : task.getInputPayload();
        if (!AgentRuntimeRequestInputValues.hasText(raw)) {
            return new AgentTaskInputPayload(Map.of());
        }
        Map<String, Object> parsed = AgentRuntimeJsonObjectPayload.parseOrEmpty(raw, objectMapper);
        if ("workspace-step-task-v1".equals(parsed.get("schemaVersion"))) {
            Object nested = parsed.get("input");
            if (!(nested instanceof Map<?, ?> values)) {
                throw new IllegalArgumentException("Workspace step input must be a JSON object");
            }
            Map<String, Object> unwrapped = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("Workspace step input keys must be strings");
                }
                unwrapped.put(key, entry.getValue());
            }
            return new AgentTaskInputPayload(unwrapped);
        }
        return new AgentTaskInputPayload(parsed);
    }

    public AgentTaskInputPayload withScopedSessionId(UUID scopedSessionId) {
        if (scopedSessionId == null) {
            return this;
        }
        UUID explicitSessionId = sessionIdValue(true);
        if (explicitSessionId != null && !explicitSessionId.equals(scopedSessionId)) {
            throw new IllegalArgumentException("sessionId входной полезной нагрузки задачи должен совпадать с sessionId в запросе.");
        }
        Map<String, Object> updated = new LinkedHashMap<>(values);
        updated.put(SESSION_ID_KEY, scopedSessionId.toString());
        return new AgentTaskInputPayload(updated);
    }

    UUID sessionId() {
        return sessionIdValue(true);
    }

    String queryOrAssignedAgent(AgentTask task) {
        return queryOrDefault(task, null);
    }

    String queryOrDefault(AgentTask task, String defaultQuery) {
        return AgentRuntimeRequestInputValues.firstNonBlank(
                stringValue(QUERY_KEY),
                stringValue(TASK_KEY),
                stringValue(PROMPT_KEY),
                task == null ? null : task.getAssignedAgent(),
                defaultQuery
        );
    }

    String context() {
        return stringValue(CONTEXT_KEY);
    }

    UniversalRequest.RagOptions ragOptions(boolean strict) {
        return AgentRuntimeRequestInputValues.ragOptions(values.get(RAG_OPTIONS_KEY), strict);
    }

    List<UUID> fileIds(boolean strict) {
        return AgentRuntimeRequestInputValues.uuidList(values.get(FILE_IDS_KEY), strict);
    }

    List<UUID> knowledgePageIds(boolean strict) {
        return AgentRuntimeRequestInputValues.uuidList(values.get(KNOWLEDGE_PAGE_IDS_KEY), strict);
    }

    List<AgentInvocationDto> agentMentions(ObjectMapper objectMapper, boolean strict) {
        return AgentRuntimeRequestInputValues.agentMentions(values.get(AGENT_MENTIONS_KEY), objectMapper, strict);
    }

    String modelName() {
        return AgentRuntimeRequestInputValues.firstNonBlank(
                stringValue(MODEL_NAME_KEY),
                stringValue(MODEL_KEY)
        );
    }

    String taskWorkspaceId() {
        return stringValue(TASK_WORKSPACE_ID_KEY);
    }

    String taskWorkspacePath() {
        return stringValue(TASK_WORKSPACE_PATH_KEY);
    }

    String taskWorkspaceRuntimeModeId() {
        return stringValue(TASK_WORKSPACE_RUNTIME_MODE_ID_KEY);
    }

    String taskWorkspaceRuntimeModeFingerprint() {
        return stringValue(TASK_WORKSPACE_RUNTIME_MODE_FINGERPRINT_KEY);
    }

    String workspaceCapabilityId() {
        return stringValue(WORKSPACE_CAPABILITY_ID_KEY);
    }

    String workspaceCapabilityVersion() {
        return stringValue(WORKSPACE_CAPABILITY_VERSION_KEY);
    }

    String workspaceCapabilityType() {
        return stringValue(WORKSPACE_CAPABILITY_TYPE_KEY);
    }

    private UUID sessionIdValue(boolean strict) {
        return AgentRuntimeRequestInputValues.uuidValue(values.get(SESSION_ID_KEY), strict);
    }

    private String stringValue(String key) {
        return AgentRuntimeRequestInputValues.stringValue(values.get(key));
    }
}
