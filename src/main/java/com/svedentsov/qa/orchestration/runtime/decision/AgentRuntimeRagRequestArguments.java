package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные аргументы действия агентской среды {@code CALL_RAG}.
 */
public record AgentRuntimeRagRequestArguments(
        String query,
        Integer topK,
        Double similarityThreshold
) {

    public static AgentRuntimeRagRequestArguments queryOnly(String query) {
        return new AgentRuntimeRagRequestArguments(query, null, null);
    }

    public static AgentRuntimeRagRequestArguments from(AgentRuntimeDecision decision, UniversalRequest request) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        UniversalRequest.RagOptions requestOptions = request == null ? null : request.ragOptions();
        return new AgentRuntimeRagRequestArguments(
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        arguments.value("query"),
                        request == null ? null : request.query()
                ),
                arguments.integerValue("topK", requestOptions == null ? null : requestOptions.topK()),
                arguments.doubleValue(
                        "similarityThreshold",
                        requestOptions == null ? null : requestOptions.similarityThreshold()
                )
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        putIfPresent(arguments, "query", query);
        putIfPresent(arguments, "topK", topK);
        putIfPresent(arguments, "similarityThreshold", similarityThreshold);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }

    public RagQueryRequest toRagQueryRequest(UniversalRequest request) {
        return new RagQueryRequest(
                query,
                request == null ? null : request.sessionId(),
                request == null ? null : request.parentMessageId(),
                topK,
                similarityThreshold,
                request == null ? null : request.fileIds(),
                request == null ? null : request.knowledgePageIds(),
                request == null
                        ? null
                        : UniversalAssistantContractMapper.toAssistantPromptUsages(request.promptUsages()),
                null,
                request == null ? null : request.clientTurnId()
        );
    }

    private static void putIfPresent(Map<String, Object> arguments, String key, Object value) {
        if (value != null) {
            arguments.put(key, value);
        }
    }
}
