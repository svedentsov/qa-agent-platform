package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentCapabilityContractRequirementsTest {

    @Test
    void normalizesListRequiredFieldsWithoutLosingOrder() {
        AgentCapabilityContractRequirements requirements = AgentCapabilityContractRequirements.from(capability(
                Map.of("contract", Map.of("requiredFields", List.of(" bugText ", "projectId", "bugText", " ")))
        ));

        assertThat(requirements.isEmpty()).isFalse();
        assertThat(requirements.requiredFields()).containsExactly("bugText", "projectId");
    }

    @Test
    void ignoresNullRequiredFieldsAndKeepsLegacyStringificationForNonStringValues() {
        List<Object> fields = new ArrayList<>();
        fields.add(null);
        fields.add(" ");
        fields.add(42);
        fields.add(new KeyAlias("projectId"));
        fields.add("42");
        AgentCapabilityContractRequirements requirements = AgentCapabilityContractRequirements.from(capability(
                Map.of("contract", Map.of("requiredFields", fields))
        ));

        assertThat(requirements.requiredFields()).containsExactly("42", "projectId");
    }

    @Test
    void normalizesCommaSeparatedRequiredFields() {
        AgentCapabilityContractRequirements requirements = AgentCapabilityContractRequirements.from(capability(
                Map.of("contract", Map.of("requiredFields", " bugText, projectId, bugText, "))
        ));

        assertThat(requirements.requiredFields()).containsExactly("bugText", "projectId");
    }

    @Test
    void typedMetadataBoundaryCopiesNestedRequiredFields() {
        List<String> fields = new ArrayList<>(List.of(" bugText ", "projectId"));
        Map<Object, Object> contract = new LinkedHashMap<>();
        contract.put(new KeyAlias(AgentCapabilityContractMetadata.REQUIRED_FIELDS), fields);

        AgentCapabilityContractMetadata metadata = AgentCapabilityContractMetadata.from(capability(
                Map.of(AgentCapabilityContractMetadata.CONTRACT, contract)
        ));
        fields.add("mutatedAfterRead");

        assertThat(metadata.requiredFields()).containsExactly("bugText", "projectId");
    }

    @Test
    void returnsEmptyRequirementsWhenContractIsMissingOrMalformed() {
        assertThat(AgentCapabilityContractRequirements.from(null).isEmpty()).isTrue();
        assertThat(AgentCapabilityContractRequirements.from(capability(Map.of())).isEmpty()).isTrue();
        assertThat(AgentCapabilityContractRequirements.from(capability(Map.of("contract", "bad"))).isEmpty()).isTrue();
        assertThat(AgentCapabilityContractRequirements.from(capability(
                Map.of("contract", Map.of("requiredFields", 42))
        )).isEmpty()).isTrue();
    }

    @Test
    void detectsMissingFieldsUsingRuntimeInputValueSemantics() {
        AgentCapabilityContractRequirements requirements = new AgentCapabilityContractRequirements(List.of(
                "blankText",
                "emptyList",
                "emptyMap",
                "count",
                "description"
        ));
        AgentRuntimeCapabilityContractInputs inputs = AgentRuntimeCapabilityContractInputs.from(
                AgentRuntimeDecision.callAgent("bug-agent", Map.of(
                        "blankText", "   ",
                        "emptyList", List.of(),
                        "emptyMap", Map.of(),
                        "count", 0,
                        "description", "есть описание"
                ), "contract"),
                new AgentRuntimeState(
                        null,
                        new AgentContext(UUID.randomUUID(), "trace-contract", Map.of()),
                        null,
                        List.of(),
                        0
                )
        );

        assertThat(requirements.missingFields(inputs)).containsExactly("blankText", "emptyList", "emptyMap");
    }

    private AgentCapability capability(Map<String, Object> metadata) {
        return new AgentCapability(
                "bug-agent",
                AgentCapabilityType.TOOL_AGENT,
                "Проверяет дефект",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                metadata,
                List.of("bugs")
        );
    }

    private record KeyAlias(String key) {

        @Override
        public String toString() {
            return key;
        }
    }
}
