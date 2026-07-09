package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionArgumentsSnapshotTest {

    @Test
    void preservesNullableValuesAndExportsSortedKeys() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("zeta", "last");
        raw.put("optionalField", null);
        raw.put("alpha", 42);
        raw.put("flag", "true");
        raw.put("refs", List.of("memory:1", "artifact:2"));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("root-cause-analyzer", raw, "nullable json");

        AgentRuntimeDecisionArgumentsSnapshot snapshot = AgentRuntimeDecisionArgumentsSnapshot.from(decision);

        assertThat(snapshot.values())
                .containsEntry("optionalField", null)
                .containsEntry("alpha", 42);
        assertThat(snapshot.keys()).containsExactly("alpha", "flag", "optionalField", "refs", "zeta");
        assertThat(snapshot.value("alpha")).isEqualTo(42);
        assertThat(snapshot.contains("optionalField")).isTrue();
        assertThat(snapshot.stringValue("alpha")).isEqualTo("42");
        assertThat(snapshot.booleanValue("flag")).isTrue();
        assertThat(snapshot.listValue("refs")).isEqualTo(List.of("memory:1", "artifact:2"));
        assertThat(snapshot.integerValue("alpha", 0)).isEqualTo(42);
        assertThat(snapshot.doubleValue("alpha", 0.0)).isEqualTo(42.0);
        assertThatThrownBy(() -> snapshot.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedArgumentsAndExportsDeepImmutableValues() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("details", nested);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("root-cause-analyzer", raw, "nested payload");

        AgentRuntimeDecisionArgumentsSnapshot snapshot = AgentRuntimeDecisionArgumentsSnapshot.from(decision);

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) snapshot.values().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void returnsEmptySnapshotForMissingDecision() {
        AgentRuntimeDecisionArgumentsSnapshot snapshot = AgentRuntimeDecisionArgumentsSnapshot.from(null);

        assertThat(snapshot.isEmpty()).isTrue();
        assertThat(snapshot.values()).isEmpty();
        assertThat(snapshot.keys()).isEqualTo(List.of());
        assertThat(snapshot.value("missing")).isNull();
        assertThat(snapshot.stringValue("missing")).isNull();
        assertThat(snapshot.contains("missing")).isFalse();
        assertThat(snapshot.listValue("missing")).isEmpty();
        assertThat(snapshot.booleanValue("missing")).isFalse();
        assertThat(snapshot.integerValue("missing", 7)).isEqualTo(7);
        assertThat(snapshot.doubleValue("missing", 0.7)).isEqualTo(0.7);
    }

    @Test
    void parsesTypedValuesAndFallbacks() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("limit", "12");
        raw.put("badLimit", "many");
        raw.put("threshold", "0.78");
        raw.put("blank", " ");
        raw.put("query", "  найти сценарии  ");
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("root-cause-analyzer", raw, "typed values");

        AgentRuntimeDecisionArgumentsSnapshot snapshot = AgentRuntimeDecisionArgumentsSnapshot.from(decision);

        assertThat(snapshot.boundedIntegerValue("limit", 5, 1, 10)).isEqualTo(10);
        assertThat(snapshot.boundedIntegerValue("badLimit", 5, 1, 10)).isEqualTo(5);
        assertThat(snapshot.doubleValue("threshold", 0.0)).isEqualTo(0.78);
        assertThat(snapshot.firstTextByKeys("blank", "query")).isEqualTo("найти сценарии");
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(" ", null, 42)).isEqualTo("42");
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(" ", null)).isEmpty();
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(null)).isNull();
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(42)).isEqualTo("42");
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(" value ")).isEqualTo(" value ");
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf("true")).isTrue();
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(" true ")).isFalse();
        assertThat(AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(null)).isFalse();
    }
}
