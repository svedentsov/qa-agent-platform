package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRequestPayloadDefaultsTest {

    @Test
    void typedRequestDefaultsExposeQuestionAndContextForCallAgent() {
        Map<String, Object> payload = new LinkedHashMap<>(Map.of("subtask", "compare child results"));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "read-only-checklist",
                Map.of(
                        "query", "Run read-only child checklist",
                        "context", Map.of("source", "typed-contract")
                ),
                "delegated child"
        );

        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(payload, decision);

        assertThat(payload)
                .containsEntry("question", "Run read-only child checklist")
                .containsKey("context")
                .doesNotContainKeys("userQuestion", "technicalContext");
        assertThat(castMap(payload.get("context")))
                .containsEntry("source", "typed-contract")
                .containsEntry("route", "agent-runtime-call-agent")
                .containsEntry("target", "read-only-checklist")
                .containsEntry("subtask", "compare child results");
    }

    @Test
    void typedRequestDefaultsExposeQuestionAndContextForDelegatedTask() {
        Map<String, Object> payload = new LinkedHashMap<>(Map.of("query", "Parent query"));
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run delegated checklist"),
                "delegated child"
        );

        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(payload, decision);

        assertThat(payload)
                .containsEntry("question", "Run delegated checklist")
                .containsKey("context")
                .doesNotContainKeys("userQuestion", "technicalContext");
        assertThat(castMap(payload.get("context")))
                .containsEntry("route", "agent-runtime-delegated-subtask")
                .containsEntry("target", "read-only-checklist")
                .containsEntry("subtask", "Run delegated checklist");
    }

    @Test
    void contextPayloadAddsChildMetadataAndKeepsNestedSnapshot() {
        Map<String, Object> nestedMetadata = new LinkedHashMap<>();
        nestedMetadata.put("line", "before");
        Map<String, Object> extraMetadata = new LinkedHashMap<>();
        extraMetadata.put("parentExecutionId", "parent-1");
        extraMetadata.put("metadata", nestedMetadata);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Child task"),
                "delegated child"
        );

        Map<String, Object> context = AgentRuntimeRequestPayloadDefaults.contextPayload(
                new LinkedHashMap<>(),
                decision,
                extraMetadata
        );
        nestedMetadata.put("line", "after");

        assertThat(context)
                .containsEntry("route", "agent-runtime-delegated-subtask")
                .containsEntry("target", "read-only-checklist")
                .containsEntry("subtask", "Child task")
                .containsEntry("parentExecutionId", "parent-1");
        assertThat(castMap(context.get("metadata"))).containsEntry("line", "before");
        assertThatThrownBy(() -> context.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> castMap(context.get("metadata")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nonToolDecisionDoesNotMutatePayload() {
        Map<String, Object> payload = new LinkedHashMap<>(Map.of("query", "search capabilities"));
        AgentRuntimeDecision decision = AgentRuntimeDecision.capabilitySearch(Map.of("query", "search"), "lookup");

        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(payload, decision);

        assertThat(payload)
                .containsOnly(Map.entry("query", "search capabilities"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
