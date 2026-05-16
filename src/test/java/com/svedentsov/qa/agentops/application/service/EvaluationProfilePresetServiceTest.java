package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfilePreset;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfilePresetRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EvaluationProfilePresetServiceTest {

    private final EvaluationProfilePresetService service = new EvaluationProfilePresetService(
            mock(AgentOpsEvaluationProfilePresetRepository.class),
            new AgentOpsJsonService(new ObjectMapper())
    );

    @Test
    void shouldRemoveHiddenBudgetLimitFromPresetPolicySettings() {
        AgentOpsEvaluationProfilePreset preset = AgentOpsEvaluationProfilePreset.builder()
                .defaultPolicySettings(Json.of("""
                        {
                          "tracingMode": "full",
                          "costMode": "optimized",
                          "maxCostPerRunUsd": 0.05,
                          "approvalLogic": "weighted"
                        }
                        """))
                .build();

        Map<String, Object> settings = service.policySettings(preset);

        assertThat(settings)
                .containsEntry("tracingMode", "full")
                .containsEntry("costMode", "optimized")
                .containsEntry("approvalLogic", "weighted")
                .doesNotContainKey("maxCostPerRunUsd");
    }
}
