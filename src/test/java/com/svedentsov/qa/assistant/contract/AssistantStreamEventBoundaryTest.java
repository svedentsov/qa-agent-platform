package com.svedentsov.qa.assistant.contract;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantStreamEventBoundaryTest {

    @Test
    void sourcesSnapshotNullableAndMutableLists() {
        AssistantStreamEvent.Sources absent = new AssistantStreamEvent.Sources(null, null, "prompt");
        assertThat(absent.sources()).isNull();
        assertThat(absent.queryFormationHistory()).isNull();

        List<AssistantSourceCitation> sources = new ArrayList<>();
        List<AssistantQueryStep> steps = new ArrayList<>();
        AssistantStreamEvent.Sources present = new AssistantStreamEvent.Sources(sources, steps, "prompt");
        sources.add(new AssistantSourceCitation("source", "text", null, "chunk", 1.0));
        steps.add(new AssistantQueryStep("step", "description", "result"));
        assertThat(present.sources()).isEmpty();
        assertThat(present.queryFormationHistory()).isEmpty();
        assertThatThrownBy(() -> present.sources().add(null))
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void workflowTraceChoosesExplicitDirectNestedAndMessageTitles() {
        AssistantStreamEvent.WorkflowTrace explicit = new AssistantStreamEvent.WorkflowTrace(
            "event", " explicit ", "message", mutableDetails());
        assertThat(explicit.title()).isEqualTo("explicit");
        assertThat(explicit.details()).containsKey("nestedMap");
        assertThatThrownBy(() -> explicit.details().put("late", true))
            .isInstanceOf(UnsupportedOperationException.class);

        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", null, "message", Map.of("title", " direct ")).title())
            .isEqualTo("direct");
        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", null, "message", Map.of("title", " ", "summary", 42)).title())
            .isEqualTo("42");
        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", null, "message", Map.of("details", Map.of("reason", true))).title())
            .isEqualTo("true");
        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", null, " fallback ", Map.of("details", "not-a-map")).title())
            .isEqualTo("fallback");
        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", null, " ", Map.of()).title()).isNull();
        assertThat(new AssistantStreamEvent.WorkflowTrace(
            "event", "message", null).title()).isEqualTo("message");
    }

    @Test
    void workflowTraceConvenienceConstructorAndScalarFallbacksStayStable() {
        AssistantStreamEvent.WorkflowTrace trace = new AssistantStreamEvent.WorkflowTrace(
            "event", "message", Map.of("summary", false));
        assertThat(trace.title()).isEqualTo("false");

        AssistantStreamEvent.WorkflowTrace scalar = new AssistantStreamEvent.WorkflowTrace(
            "event", null, "message", Map.of("reason", new Object()));
        assertThat(scalar.title()).isEqualTo("message");
    }

    @Test
    void errorNormalizesMessageCodeRetryabilityAndDiagnosticReference() {
        AssistantStreamEvent.Error defaults = new AssistantStreamEvent.Error(null, null, true, null);
        assertThat(defaults.message()).isEqualTo("Assistant operation failed.");
        assertThat(defaults.code()).isEqualTo(AssistantErrorCode.INTERNAL_FAILURE);
        assertThat(defaults.retryable()).isFalse();
        assertThat(defaults.diagnosticReference()).isEmpty();

        AssistantStreamEvent.Error blank = new AssistantStreamEvent.Error(
            "   ", AssistantErrorCode.TIMEOUT, false, " ref ");
        assertThat(blank.message()).isEqualTo("Assistant operation failed.");
        assertThat(blank.retryable()).isTrue();
        assertThat(blank.diagnosticReference()).isEqualTo("ref");

        AssistantStreamEvent.Error supplied = new AssistantStreamEvent.Error(
            " failed ", AssistantErrorCode.AUTHORIZATION, true, "diagnostic");
        assertThat(supplied.message()).isEqualTo("failed");
        assertThat(supplied.retryable()).isFalse();
    }

    private Map<String, Object> mutableDetails() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("items", new ArrayList<>(List.of("one")));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("nestedMap", nested);
        details.put("scalar", 7);
        return details;
    }
}
