package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentLearningCandidateServiceTest {

    @Mock
    private AgentLearningCandidateRepository repository;
    @Mock
    private AgentLearningCandidateEventRepository eventRepository;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private AgentLearningCandidateService service;

    @BeforeEach
    void setUp() {
        AgentLearningProperties properties = new AgentLearningProperties();
        properties.setEnabled(true);
        properties.setCandidatesEnabled(true);
        service = new AgentLearningCandidateService(
                repository,
                eventRepository,
                entityTemplate,
                new ObjectMapper(),
                properties,
                AgentLearningMetrics.noop()
        );
    }

    @Test
    void listFiltersCandidatesForReviewQueue() {
        UUID selectedTrajectory = UUID.randomUUID();
        AgentLearningCandidate selected = candidate(
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED,
                AgentLearningGateVerdict.PASSED,
                "TMS_WORKER",
                "memory:tms",
                selectedTrajectory
        );
        AgentLearningCandidate wrongMode = candidate(
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED,
                AgentLearningGateVerdict.PASSED,
                "ARCHITECT_PLAN",
                "memory:tms",
                selectedTrajectory
        );
        AgentLearningCandidate wrongType = candidate(
                AgentLearningCandidateType.SKILL_PATCH,
                AgentLearningCandidateStatus.EVALUATED,
                AgentLearningGateVerdict.PASSED,
                "TMS_WORKER",
                "memory:tms",
                selectedTrajectory
        );
        when(repository.findByStatusOrderByCreatedAtDesc(AgentLearningCandidateStatus.EVALUATED.name()))
                .thenReturn(Flux.just(selected, wrongMode, wrongType));

        StepVerifier.create(service.list(new AgentLearningCandidateQuery(
                        AgentLearningCandidateStatus.EVALUATED,
                        AgentLearningCandidateType.MEMORY_ENTRY,
                        "TMS_WORKER",
                        "memory:tms",
                        AgentLearningGateVerdict.PASSED,
                        null,
                        null,
                        null,
                        selectedTrajectory,
                        100
                )))
                .expectNext(selected)
                .verifyComplete();
    }

    @Test
    void rejectUpdatesCandidateDecisionFieldsAndWritesAuditEvent() {
        AgentLearningCandidate candidate = candidate(
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED,
                AgentLearningGateVerdict.NEEDS_REVIEW,
                "TMS_WORKER",
                "memory:tms",
                UUID.randomUUID()
        );
        AtomicReference<AgentLearningCandidateEvent> auditEvent = new AtomicReference<>();
        when(repository.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        when(repository.save(any(AgentLearningCandidate.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentLearningCandidateEvent.class).using(any(AgentLearningCandidateEvent.class)))
                .thenAnswer(invocation -> {
                    auditEvent.set(invocation.getArgument(0));
                    return Mono.just(invocation.getArgument(0));
                });

        StepVerifier.create(service.reject(candidate.getId(), new AgentLearningDecisionRequest(
                        "reviewer@example.test",
                        "Недостаточно доказательств для применения"
                )))
                .assertNext(updated -> {
                    assertThat(updated.getStatus()).isEqualTo(AgentLearningCandidateStatus.REJECTED.name());
                    assertThat(updated.getDecidedBy()).isEqualTo("reviewer@example.test");
                    assertThat(updated.getDecisionReason()).isEqualTo("Недостаточно доказательств для применения");
                    assertThat(updated.getDecidedAt()).isNotNull();
                })
                .verifyComplete();

        assertThat(auditEvent.get()).isNotNull();
        assertThat(auditEvent.get().getEventType()).isEqualTo("candidate_rejected");
        assertThat(auditEvent.get().getActor()).isEqualTo("reviewer@example.test");
    }

    @Test
    void createMarksCandidateWithoutRuntimeModeAsNeedsReview() throws Exception {
        AtomicReference<AgentLearningCandidate> insertedCandidate = new AtomicReference<>();
        AtomicReference<AgentLearningCandidateEvent> auditEvent = new AtomicReference<>();
        when(entityTemplate.insert(AgentLearningCandidate.class).using(any(AgentLearningCandidate.class)))
                .thenAnswer(invocation -> {
                    insertedCandidate.set(invocation.getArgument(0));
                    return Mono.just(invocation.getArgument(0));
                });
        when(entityTemplate.insert(AgentLearningCandidateEvent.class).using(any(AgentLearningCandidateEvent.class)))
                .thenAnswer(invocation -> {
                    auditEvent.set(invocation.getArgument(0));
                    return Mono.just(invocation.getArgument(0));
                });

        StepVerifier.create(service.create(new AgentLearningCandidateRequest(
                        AgentLearningCandidateType.MEMORY_ENTRY,
                        "tenant-1",
                        UUID.randomUUID(),
                        "workspace-1",
                        UUID.randomUUID(),
                        null,
                        UUID.randomUUID(),
                        null,
                        "post-run-reviewer",
                        "memory:missing-mode",
                        " ",
                        "Missing runtime mode candidate",
                        "Evidence exists, but mode metadata is absent.",
                        Map.of("evidenceRefs", java.util.List.of("trace:0")),
                        Map.of("runtimeModeFingerprint", ""),
                        UUID.randomUUID(),
                        "a".repeat(64),
                        java.util.List.of(UUID.randomUUID())
                )))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(AgentLearningCandidateStatus.DRAFT.name());
                    assertThat(saved.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NEEDS_REVIEW.name());
                    assertThat(saved.getRuntimeModeId()).isNull();
                    assertThat(saved.getIntegrityStatus()).isEqualTo("VERIFIED_IMMUTABLE_EVIDENCE");
                    assertThat(saved.getExcludedFromLearning()).isFalse();
                })
                .verifyComplete();

        assertThat(insertedCandidate.get()).isNotNull();
        assertThat(auditEvent.get()).isNotNull();
        Map<String, Object> details = new ObjectMapper().readValue(
                auditEvent.get().getDetailsJson(),
                new TypeReference<>() {
                }
        );
        assertThat(details)
                .containsEntry("requiresReview", true)
                .containsEntry("validationWarning", "missing_runtime_mode");
    }

    @Test
    void rejectRefusesPromotedCandidate() {
        AgentLearningCandidate candidate = candidate(
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.PROMOTED,
                AgentLearningGateVerdict.PASSED,
                "TMS_WORKER",
                "memory:tms",
                UUID.randomUUID()
        );
        when(repository.findById(candidate.getId())).thenReturn(Mono.just(candidate));

        StepVerifier.create(service.reject(candidate.getId(), new AgentLearningDecisionRequest(
                        "reviewer@example.test",
                        "Нельзя отклонять после продвижения"
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value()).isEqualTo(409);
                })
                .verify();

        verify(repository, never()).save(any(AgentLearningCandidate.class));
    }

    private AgentLearningCandidate candidate(
            AgentLearningCandidateType type,
            AgentLearningCandidateStatus status,
            AgentLearningGateVerdict verdict,
            String runtimeModeId,
            String targetRef,
            UUID trajectoryId
    ) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(type.name());
        candidate.setStatus(status.name());
        candidate.setGateVerdict(verdict.name());
        candidate.setRuntimeModeId(runtimeModeId);
        candidate.setTargetRef(targetRef);
        candidate.setSourceTrajectoryId(trajectoryId);
        candidate.setSummary("summary");
        return candidate;
    }
}
