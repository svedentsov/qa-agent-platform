package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Нормализует полезную нагрузку задачи доски в типизированный запрос агентской среды.
 */
final record AgentTaskRuntimeRequestInput(
        String query,
        UUID sessionId,
        String context,
        UniversalRequest.RagOptions ragOptions,
        List<UUID> fileIds,
        List<UUID> knowledgePageIds,
        List<AgentInvocationDto> agentMentions,
        String modelName
) {

    private static final String DEFAULT_QUERY = "Выполни агентскую задачу";
    private static final String SESSION_ID_KEY = "sessionId";
    private static final String RAG_OPTIONS_KEY = "ragOptions";
    private static final String FILE_IDS_KEY = "fileIds";
    private static final String KNOWLEDGE_PAGE_IDS_KEY = "knowledgePageIds";
    private static final String AGENT_MENTIONS_KEY = "agentMentions";

    static AgentTaskRuntimeRequestInput from(AgentTask task, Map<String, Object> input, ObjectMapper objectMapper) {
        return from(task, AgentTaskInputPayload.fromApi(input), objectMapper);
    }

    static AgentTaskRuntimeRequestInput from(AgentTask task, AgentTaskInputPayload input, ObjectMapper objectMapper) {
        AgentTaskInputPayload payload = input == null ? AgentTaskInputPayload.fromApi(Map.of()) : input;
        return new AgentTaskRuntimeRequestInput(
                payload.queryOrDefault(task, DEFAULT_QUERY),
                sessionId(task, payload),
                payload.context(),
                field(RAG_OPTIONS_KEY, () -> payload.ragOptions(true)),
                field(FILE_IDS_KEY, () -> payload.fileIds(true)),
                field(KNOWLEDGE_PAGE_IDS_KEY, () -> payload.knowledgePageIds(true)),
                field(AGENT_MENTIONS_KEY, () -> payload.agentMentions(objectMapper, true)),
                payload.modelName()
        );
    }

    UniversalRequest toRequest() {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                context,
                null,
                ragOptions,
                null,
                fileIds,
                knowledgePageIds,
                null,
                agentMentions,
                modelName,
                InteractionMode.AGENT
        );
    }

    private static UUID sessionId(AgentTask task, AgentTaskInputPayload input) {
        UUID explicit = field(SESSION_ID_KEY, input::sessionId);
        if (explicit != null) {
            return explicit;
        }
        String seed = "agent-task-board:" + (task == null || task.getId() == null ? UUID.randomUUID() : task.getId());
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T field(String fieldName, Supplier<T> parser) {
        try {
            return parser.get();
        } catch (IllegalArgumentException ex) {
            throw AgentTaskRuntimeRequestValidationException.invalidField(fieldName, ex);
        }
    }
}
