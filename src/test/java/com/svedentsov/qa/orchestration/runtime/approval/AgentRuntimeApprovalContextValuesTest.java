package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalContextValuesTest {

    @Test
    void keepsStringAndFallbackContracts() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                " knowledge-ci-cd-pipeline ",
                Map.of(),
                "approval"
        );

        assertThat(AgentRuntimeApprovalContextValues.target(decision))
                .isEqualTo("knowledge-ci-cd-pipeline");
        assertThat(AgentRuntimeApprovalContextValues.target(null)).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.stringValue(null)).isNull();
        assertThat(AgentRuntimeApprovalContextValues.stringValueOrEmpty(null)).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.stringValueOrEmpty(" value ")).isEqualTo(" value ");
        assertThat(AgentRuntimeApprovalContextValues.stringValue(42)).isEqualTo("42");
        assertThat(AgentRuntimeApprovalContextValues.firstNonBlank(" ", null, " value "))
                .isEqualTo("value");
        assertThat(AgentRuntimeApprovalContextValues.firstNonBlank(" ", null)).isNull();
        assertThat(AgentRuntimeApprovalContextValues.firstNonBlankOrEmpty(" ", null)).isEmpty();
    }

    @Test
    void normalizesMapKeysAndReturnsImmutableMap() {
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(42, "answer");
        raw.put(null, "ignored");

        Map<String, Object> normalized = AgentRuntimeApprovalContextValues.mapValue(raw);

        assertThat(normalized)
                .containsEntry("42", "answer")
                .doesNotContainKey(null);
        assertThatThrownBy(() -> normalized.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void normalizesNestedMapKeysAndReturnsDeepImmutableSnapshot() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(42, "answer");
        nested.put(null, "ignored");
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put("nested", nested);
        raw.put("items", java.util.List.of(nested));

        Map<String, Object> normalized = AgentRuntimeApprovalContextValues.mapValue(raw);
        nested.put("lateMutation", "ignored");

        Map<String, Object> normalizedNested = (Map<String, Object>) normalized.get("nested");
        assertThat(normalizedNested)
                .containsEntry("42", "answer")
                .doesNotContainKeys("null", "lateMutation");
        assertThatThrownBy(() -> normalizedNested.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        java.util.List<?> items = (java.util.List<?>) normalized.get("items");
        assertThatThrownBy(items::clear)
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
