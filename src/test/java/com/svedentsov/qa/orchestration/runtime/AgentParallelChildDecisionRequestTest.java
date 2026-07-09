package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentParallelChildDecisionRequestTest {

    @Test
    void buildsChildDecisionWithIndexedSubtaskAndParallelMetadata() {
        AgentRuntimeDecision parentDecision = AgentRuntimeDecision.delegateTask(
                "parent-agent",
                Map.of(
                        "targets", List.of("alpha", "beta"),
                        "subtasks", List.of("First checklist", "Second checklist"),
                        "inputRefs", List.of("doc-1")
                ),
                "parallel fanout"
        );

        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                .from(parentDecision, new AgentDelegationTextSanitizer(), "beta", 1, 2)
                .toDecision();

        assertThat(childDecision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
        assertThat(childDecision.target()).isEqualTo("beta");
        assertThat(childDecision.rationale()).isEqualTo("parallel fanout");
        assertThat(childDecision.arguments())
                .containsEntry("parallel", true)
                .containsEntry("parallelChildIndex", 1)
                .containsEntry("parallelTargetCount", 2)
                .containsEntry("parallelTarget", "beta")
                .containsEntry("subtask", "Second checklist")
                .containsEntry("inputRefs", List.of("doc-1"));
    }

    @Test
    void prefersSubtaskByTargetOverSubtaskByIndex() {
        AgentRuntimeDecision parentDecision = AgentRuntimeDecision.delegateTask(
                "parent-agent",
                Map.of("subtasks", Map.of(
                        "beta", "Target-specific checklist",
                        "1", "Index-specific checklist"
                )),
                "parallel fanout"
        );

        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                .from(parentDecision, new AgentDelegationTextSanitizer(), "beta", 1, 2)
                .toDecision();

        assertThat(childDecision.arguments()).containsEntry("subtask", "Target-specific checklist");
    }

    @Test
    void fallsBackToSanitizedParentSubtaskWhenChildSubtasksAreAbsent() {
        AgentRuntimeDecision parentDecision = AgentRuntimeDecision.delegateTask(
                "parent-agent",
                Map.of("subtask", "use parallel delegation targets: alpha, beta; compare child results for COMPLEX_E2E_PARALLEL_FIX."),
                "parallel fanout"
        );

        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                .from(parentDecision, new AgentDelegationTextSanitizer(), "beta", 1, 2)
                .toDecision();

        assertThat(childDecision.arguments().get("subtask").toString())
                .contains("compare child results for COMPLEX_E2E_PARALLEL_FIX")
                .doesNotContain("use parallel delegation")
                .doesNotContain("targets:");
    }

    @Test
    void preservesNullableParentArgumentsThroughSnapshot() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("targets", List.of("alpha", "beta"));
        arguments.put("legacyNullableField", null);
        AgentRuntimeDecision parentDecision = AgentRuntimeDecision.delegateTask(
                "parent-agent",
                arguments,
                "parallel fanout"
        );

        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                .from(parentDecision, new AgentDelegationTextSanitizer(), "alpha", 0, 2)
                .toDecision();

        assertThat(childDecision.arguments())
                .containsKey("legacyNullableField")
                .containsEntry("parallel", true)
                .containsEntry("parallelChildIndex", 0);
        assertThat(childDecision.arguments().get("legacyNullableField")).isNull();
    }

    @Test
    void usesRussianFallbackRationaleWhenParentDecisionIsMissing() {
        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                .from(null, new AgentDelegationTextSanitizer(), "alpha", 0, 1)
                .toDecision();

        assertThat(childDecision.rationale()).isEqualTo("Параллельная делегированная подзадача");
    }
}
