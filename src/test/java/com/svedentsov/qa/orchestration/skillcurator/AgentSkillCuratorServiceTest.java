package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.skills.application.SkillService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSkillCuratorServiceTest {

    private final AgentRuntimeTrajectoryRepository trajectoryRepository = mock(AgentRuntimeTrajectoryRepository.class);
    private final AgentSkillCandidateFactory candidateFactory = mock(AgentSkillCandidateFactory.class);
    private final AgentSkillSafetyChecker safetyChecker = mock(AgentSkillSafetyChecker.class);
    private final AgentSkillDuplicateDetector duplicateDetector = mock(AgentSkillDuplicateDetector.class);
    private final AgentSkillQualityScorer qualityScorer = mock(AgentSkillQualityScorer.class);
    private final AgentSkillCuratorStore store = mock(AgentSkillCuratorStore.class);
    private final AgentSkillLibraryWriter writer = mock(AgentSkillLibraryWriter.class);
    private final AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
    private final SkillService skillService = mock(SkillService.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(Instant.parse("2026-07-03T00:00:00Z"), ZoneOffset.UTC);
    private final AgentSkillCuratorService service = new AgentSkillCuratorService(
            trajectoryRepository,
            candidateFactory,
            safetyChecker,
            duplicateDetector,
            qualityScorer,
            store,
            writer,
            new AgentSkillCuratorMetrics(meterRegistry),
            properties,
            skillService,
            clock
    );

    @Test
    void failedTraceDoesNotAutoCreateProposal() {
        UUID trajectoryId = UUID.randomUUID();
        AgentRuntimeTrajectory trajectory = failedTrajectory(trajectoryId);
        AgentSkillCandidate rawCandidate = candidate(trajectoryId);

        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(candidateFactory.fromTrajectory(trajectory)).thenReturn(rawCandidate);
        when(store.saveCandidate(any(AgentSkillCandidate.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0, AgentSkillCandidate.class)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.extractFromTrajectory(trajectoryId))
                .assertNext(result -> {
                    assertThat(result.proposal()).isNull();
                    assertThat(result.candidate().status()).isEqualTo(CandidateStatus.DRAFT);
                    assertThat(result.candidate().safety().verdict()).isEqualTo("TRACE_NOT_SUCCESSFUL");
                    assertThat(result.decision()).isEqualTo("draft");
                })
                .verifyComplete();

        verify(store, never()).saveProposal(any());
        verify(writer, never()).apply(any(), anyBoolean());
        assertThat(meterRegistry.counter("agent_skill_curator_candidates_total").count()).isEqualTo(1.0);
    }

    @Test
    void reviewAuditContainsReviewerAndEvidenceLinks() {
        AgentSkillProposal proposal = proposal();
        ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.forClass(Map.class);

        when(store.getProposal(proposal.proposalId())).thenReturn(Mono.just(proposal));
        when(store.saveProposal(any(AgentSkillProposal.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0, AgentSkillProposal.class)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.approve(proposal.proposalId(), "reviewer", "looks good"))
                .assertNext(updated -> assertThat(updated.status()).isEqualTo(ProposalStatus.APPROVED))
                .verifyComplete();

        verify(store).audit(
                eq("proposal_approved"),
                eq(proposal.candidateId()),
                eq(proposal.proposalId()),
                eq("reviewer"),
                details.capture()
        );
        assertThat(details.getValue()).containsEntry("reason", "looks good");
        assertThat(details.getValue()).containsEntry("sourceTraceId", "trace-1");
        assertThat(details.getValue()).containsEntry("sourceTaskId", "task-1");
        assertThat(details.getValue().get("evidenceArtifactIds")).isEqualTo(List.of("trajectory:trace-1", "task:task-1"));
    }

    @Test
    void approveRejectsUnsafeProposal() {
        AgentSkillProposal proposal = unsafeProposal(ProposalStatus.READY_FOR_REVIEW);

        when(store.getProposal(proposal.proposalId())).thenReturn(Mono.just(proposal));

        StepVerifier.create(service.approve(proposal.proposalId(), "reviewer", "unsafe"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Unsafe proposal cannot be approved");
                })
                .verify();

        verify(store, never()).saveProposal(any());
    }

    @Test
    void applyRejectsUnsafeProposalBeforeWriter() {
        AgentSkillProposal proposal = unsafeProposal(ProposalStatus.APPROVED);

        when(store.getProposal(proposal.proposalId())).thenReturn(Mono.just(proposal));

        StepVerifier.create(service.apply(proposal.proposalId(), "reviewer", true))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Unsafe proposal cannot be applied");
                })
                .verify();

        verify(writer, never()).apply(any(), anyBoolean());
    }

    private AgentRuntimeTrajectory failedTrajectory(UUID trajectoryId) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(trajectoryId);
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setTaskId(UUID.randomUUID());
        trajectory.setAssistantMessageId(UUID.randomUUID());
        trajectory.setInteractionMode("AGENT");
        trajectory.setStatus("FAILED");
        trajectory.setEventCount(2);
        trajectory.setFinalEvent("tool_error");
        trajectory.setContainsError(true);
        trajectory.setCreatedAt(Instant.parse("2026-07-03T00:00:00Z"));
        return trajectory;
    }

    private AgentSkillCandidate candidate(UUID trajectoryId) {
        SkillScope scope = SkillScope.workspace("project", "debugging", Set.of("agent"), Set.of("AGENT"));
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        return new AgentSkillCandidate(
                UUID.randomUUID(),
                "Debugging skill from failed trace",
                "Candidate extracted from a failed trace and kept as draft.",
                """
                        # Debugging skill from failed trace

                        ## When to use
                        Keep as draft until successful evidence exists.
                        """,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                scope,
                new SkillEvidence(
                        trajectoryId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        List.of("trajectory:" + trajectoryId),
                        List.of("tool_error"),
                        "Failed redacted runtime evidence",
                        scope,
                        now
                ),
                null,
                null,
                SkillQualityScore.emptyDraft("not_scored"),
                Map.of(),
                now,
                now
        );
    }

    private AgentSkillProposal proposal() {
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        SkillSafetyAssessment safety = new SkillSafetyAssessment(
                true,
                false,
                false,
                false,
                false,
                false,
                false,
                "SAFE_TO_PROPOSE",
                List.of(),
                List.of(),
                now
        );
        return new AgentSkillProposal(
                UUID.randomUUID(),
                UUID.randomUUID(),
                ProposalAction.CREATE,
                null,
                null,
                "",
                "Reusable test design skill",
                "A reusable skill proposal.",
                """
                        ---
                        name: "Reusable test design skill"
                        description: "A reusable skill proposal."
                        version: "0.1.0"
                        ---

                        # Reusable test design skill
                        """,
                "CREATE new SKILL.md",
                ProposalStatus.READY_FOR_REVIEW,
                new SkillQualityScore(0.8, 1.0, 1.0, 0.8, 0.0, 0.8, 0.82, List.of()),
                SkillReviewDecision.empty(),
                new SkillProvenance(
                        "agent-skill-curator",
                        "agent-skill-curator",
                        "trace-1",
                        "task-1",
                        List.of("trajectory:trace-1", "task:task-1"),
                        "",
                        "",
                        "AGENT",
                        "",
                        now
                ),
                safety,
                new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "create_allowed", List.of()),
                null,
                null,
                Map.of(),
                now,
                now,
                null
        );
    }

    private AgentSkillProposal unsafeProposal(ProposalStatus status) {
        AgentSkillProposal base = proposal();
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        SkillSafetyAssessment unsafe = new SkillSafetyAssessment(
                false,
                true,
                false,
                false,
                false,
                false,
                false,
                "BLOCKED_BY_SAFETY",
                List.of(),
                List.of("candidate_contains_secret_like_value"),
                now
        );
        return new AgentSkillProposal(
                base.proposalId(),
                base.candidateId(),
                base.action(),
                base.targetSkillId(),
                base.targetSkillVersionId(),
                base.targetSkillSlug(),
                base.title(),
                base.summary(),
                base.proposedSkillMd(),
                base.diff(),
                status,
                base.score(),
                base.review(),
                base.provenance(),
                unsafe,
                base.duplicates(),
                base.finalSkillId(),
                base.finalSkillVersionId(),
                base.metadata(),
                base.createdAt(),
                base.updatedAt(),
                base.appliedAt()
        );
    }
}
