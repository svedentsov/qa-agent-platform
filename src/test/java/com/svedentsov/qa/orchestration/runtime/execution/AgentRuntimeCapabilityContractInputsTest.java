package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilityContractInputsTest {

    @Test
    void keepsContextValuesAndAddsDecisionArgumentsWithoutOverwrite() {
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-contract", Map.of("bugText", "from context")),
                null,
                List.of(),
                0
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "bug-report-summarizer",
                Map.of("bugText", "from decision", "severity", "critical"),
                "contract"
        );

        AgentRuntimeCapabilityContractInputs inputs = AgentRuntimeCapabilityContractInputs.from(decision, state);

        assertThat(inputs.value("bugText")).isEqualTo("from context");
        assertThat(inputs.value("severity")).isEqualTo("critical");
    }

    @Test
    void appliesTypedCallAgentDefaultsAfterMergingInputs() {
        String query = "построй чек-лист для оплаты";
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "read-only-checklist",
                Map.of("query", query),
                "contract"
        );

        AgentRuntimeCapabilityContractInputs inputs = AgentRuntimeCapabilityContractInputs.from(
                decision,
                new AgentRuntimeState(null, null, null, List.of(), 0)
        );

        assertThat(inputs.value("query")).isEqualTo(query);
        assertThat(inputs.value("question")).isEqualTo(query);
        assertThat(inputs.value("context")).isInstanceOf(Map.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedContextAndDecisionArgumentsBeforeContractValidation() {
        Map<String, Object> contextDetails = new LinkedHashMap<>();
        contextDetails.put("status", "контекст исходный");
        Map<String, Object> contextPayload = new LinkedHashMap<>();
        contextPayload.put("contextDetails", contextDetails);
        Map<String, Object> decisionDetails = new LinkedHashMap<>();
        decisionDetails.put("status", "решение исходное");
        Map<String, Object> decisionArguments = new LinkedHashMap<>();
        decisionArguments.put("decisionDetails", decisionDetails);
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-contract", contextPayload),
                null,
                List.of(),
                0
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "bug-report-summarizer",
                decisionArguments,
                "contract"
        );

        AgentRuntimeCapabilityContractInputs inputs = AgentRuntimeCapabilityContractInputs.from(decision, state);

        contextDetails.put("status", "контекст измененный");
        decisionDetails.put("status", "решение измененное");
        Map<String, Object> exportedContextDetails = (Map<String, Object>) inputs.value("contextDetails");
        Map<String, Object> exportedDecisionDetails = (Map<String, Object>) inputs.value("decisionDetails");
        assertThat(exportedContextDetails).containsEntry("status", "контекст исходный");
        assertThat(exportedDecisionDetails).containsEntry("status", "решение исходное");
        assertThatThrownBy(() -> exportedContextDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDecisionDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
