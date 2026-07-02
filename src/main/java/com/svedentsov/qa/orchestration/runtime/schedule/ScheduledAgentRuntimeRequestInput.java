package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Нормализует параметры плановой задачи в типизированный запрос агентского runtime.
 */
final record ScheduledAgentRuntimeRequestInput(
        String query,
        UUID sessionId,
        String context,
        UniversalRequest.RagOptions ragOptions,
        List<UUID> fileIds,
        List<UUID> knowledgePageIds,
        List<AgentInvocationDto> agentMentions,
        String modelName
) {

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
    private static final String SESSION_ID_KEY = "sessionId";

    static ScheduledAgentRuntimeRequestInput from(
            ScheduledJob job,
            Map<String, Object> parameters,
            ObjectMapper objectMapper
    ) {
        Map<String, Object> payload = parameters == null ? Map.of() : parameters;
        return new ScheduledAgentRuntimeRequestInput(
                query(job, payload),
                sessionId(job, payload),
                AgentRuntimeRequestInputValues.stringValue(payload.get(CONTEXT_KEY)),
                field(RAG_OPTIONS_KEY, () -> AgentRuntimeRequestInputValues.ragOptions(payload.get(RAG_OPTIONS_KEY), true)),
                field(FILE_IDS_KEY, () -> AgentRuntimeRequestInputValues.uuidList(payload.get(FILE_IDS_KEY), true)),
                field(KNOWLEDGE_PAGE_IDS_KEY, () -> AgentRuntimeRequestInputValues.uuidList(payload.get(KNOWLEDGE_PAGE_IDS_KEY), true)),
                field(AGENT_MENTIONS_KEY, () -> AgentRuntimeRequestInputValues.agentMentions(payload.get(AGENT_MENTIONS_KEY), objectMapper, true)),
                AgentRuntimeRequestInputValues.firstNonBlank(
                        AgentRuntimeRequestInputValues.stringValue(payload.get(MODEL_NAME_KEY)),
                        AgentRuntimeRequestInputValues.stringValue(payload.get(MODEL_KEY))
                )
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

    private static String query(ScheduledJob job, Map<String, Object> payload) {
        return AgentRuntimeRequestInputValues.firstNonBlank(
                AgentRuntimeRequestInputValues.stringValue(payload.get(QUERY_KEY)),
                AgentRuntimeRequestInputValues.stringValue(payload.get(TASK_KEY)),
                AgentRuntimeRequestInputValues.stringValue(payload.get(PROMPT_KEY)),
                job == null ? null : job.getName()
        );
    }

    private static UUID sessionId(ScheduledJob job, Map<String, Object> parameters) {
        UUID explicit = field(SESSION_ID_KEY, () -> AgentRuntimeRequestInputValues.uuidValue(parameters.get(SESSION_ID_KEY), true));
        if (explicit != null) {
            return explicit;
        }
        String seed = "scheduled-agent-runtime:" + (job == null || job.getId() == null ? UUID.randomUUID() : job.getId());
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T field(String fieldName, Supplier<T> parser) {
        try {
            return parser.get();
        } catch (IllegalArgumentException ex) {
            throw ScheduledAgentRuntimeRequestValidationException.invalidField(fieldName, ex);
        }
    }
}
