package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentCapabilityContractValidationDetailsTest {

    @Test
    void toMapKeepsExternalValidationDetailsContract() {
        AgentCapability capability = new AgentCapability(
                "bug-report-summarizer",
                AgentCapabilityType.TOOL_AGENT,
                "Summarizes bug text",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of(),
                List.of("bugs")
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "bug-report-summarizer",
                Map.of("query", "Summarize bug"),
                "explicit"
        );

        Map<String, Object> details = AgentCapabilityContractValidationDetails.from(
                decision,
                capability,
                List.of("bugText", "projectId"),
                List.of("bugText")
        ).toMap();

        assertThat(details)
                .containsEntry("controlledObservation", true)
                .containsEntry("contractValidation", "missing_required_fields")
                .containsEntry("decisionType", "CALL_AGENT")
                .containsEntry("target", "bug-report-summarizer")
                .containsEntry("capabilityType", "TOOL_AGENT")
                .containsEntry("requiredFields", List.of("bugText", "projectId"))
                .containsEntry("missingRequiredFields", List.of("bugText"))
                .containsEntry("rawPayloadIncluded", false);
        assertImmutable(details);
    }

    @Test
    void redactsContractValidationDetailsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_CONTRACT_VALIDATION_20260630";
        AgentCapability capability = new AgentCapability(
                "bug-report-summarizer token=" + secret,
                AgentCapabilityType.TOOL_AGENT,
                "Summarizes bug text",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of(),
                List.of("bugs")
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "bug-report-summarizer",
                Map.of("query", "Summarize bug"),
                "CALL_AGENT token=" + secret
        );

        Map<String, Object> details = AgentCapabilityContractValidationDetails.from(
                decision,
                capability,
                List.of("bugText token=" + secret),
                List.of("bugText token=" + secret)
        ).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("controlledObservation", true)
                .containsEntry("rawPayloadIncluded", false);
        assertImmutable(details);
    }

    @SuppressWarnings("unchecked")
    private static void assertImmutable(Map<String, Object> details) {
        List<String> requiredFields = (List<String>) details.get("requiredFields");

        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> requiredFields.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
