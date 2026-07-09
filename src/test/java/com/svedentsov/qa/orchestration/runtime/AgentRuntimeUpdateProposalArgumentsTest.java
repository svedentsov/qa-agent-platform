package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeUpdateProposalArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeUpdateProposalArgumentsTest {

    @Test
    void normalizesMemoryProposalAliases() {
        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(
                AgentRuntimeDecision.memoryPropose(Map.of(
                        "scope", " memory:project ",
                        "summary", "  Запомнить стиль отчетов  ",
                        "rationale", "fallback rationale"
                ), " planner rationale ")
        );

        assertThat(arguments.memoryTargetRef()).isEqualTo("memory:project");
        assertThat(arguments.memorySummary()).isEqualTo("Запомнить стиль отчетов");
        assertThat(arguments.rationale()).isEqualTo("planner rationale");
    }

    @Test
    void normalizesSkillTargetAliasesAndKeepsPayloadImmutable() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("skillId", "skill:from-payload");
        raw.put("summary", "Add retry checklist");
        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(
                AgentRuntimeDecision.skillUpdatePropose("skill:target", raw, "skill update")
        );

        assertThat(arguments.skillTargetRef()).isEqualTo("skill:target");
        assertThat(arguments.skillSummary()).isEqualTo("Add retry checklist");
        assertThat(arguments.payload()).containsEntry("skillId", "skill:from-payload");
        assertThatThrownBy(() -> arguments.payload().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedPayloadAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("details", nested);

        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(
                AgentRuntimeDecision.memoryPropose(raw, "nested proposal")
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) arguments.payload().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void usesDefaultsWhenDecisionIsMissing() {
        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(null);

        assertThat(arguments.memoryTargetRef()).isEqualTo("memory:user");
        assertThat(arguments.memorySummary()).isEqualTo("Агентский режим предложил обновление долговременной памяти.");
        assertThat(arguments.skillTargetRef()).isEqualTo("skill:new");
        assertThat(arguments.skillSummary()).isEqualTo("Агентский режим предложил обновление навыка.");
        assertThat(arguments.rationale()).isEmpty();
    }
}
