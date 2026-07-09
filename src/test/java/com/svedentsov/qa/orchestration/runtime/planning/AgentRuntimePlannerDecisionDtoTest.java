package com.svedentsov.qa.orchestration.runtime.planning;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimePlannerDecisionDtoTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsArgumentsDeeplyBeforePlannerMapping() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        metadata.put("steps", new ArrayList<>(List.of("parsed")));
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("answer", "Готово.");
        arguments.put("metadata", metadata);
        arguments.put("nullable", null);

        AgentRuntimePlannerDecisionDto dto = new AgentRuntimePlannerDecisionDto(
                "FINAL_ANSWER",
                null,
                arguments,
                "Проверка снимка аргументов."
        );

        metadata.put("status", "after");
        ((List<String>) metadata.get("steps")).add("mutated");
        arguments.put("late", "mutation");

        Map<String, Object> copiedMetadata = (Map<String, Object>) dto.arguments().get("metadata");
        List<String> copiedSteps = (List<String>) copiedMetadata.get("steps");

        assertThat(dto.arguments())
                .containsEntry("answer", "Готово.")
                .containsEntry("nullable", null)
                .doesNotContainKey("late");
        assertThat(copiedMetadata).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("parsed");
        assertThatThrownBy(() -> dto.arguments().put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedMetadata.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void normalizesNullArgumentsToEmptyImmutableMap() {
        AgentRuntimePlannerDecisionDto dto = new AgentRuntimePlannerDecisionDto(
                "CAPABILITY_SEARCH",
                null,
                null,
                null
        );

        assertThat(dto.arguments()).isEmpty();
        assertThatThrownBy(() -> dto.arguments().put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

