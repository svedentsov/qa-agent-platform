package com.svedentsov.qa.orchestration.runtime.learning;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentLearningDiagnosticsServiceTest {

    @Mock
    private AgentLearningCandidateRepository candidateRepository;
    @Mock
    private AgentLearningEvaluationRunRepository evaluationRepository;
    @Mock
    private AgentLearningCandidateEventRepository eventRepository;

    private AgentLearningProperties properties;
    private AgentLearningDiagnosticsService service;

    @BeforeEach
    void setUp() {
        properties = new AgentLearningProperties();
        properties.setEnabled(true);
        properties.setCandidatesEnabled(true);
        properties.setCanaryEnabled(false);
        properties.setAutoPromotionEnabled(false);
        service = new AgentLearningDiagnosticsService(candidateRepository, evaluationRepository, eventRepository, properties);
    }

    @Test
    void diagnosticsAggregatesRolloutFlagsCountersKillSwitchesAndAlerts() {
        when(candidateRepository.findAll()).thenReturn(Flux.just(
                candidate(AgentLearningCandidateType.SKILL_PATCH, AgentLearningCandidateStatus.EVALUATED, AgentLearningGateVerdict.PASSED),
                candidate(AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.BLOCKED, AgentLearningGateVerdict.BLOCKED)
        ));
        when(evaluationRepository.findAll()).thenReturn(Flux.just(
                evaluation(AgentLearningGateVerdict.PASSED),
                evaluation(AgentLearningGateVerdict.BLOCKED)
        ));
        when(eventRepository.findAll()).thenReturn(Flux.just(event("candidate_rolled_back")));

        StepVerifier.create(service.diagnostics())
                .assertNext(snapshot -> {
                    assertThat(snapshot.enabled()).isTrue();
                    assertThat(snapshot.rolloutStage()).isEqualTo("MANUAL_PROMOTION");
                    assertThat(snapshot.candidatesByStatus()).containsEntry("EVALUATED", 1L).containsEntry("BLOCKED", 1L);
                    assertThat(snapshot.candidatesByType()).containsEntry("SKILL_PATCH", 1L).containsEntry("MEMORY_ENTRY", 1L);
                    assertThat(snapshot.gateVerdicts()).containsEntry("PASSED", 1L).containsEntry("BLOCKED", 1L);
                    assertThat(snapshot.eventsByType()).containsEntry("CANDIDATE_ROLLED_BACK", 1L);
                    assertThat(snapshot.killSwitches()).contains("app.agent-learning.canary-enabled=false", "app.agent-learning.auto-promotion-enabled=false");
                    assertThat(snapshot.alerts()).extracting(AgentLearningDiagnosticsSnapshot.Alert::code)
                            .contains("blocked_candidates_present", "rollback_events_present");
                })
                .verifyComplete();
    }

    private AgentLearningCandidate candidate(
            AgentLearningCandidateType type,
            AgentLearningCandidateStatus status,
            AgentLearningGateVerdict verdict
    ) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(type.name());
        candidate.setStatus(status.name());
        candidate.setGateVerdict(verdict.name());
        return candidate;
    }

    private AgentLearningEvaluationRun evaluation(AgentLearningGateVerdict verdict) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(UUID.randomUUID());
        run.setGateVerdict(verdict.name());
        return run;
    }

    private AgentLearningCandidateEvent event(String type) {
        AgentLearningCandidateEvent event = new AgentLearningCandidateEvent();
        event.setId(UUID.randomUUID());
        event.setCandidateId(UUID.randomUUID());
        event.setEventType(type);
        return event;
    }
}
