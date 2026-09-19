package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeRagRequestArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRagRequestArgumentsTest {

    @Test
    void exportsQueryOnlyArguments() {
        Map<String, Object> arguments = AgentRuntimeRagRequestArguments.queryOnly("Find docs").toMap();

        assertThat(arguments)
                .containsEntry("query", "Find docs")
                .doesNotContainKey("topK")
                .doesNotContainKey("similarityThreshold");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void decisionArgumentsOverrideRequestFallbacksButDoNotForwardPlannerModelOverride() {
        UUID sessionId = UUID.randomUUID();
        UUID parentMessageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "Fallback query",
                sessionId,
                parentMessageId,
                null,
                List.of(),
                new UniversalRequest.RagOptions(null, 3, 0.7),
                null,
                List.of(fileId),
                List.of(knowledgePageId),
                null,
                List.of(),
                "rag-model",
                InteractionMode.AGENT
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of(
                "query", "Decision query",
                "topK", "8",
                "similarityThreshold", "0.82"
        ), "need evidence");

        AgentRuntimeRagRequestArguments arguments = AgentRuntimeRagRequestArguments.from(decision, request);
        RagQueryRequest ragRequest = arguments.toRagQueryRequest(request);

        Map<String, Object> exported = arguments.toMap();

        assertThat(exported)
                .containsEntry("query", "Decision query")
                .containsEntry("topK", 8)
                .containsEntry("similarityThreshold", 0.82);
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(ragRequest.query()).isEqualTo("Decision query");
        assertThat(ragRequest.sessionId()).isEqualTo(sessionId);
        assertThat(ragRequest.parentMessageId()).isEqualTo(parentMessageId);
        assertThat(ragRequest.topK()).isEqualTo(8);
        assertThat(ragRequest.similarityThreshold()).isEqualTo(0.82);
        assertThat(ragRequest.fileIds()).containsExactly(fileId);
        assertThat(ragRequest.knowledgePageIds()).containsExactly(knowledgePageId);
        assertThat(ragRequest.modelName()).isNull();
    }
}
