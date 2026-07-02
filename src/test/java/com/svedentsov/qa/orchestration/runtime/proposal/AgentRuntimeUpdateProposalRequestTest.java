package com.svedentsov.qa.orchestration.runtime.proposal;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeUpdateProposalRequestTest {

    @Test
    void snapshotsNestedPayloadAndDetails() {
        Map<String, Object> nestedPayload = new LinkedHashMap<>();
        nestedPayload.put("status", "initial-payload");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nestedPayload", nestedPayload);
        Map<String, Object> nestedDetails = new LinkedHashMap<>();
        nestedDetails.put("status", "initial-details");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("nestedDetails", nestedDetails);

        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.MEMORY_UPDATE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "runtime-planner",
                "memory:user-preference",
                "  Обновить память  ",
                "rationale",
                payload,
                details,
                null
        );
        nestedPayload.put("status", "mutated-payload");
        nestedDetails.put("status", "mutated-details");

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedPayload = (Map<String, Object>) request.payload().get("nestedPayload");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDetails = (Map<String, Object>) request.details().get("nestedDetails");
        assertThat(exportedPayload).containsEntry("status", "initial-payload");
        assertThat(exportedDetails).containsEntry("status", "initial-details");
        assertThatThrownBy(() -> request.payload().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedPayload.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> request.details().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void validatesRequiredTypeAndSummaryAtRequestBoundary() {
        AgentRuntimeUpdateProposalRequest missingType = new AgentRuntimeUpdateProposalRequest(
                null,
                null,
                null,
                null,
                null,
                "summary",
                null,
                Map.of(),
                Map.of(),
                null
        );
        AgentRuntimeUpdateProposalRequest blankSummary = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                null,
                null,
                null,
                null,
                " ",
                null,
                Map.of(),
                Map.of(),
                null
        );

        assertThatThrownBy(missingType::validated)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Нужно указать тип предложения");
        assertThatThrownBy(blankSummary::validated)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Нужно указать сводку предложения");
    }

    @Test
    void validatedRequestTrimsRequiredSummaryWithoutChangingMaps() {
        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                null,
                null,
                null,
                null,
                "  Обновить навык  ",
                null,
                Map.of("summary", "payload summary"),
                Map.of("source", "test"),
                null
        );

        AgentRuntimeUpdateProposalRequest validated = request.validated();

        assertThat(validated.summary()).isEqualTo("Обновить навык");
        assertThat(validated.payload()).containsEntry("summary", "payload summary");
        assertThat(validated.details()).containsEntry("source", "test");
    }
}
