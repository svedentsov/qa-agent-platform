package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentMetricsScenarioCoverageServiceTest {

    private static final Instant START = Instant.parse("2026-04-15T00:00:00Z");
    private static final Instant END = Instant.parse("2026-04-22T00:00:00Z");

    @Mock
    private AgentOpsEvaluationRunRepository runRepository;

    @Mock
    private AgentOpsEvaluationRunScenarioRepository runScenarioRepository;

    @Mock
    private AgentOpsPackageScenarioRepository packageScenarioRepository;

    private AgentMetricsScenarioCoverageService service;

    @BeforeEach
    void setUp() {
        service = new AgentMetricsScenarioCoverageService(runRepository, runScenarioRepository, packageScenarioRepository);
    }

    @Test
    void shouldCalculateCoverageByLevelAndAgentFromEvaluationRuns() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID scenarioOne = UUID.randomUUID();
        UUID scenarioTwo = UUID.randomUUID();

        when(runRepository.findForCoverage(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(AgentOpsEvaluationRun.builder()
                        .id(runId)
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .packageId(packageId)
                        .agentName("support-agent")
                        .agentLevel("L3")
                        .build()));
        when(packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId))
                .thenReturn(Flux.just(
                        AgentOpsPackageScenario.builder().id(scenarioOne).packageId(packageId).active(true).build(),
                        AgentOpsPackageScenario.builder().id(scenarioTwo).packageId(packageId).active(true).build()
                ));
        when(runScenarioRepository.findByRunId(runId))
                .thenReturn(Flux.just(AgentOpsEvaluationRunScenario.builder()
                        .runId(runId)
                        .scenarioId(scenarioOne)
                        .build()));

        StepVerifier.create(service.calculate(projectId, modelVersionId, START, END))
                .assertNext(snapshot -> {
                    assertTrue(snapshot.hasCoverageData());
                    assertEquals(0, snapshot.overallCoverage().compareTo(BigDecimal.valueOf(50)));
                    assertEquals(0, snapshot.coverageByLevel().get("L3").compareTo(BigDecimal.valueOf(50)));
                    assertEquals(0, snapshot.coverageByAgent().get("support-agent").compareTo(BigDecimal.valueOf(50)));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnEmptySnapshotWhenRunsAreMissing() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runRepository.findForCoverage(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.calculate(projectId, modelVersionId, START, END))
                .assertNext(snapshot -> {
                    assertFalse(snapshot.hasCoverageData());
                    assertEquals(null, snapshot.overallCoverage());
                })
                .verifyComplete();
    }

    private OffsetDateTime offset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}

