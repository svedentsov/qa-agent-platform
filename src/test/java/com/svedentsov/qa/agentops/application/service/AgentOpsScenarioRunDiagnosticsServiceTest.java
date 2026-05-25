package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOpsScenarioRunDiagnosticsServiceTest {

    @Test
    void shouldFailQualityGateWhenRuntimeDataIsMissing() {
        UUID runId = UUID.randomUUID();
        AgentOpsEvaluationRunRepository runRepository = mock(AgentOpsEvaluationRunRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsEvaluationRunStepRepository stepRepository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsEvaluationRunScenarioRepository scenarioRepository = mock(AgentOpsEvaluationRunScenarioRepository.class);
        AgentOpsScorecardRepository scorecardRepository = mock(AgentOpsScorecardRepository.class);
        AgentOpsEvidenceLinkRepository evidenceLinkRepository = mock(AgentOpsEvidenceLinkRepository.class);
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper());
        AgentOpsScenarioPipelineMappingService mappingService = new AgentOpsScenarioPipelineMappingService();
        AgentOpsScenarioPipelineService pipelineService = new AgentOpsScenarioPipelineService(
                stepRepository,
                traceEventRepository,
                mappingService,
                jsonService
        );
        AgentOpsScenarioRunDiagnosticsService service = new AgentOpsScenarioRunDiagnosticsService(
                runRepository,
                traceEventRepository,
                stepRepository,
                scenarioRepository,
                scorecardRepository,
                evidenceLinkRepository,
                pipelineService,
                mappingService
        );

        when(runRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder()
                .id(runId)
                .status("completed")
                .startedAt(OffsetDateTime.parse("2026-05-21T10:00:00Z"))
                .build()));
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.empty());
        when(stepRepository.findByRunIdOrderByStepOrderAsc(runId)).thenReturn(Flux.empty());
        when(scenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.empty());
        when(evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.diagnoseRun(runId))
                .assertNext(diagnostics -> {
                    assertThat(diagnostics.qualityGate().status()).isEqualTo("FAILED");
                    assertThat(diagnostics.qualityGate().missingEventTypes()).contains("user_input", "agent_start", "response_validation", "scorecard_calculated");
                    assertThat(diagnostics.completeness().traceEventCount()).isZero();
                    assertThat(diagnostics.issues()).extracting("code")
                            .contains("TRACE_EVENTS_MISSING", "PIPELINE_STEPS_MISSING", "RUN_SCENARIO_MISSING", "SCORECARD_MISSING");
                })
                .verifyComplete();
    }

    @Test
    void shouldWarnForUnknownRuntimeEventTypes() {
        UUID runId = UUID.randomUUID();
        AgentOpsEvaluationRunRepository runRepository = mock(AgentOpsEvaluationRunRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsEvaluationRunStepRepository stepRepository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsEvaluationRunScenarioRepository scenarioRepository = mock(AgentOpsEvaluationRunScenarioRepository.class);
        AgentOpsScorecardRepository scorecardRepository = mock(AgentOpsScorecardRepository.class);
        AgentOpsEvidenceLinkRepository evidenceLinkRepository = mock(AgentOpsEvidenceLinkRepository.class);
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper());
        AgentOpsScenarioPipelineMappingService mappingService = new AgentOpsScenarioPipelineMappingService();
        AgentOpsScenarioPipelineService pipelineService = new AgentOpsScenarioPipelineService(
                stepRepository,
                traceEventRepository,
                mappingService,
                jsonService
        );
        AgentOpsScenarioRunDiagnosticsService service = new AgentOpsScenarioRunDiagnosticsService(
                runRepository,
                traceEventRepository,
                stepRepository,
                scenarioRepository,
                scorecardRepository,
                evidenceLinkRepository,
                pipelineService,
                mappingService
        );

        when(runRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder().id(runId).status("completed").build()));
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.just(
                AgentOpsRunTraceEvent.builder().runId(runId).eventType("custom_runtime_probe").status("success").build()
        ));
        when(stepRepository.findByRunIdOrderByStepOrderAsc(runId)).thenReturn(Flux.empty());
        when(scenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.empty());
        when(evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.diagnoseRun(runId))
                .assertNext(diagnostics -> {
                    assertThat(diagnostics.completeness().unknownEventCount()).isEqualTo(1);
                    assertThat(diagnostics.issues()).extracting("code").contains("UNKNOWN_EVENT_TYPE");
                })
                .verifyComplete();
    }
}
