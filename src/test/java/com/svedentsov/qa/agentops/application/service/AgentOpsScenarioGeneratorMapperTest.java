package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOpsScenarioGeneratorMapperTest {

    private final AgentOpsScenarioGeneratorMapper mapper = new AgentOpsScenarioGeneratorMapper(
            new AgentOpsJsonService(new ObjectMapper())
    );

    @Test
    void shouldMarkScenarioWithoutQualityGateAsNotReviewed() {
        AgentOpsGeneratedScenario scenario = AgentOpsGeneratedScenario.builder()
                .title("Проверка ответа поддержки")
                .confidenceScore(new BigDecimal("0.72"))
                .build();

        GeneratedScenarioCardResponse response = mapper.toCard(scenario, List.of());

        assertThat(response.review().qualityStatus()).isEqualTo("not_reviewed");
        assertThat(response.review().qualityScore()).isEqualByComparingTo("0.72");
    }
}
