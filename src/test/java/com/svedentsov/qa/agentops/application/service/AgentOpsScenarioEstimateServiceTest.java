package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderEstimateResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOpsScenarioEstimateServiceTest {

    private final AgentOpsScenarioEstimateService service = new AgentOpsScenarioEstimateService();

    @Test
    void shouldCalculateTokensCostTimeAndRisksForLargeRun() {
        ScenarioBuilderDraftRequest request = ScenarioBuilderDraftRequest.builder()
                .modelId("GPT-4o")
                .qualityThreshold(BigDecimal.valueOf(90))
                .saveArtifacts(true)
                .compareWithBaseline(true)
                .testDataConfig(Map.of("exampleCount", "1250"))
                .loadRunConfig(Map.of("parallelism", 10))
                .build();

        ScenarioBuilderEstimateResponse estimate = service.estimate(
                request,
                100,
                new AgentOpsScenarioEstimateService.ModelPricing(new BigDecimal("2.50"), new BigDecimal("10.00")),
                new AgentOpsScenarioEstimateService.TokenEstimate(960, 320)
        );

        assertThat(estimate.inputTokens()).isEqualTo(1_200_000);
        assertThat(estimate.outputTokens()).isEqualTo(400_000);
        assertThat(estimate.inputTokensCostUsd()).isEqualByComparingTo("3.0000");
        assertThat(estimate.outputTokensCostUsd()).isEqualByComparingTo("4.0000");
        assertThat(estimate.artifactStorageMb()).isEqualByComparingTo("6.1");
        assertThat(estimate.estimatedCostUsd()).isEqualByComparingTo("7.00");
        assertThat(estimate.totalDurationMinutes()).isZero();
        assertThat(estimate.risks())
                .extracting(ScenarioBuilderEstimateResponse.RiskDto::code)
                .containsExactly("dataset-cost", "confidence-boundary", "knowledge-source", "baseline-missing");
    }

    @Test
    void shouldRespectDisabledArtifactStorageAndStringFallbacks() {
        ScenarioBuilderDraftRequest request = ScenarioBuilderDraftRequest.builder()
                .modelId("gpt-4o-mini")
                .saveArtifacts(false)
                .testDataConfig(Map.of("exampleCount", 100))
                .loadRunConfig(Map.of("parallelism", "5"))
                .build();

        ScenarioBuilderEstimateResponse estimate = service.estimate(
                request,
                500,
                new AgentOpsScenarioEstimateService.ModelPricing(new BigDecimal("0.15"), new BigDecimal("0.60")),
                new AgentOpsScenarioEstimateService.TokenEstimate(960, 320)
        );

        assertThat(estimate.inputTokens()).isEqualTo(96_000);
        assertThat(estimate.outputTokens()).isEqualTo(32_000);
        assertThat(estimate.artifactStorageMb()).isZero();
        assertThat(estimate.artifactStorageCostUsd()).isZero();
        assertThat(estimate.estimatedCostUsd()).isEqualByComparingTo("0.03");
        assertThat(estimate.agentExecutionMinutes()).isZero();
    }
}
