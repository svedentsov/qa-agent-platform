package com.svedentsov.qa.orchestration.runtime.planning;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimePlannerDecisionArgumentsTest {

    @Test
    void dropsNullKeysAndValuesWhilePreservingOrder() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("answer", "готово");
        raw.put(null, "ignored-key");
        raw.put("empty", null);
        raw.put("query", "проверь");

        AgentRuntimePlannerDecisionArguments arguments =
                new AgentRuntimePlannerDecisionArguments(raw);

        assertThat(arguments.values().keySet()).containsExactly("answer", "query");
        assertThat(arguments.values())
                .containsEntry("answer", "готово")
                .containsEntry("query", "проверь")
                .doesNotContainKey("empty");
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsValuesDeeplyAndExposesImmutableValues() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "before");
        metadata.put("steps", new ArrayList<>(List.of("planned")));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("answer", "готово");
        raw.put("metadata", metadata);

        AgentRuntimePlannerDecisionArguments arguments =
                new AgentRuntimePlannerDecisionArguments(raw);

        metadata.put("status", "after");
        ((List<String>) metadata.get("steps")).add("mutated");
        raw.put("late", "mutation");

        Map<String, Object> copiedMetadata = (Map<String, Object>) arguments.values().get("metadata");
        List<String> copiedSteps = (List<String>) copiedMetadata.get("steps");

        assertThat(arguments.values())
                .containsEntry("answer", "готово")
                .doesNotContainKey("late");
        assertThat(copiedMetadata).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("planned");
        assertThatThrownBy(() -> arguments.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedMetadata.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void readsAnswerBeforeResponseForFinalAnswerCandidate() {
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "answer", "основной ответ",
                "response", "fallback"
        ));

        assertThat(arguments.finalAnswerCandidate()).isEqualTo("основной ответ");
    }

    @Test
    void fallsBackToResponseForFinalAnswerCandidate() {
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "response", "ответ из response"
        ));

        assertThat(arguments.finalAnswerCandidate()).isEqualTo("ответ из response");
    }

    @Test
    void fallsBackToTextForFinalAnswerCandidate() {
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "text", "answer from text"
        ));

        assertThat(arguments.finalAnswerCandidate()).isEqualTo("answer from text");
    }

    @Test
    void fallsBackToSolutionForFinalAnswerCandidate() {
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "solution", "answer from solution"
        ));

        assertThat(arguments.finalAnswerCandidate()).isEqualTo("answer from solution");
    }

    @Test
    void normalizesStringValuesForAliasKeys() {
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "skillId", " api-e2e ",
                "blank", " "
        ));

        assertThat(arguments.stringValue("skillId")).isEqualTo("api-e2e");
        assertThat(arguments.stringValue("blank")).isNull();
        assertThat(arguments.stringValue("missing")).isNull();
        assertThat(arguments.stringValue(null)).isNull();
    }

    @Test
    void parsesOrderedUsedEvidenceIdsAndRejectsInvalidValues() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        AgentRuntimePlannerDecisionArguments arguments = new AgentRuntimePlannerDecisionArguments(Map.of(
                "usedEvidenceIds", List.of(first.toString(), second.toString())
        ));

        assertThat(arguments.finalAnswerUsedEvidenceIds()).containsExactly(first, second);

        AgentRuntimePlannerDecisionArguments invalid = new AgentRuntimePlannerDecisionArguments(Map.of(
                "usedEvidenceIds", List.of("not-a-uuid")
        ));
        assertThatThrownBy(invalid::finalAnswerUsedEvidenceIds)
                .isInstanceOf(IllegalArgumentException.class);
    }
}

