package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.aiagenttesting.application.service.AgentTestbenchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAgentTestingOverviewServiceTest {

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private AgentExecutionHistoryService historyService;

    @Mock
    private AgentTestbenchService testbenchService;

    @InjectMocks
    private AiAgentTestingOverviewService service;

    @Test
    void aggregatesRegistryHistoryAndTestbenchRuns() {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-17T10:00:00Z");
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(new AgentDefinition(
                "test-case-draft-generator",
                "Генерирует черновики тест-кейсов",
                "com.example.Agent",
                AgentLevel.L3,
                AgentCategory.TESTING,
                List.of("tms"),
                null,
                null,
                null,
                null
        )));
        when(historyService.getRecentExecutions(0, 4)).thenReturn(Flux.just(
                historyRun("test-case-draft-generator", AgentExecutionHistory.Status.SUCCESS, now.minusMinutes(2), 1200L),
                historyRun("test-case-draft-generator", AgentExecutionHistory.Status.FAILURE, now.minusMinutes(5), 1800L)
        ));
        when(testbenchService.getRuns(null, null, 4)).thenReturn(Flux.just(testbenchRun(now.minusMinutes(1))));

        StepVerifier.create(service.getOverview(4))
                .assertNext(overview -> {
                    assertThat(overview.agents()).hasSize(1);
                    assertThat(overview.agents().get(0).successRate()).isEqualTo(66.7);
                    assertThat(overview.recentRuns()).hasSize(3);
                    assertThat(overview.recentRuns().get(0).source()).isEqualTo("testbench");
                    assertThat(overview.analytics().totalRuns()).isEqualTo(3);
                    assertThat(overview.analytics().passedRuns()).isEqualTo(2);
                    assertThat(overview.analytics().failedRuns()).isEqualTo(1);
                    assertThat(overview.analytics().testbenchRuns()).isEqualTo(1);
                    assertThat(overview.analytics().successRate()).isEqualTo(66.7);
                    assertThat(overview.successTrend()).hasSize(3);
                })
                .verifyComplete();
    }

    @Test
    void returnsEmptyOverviewWhenRunSourcesAreUnavailable() {
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(historyService.getRecentExecutions(0, 12)).thenReturn(Flux.error(new RuntimeException("история недоступна")));
        when(testbenchService.getRuns(null, null, 12)).thenReturn(Flux.error(new RuntimeException("стенд недоступен")));

        StepVerifier.create(service.getOverview(0))
                .assertNext(overview -> {
                    assertThat(overview.agents()).isEmpty();
                    assertThat(overview.recentRuns()).isEmpty();
                    assertThat(overview.analytics().totalRuns()).isZero();
                    assertThat(overview.successTrend()).isEmpty();
                })
                .verifyComplete();
    }

    private AgentExecutionHistory historyRun(
            String agentName,
            AgentExecutionHistory.Status status,
            OffsetDateTime startedAt,
            long durationMs
    ) {
        return AgentExecutionHistory.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .status(status)
                .summary("Исторический прогон")
                .durationMs(durationMs)
                .startedAt(startedAt)
                .completedAt(startedAt.plusNanos(durationMs * 1_000_000))
                .createdAt(startedAt)
                .build();
    }

    private TestbenchRunDto testbenchRun(OffsetDateTime startedAt) {
        return new TestbenchRunDto(
                UUID.randomUUID(),
                "test-case-draft-generator",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "COMPLETED",
                "PASS",
                100,
                "FINALIZE",
                Map.of(),
                null,
                null,
                Map.of(),
                List.of(),
                Map.of("durationMs", 900),
                List.of(),
                List.of(),
                null,
                startedAt,
                startedAt.plus(Duration.ofMillis(900)),
                null
        );
    }
}
