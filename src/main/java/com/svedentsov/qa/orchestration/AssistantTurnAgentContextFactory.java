package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.assistant.contract.AssistantOpenApiSource;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;

import java.util.HashMap;
import java.util.Map;

/** Projects a neutral assistant command onto the existing agent-pipeline context boundary. */
final class AssistantTurnAgentContextFactory {

    private AssistantTurnAgentContextFactory() {
    }

    static AgentContext from(AssistantTurnRequest request) {
        Map<String, Object> payload = new HashMap<>();
        put(payload, "query", request.query());
        put(payload, "sessionId", request.sessionId());
        put(payload, "context", request.context());
        put(payload, "history", request.history());
        put(payload, "ragOptions", request.ragOptions());
        put(payload, "source", openApiSource(request.openApiSource()));
        put(payload, "fileIds", request.fileIds());
        put(payload, "knowledgePageIds", request.knowledgePageIds());
        put(payload, "promptUsages", request.promptUsages());
        put(payload, "agentMentions", request.agentMentions());
        put(payload, "modelName", request.modelName());
        put(payload, "mode", request.mode() == null ? null : request.mode().name());
        put(payload, "clientTurnId", request.clientTurnId());
        return AgentContext.builder().sessionId(request.sessionId()).payload(payload).build();
    }

    private static OpenApiSourceRequest openApiSource(AssistantOpenApiSource source) {
        return switch (source) {
            case null -> null;
            case AssistantOpenApiSource.ByUrl value -> new OpenApiSourceRequest.ByUrl(value.value());
            case AssistantOpenApiSource.ByContent value -> new OpenApiSourceRequest.ByContent(value.value());
        };
    }

    private static void put(Map<String, Object> payload, String key, Object value) {
        if (value != null) {
            payload.put(key, value);
        }
    }
}
