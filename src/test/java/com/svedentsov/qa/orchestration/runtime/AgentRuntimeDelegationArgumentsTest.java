package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDelegationArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDelegationArgumentsTest {

    @Test
    @SuppressWarnings("unchecked")
    void normalizesDelegationInputRefsAndText() {
        List<Object> refs = List.of("logs", "trace");
        AgentRuntimeDelegationArguments arguments = AgentRuntimeDelegationArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", Map.of(
                        "subtask", "  inspect delegated context  ",
                        "inputRefs", refs
                ), "delegate")
        );

        assertThat(arguments.inputRefs()).isEqualTo(refs);
        assertThat(arguments.inputRefsPayload()).isEqualTo(refs);
        assertThatThrownBy(() -> ((List<Object>) arguments.inputRefs()).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) arguments.inputRefsPayload()).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(arguments.subtaskTaskOrQuery("request query", "default subtask"))
                .isEqualTo("inspect delegated context");
    }

    @Test
    void detectsParallelFlagAliases() {
        assertThat(AgentRuntimeDelegationArguments.from(AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("parallelDelegation", "true"),
                "parallel"
        )).parallelRequested()).isTrue();
        assertThat(AgentRuntimeDelegationArguments.from(AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("fanOut", true),
                "fan out"
        )).parallelRequested()).isTrue();
    }

    @Test
    void detectsBackgroundFlagAliases() {
        assertThat(AgentRuntimeDelegationArguments.from(AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("async", "true"),
                "background"
        )).backgroundRequested()).isTrue();
        assertThat(AgentRuntimeDelegationArguments.from(AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("resultReentry", true),
                "late result"
        )).backgroundRequested()).isTrue();
    }

    @Test
    void ignoresMissingAndNonBooleanValues() {
        AgentRuntimeDelegationArguments arguments = AgentRuntimeDelegationArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", Map.of(
                        "inputRefs", "not-a-list",
                        "parallel", "no",
                        "background", "no"
                ), "delegate")
        );

        assertThat(arguments.inputRefs()).isEmpty();
        assertThat(arguments.inputRefsPayload()).isEqualTo("not-a-list");
        assertThat(arguments.parallelRequested()).isFalse();
        assertThat(arguments.backgroundRequested()).isFalse();
        assertThat(arguments.queryOrSubtask("request query")).isEqualTo("request query");
    }

    @Test
    void preservesMissingAndNullInputRefsPayloadSemantics() {
        AgentRuntimeDelegationArguments missing = AgentRuntimeDelegationArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", Map.of(), "delegate")
        );
        Map<String, Object> withNull = new LinkedHashMap<>();
        withNull.put("inputRefs", null);
        AgentRuntimeDelegationArguments nullValue = AgentRuntimeDelegationArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", withNull, "delegate")
        );

        assertThat(missing.inputRefs()).isEmpty();
        assertThat(missing.inputRefsPayload()).isEqualTo(List.of());
        assertThat(nullValue.inputRefs()).isEmpty();
        assertThat(nullValue.inputRefsPayload()).isNull();
    }
}
