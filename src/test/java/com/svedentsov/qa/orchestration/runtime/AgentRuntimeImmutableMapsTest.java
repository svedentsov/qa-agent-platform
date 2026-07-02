package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeImmutableMapsTest {

    @Test
    @SuppressWarnings("unchecked")
    void copyNonNullValuesDropsNullKeysAndValuesAndDeepCopiesNestedValues() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "before");
        nested.put("steps", new java.util.ArrayList<>(List.of("planned")));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("first", 1);
        source.put("nested", nested);
        source.put(null, "ignored-key");
        source.put("ignored-value", null);
        source.put("second", 2);

        Map<String, Object> result = AgentRuntimeImmutableMaps.copyNonNullValues(source);
        nested.put("status", "after");
        ((List<String>) nested.get("steps")).add("mutated");

        assertThat(result.keySet()).containsExactly("first", "nested", "second");
        assertThat(result)
                .containsEntry("first", 1)
                .containsEntry("second", 2)
                .doesNotContainKey("ignored-value");
        Map<String, Object> copiedNested = (Map<String, Object>) result.get("nested");
        List<String> copiedSteps = (List<String>) copiedNested.get("steps");
        assertThat(copiedNested).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("planned");
        assertThatThrownBy(() -> result.put("later", 3))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedNested.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void copyNonNullValuesReturnsEmptyImmutableMapForNullSource() {
        Map<String, Object> result = AgentRuntimeImmutableMaps.copyNonNullValues(null);

        assertThat(result).isEmpty();
        assertThatThrownBy(() -> result.put("later", 3))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void copyNestedNonNullValuesDropsRootNullsAndDeepCopiesNestedMapsAndLists() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "before");
        nested.put("optional", null);
        nested.put("steps", new java.util.ArrayList<>(List.of("planned")));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("nested", nested);
        source.put(null, "ignored-key");
        source.put("ignored-value", null);

        Map<String, Object> result = AgentRuntimeImmutableMaps.copyNestedNonNullValues(source);

        nested.put("status", "after");
        ((List<String>) nested.get("steps")).add("mutated");

        assertThat(result)
                .containsOnlyKeys("nested")
                .doesNotContainKeys("ignored-value");
        Map<String, Object> copiedNested = (Map<String, Object>) result.get("nested");
        List<String> copiedSteps = (List<String>) copiedNested.get("steps");
        assertThat(copiedNested)
                .containsEntry("status", "before")
                .containsEntry("optional", null);
        assertThat(copiedSteps).containsExactly("planned");
        assertThatThrownBy(() -> result.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedNested.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void copyStringKeysDropsNullKeysAndDeepCopiesNestedValues() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(42, "nested-answer");
        nested.put(null, "ignored-nested");
        Map<Object, Object> source = new LinkedHashMap<>();
        source.put("event", "agent_child_runtime_result");
        source.put(42, "answer");
        source.put("nested", nested);
        source.put("items", new java.util.ArrayList<>(List.of(nested)));
        source.put(null, "hidden");

        Map<String, Object> result = AgentRuntimeImmutableMaps.copyStringKeys(source);
        nested.put("lateMutation", "ignored");

        assertThat(result)
                .containsEntry("event", "agent_child_runtime_result")
                .containsEntry("42", "answer")
                .doesNotContainKey("null");
        Map<String, Object> nestedResult = (Map<String, Object>) result.get("nested");
        assertThat(nestedResult)
                .containsEntry("42", "nested-answer")
                .doesNotContainKeys("null", "lateMutation");
        assertThatThrownBy(() -> result.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> nestedResult.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        List<?> items = (List<?>) result.get("items");
        assertThatThrownBy(items::clear)
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void copyNestedStringKeysDropsNullKeysAndDeepCopiesNestedMapsAndLists() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(42, "converted-key");
        nested.put(null, "ignored-nested");
        Map<Object, Object> source = new LinkedHashMap<>();
        source.put("nested", nested);
        source.put("items", List.of(nested));
        source.put(null, "ignored-root");

        Map<String, Object> result = AgentRuntimeImmutableMaps.copyNestedStringKeys(source);
        nested.put("lateMutation", "ignored");

        assertThat(result).doesNotContainKey("null");
        Map<String, Object> nestedResult = (Map<String, Object>) result.get("nested");
        assertThat(nestedResult)
                .containsEntry("42", "converted-key")
                .doesNotContainKeys("null", "lateMutation");
        assertThatThrownBy(() -> result.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> nestedResult.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        List<?> items = (List<?>) result.get("items");
        assertThatThrownBy(items::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        Map<String, Object> item = (Map<String, Object>) items.get(0);
        assertThatThrownBy(() -> item.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void copyNestedNullableValuesDeepCopiesJsonLikeMapsAndLists() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put("nestedOptional", null);
        nested.put(42, "converted-key");
        Map<String, Object> source = new LinkedHashMap<>();
        source.put(null, "top-level-null-key");
        source.put("nested", nested);
        source.put("items", List.of(nested));

        Map<String, Object> result = AgentRuntimeImmutableMaps.copyNestedNullableValues(source);

        assertThat(result).containsEntry(null, "top-level-null-key");
        Map<?, ?> nestedResult = (Map<?, ?>) result.get("nested");
        assertThat(nestedResult.get("nestedOptional")).isNull();
        assertThat(nestedResult.get("42")).isEqualTo("converted-key");
        assertThatThrownBy(() -> result.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(nestedResult::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        List<?> items = (List<?>) result.get("items");
        assertThatThrownBy(items::clear)
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
