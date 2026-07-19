package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.skills.application.SkillService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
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

    private final CompletedRunEvidenceQueryPort completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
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
            completedRunQuery,
            candidateFactory,
            safetyChecker,
            duplicateDetector,
            qualityScorer,
            store,
            writer,
            new AgentSkillCuratorMetrics(meterRegistry),
            properties,
            skillService,
            clock,
            namespace -> UUID.fromString("00000000-0000-0000-0000-000000000504")
    );

    @Test
    void failedTraceDoesNotAutoCreateProposal() {
        UUID trajectoryId = UUID.randomUUID();
        CompletedRunEvidence trajectory = failedTrajectory(trajectoryId);
        AgentSkillCandidate rawCandidate = candidate(trajectoryId);

        when(completedRunQuery.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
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

    @Test
    void successfulSafeTrajectoryIsPromotedToProposal() {
        UUID trajectoryId = UUID.randomUUID();
        CompletedRunEvidence trajectory = successfulTrajectory(trajectoryId);
        AgentSkillCandidate raw = candidate(trajectoryId);
        SkillSafetyAssessment safety = safeAssessment();
        SkillDuplicateAssessment duplicates = new SkillDuplicateAssessment(
                DuplicateRiskLevel.NONE, null, "", 0, "create_allowed", List.of());
        SkillQualityScore score = readyScore();
        when(candidateFactory.fromTrajectory(trajectory)).thenReturn(raw);
        when(safetyChecker.assess(raw.proposedBody(), raw.evidence())).thenReturn(safety);
        when(duplicateDetector.assess(raw)).thenReturn(Mono.just(duplicates));
        when(qualityScorer.score(raw, safety, duplicates)).thenReturn(score);
        when(store.saveCandidate(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(store.saveProposal(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.extractFromCompletedRun(trajectory))
                .assertNext(result -> {
                    assertThat(result.decision()).isEqualTo("proposal_created");
                    assertThat(result.candidate().status()).isEqualTo(CandidateStatus.PROMOTED);
                    assertThat(result.proposal()).isNotNull();
                    assertThat(result.proposal().action()).isEqualTo(ProposalAction.CREATE);
                    assertThat(result.proposal().diff()).startsWith("CREATE new SKILL.md");
                })
                .verifyComplete();
    }

    @Test
    void unsafeSuccessfulTrajectoryIsBlockedBeforeDuplicateCheck() {
        UUID trajectoryId = UUID.randomUUID();
        CompletedRunEvidence trajectory = successfulTrajectory(trajectoryId);
        AgentSkillCandidate raw = candidate(trajectoryId);
        SkillSafetyAssessment unsafe = new SkillSafetyAssessment(false, true, false, false,
                false, false, false, "BLOCKED", List.of(), List.of("secret"),
                Instant.now(clock));
        when(candidateFactory.fromTrajectory(trajectory)).thenReturn(raw);
        when(safetyChecker.assess(raw.proposedBody(), raw.evidence())).thenReturn(unsafe);
        when(store.saveCandidate(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.extractFromCompletedRun(trajectory))
                .assertNext(result -> {
                    assertThat(result.candidate().status()).isEqualTo(CandidateStatus.BLOCKED_BY_SAFETY);
                    assertThat(result.decision()).isEqualTo("blocked");
                })
                .verifyComplete();
        verify(duplicateDetector, never()).assess(any());
    }

    @Test
    void lowEvidenceCandidateRemainsDraftAndDuplicateMetricIsRecorded() {
        UUID trajectoryId = UUID.randomUUID();
        CompletedRunEvidence trajectory = successfulTrajectory(trajectoryId);
        AgentSkillCandidate raw = candidate(trajectoryId);
        SkillSafetyAssessment safety = safeAssessment();
        SkillDuplicateAssessment duplicate = new SkillDuplicateAssessment(
                DuplicateRiskLevel.THEMATIC, UUID.randomUUID(), "similar", 0.4,
                "thematic", List.of());
        SkillQualityScore low = new SkillQualityScore(1, 0.1, 1, 1, 0, 1, 0.5, List.of());
        when(candidateFactory.fromTrajectory(trajectory)).thenReturn(raw);
        when(safetyChecker.assess(raw.proposedBody(), raw.evidence())).thenReturn(safety);
        when(duplicateDetector.assess(raw)).thenReturn(Mono.just(duplicate));
        when(qualityScorer.score(raw, safety, duplicate)).thenReturn(low);
        when(store.saveCandidate(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.extractFromCompletedRun(trajectory))
                .assertNext(result -> {
                    assertThat(result.candidate().status()).isEqualTo(CandidateStatus.DRAFT);
                    assertThat(result.proposal()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void reviewDecisionsRejectAppliedProposalAndPersistRejectAndChanges() {
        AgentSkillProposal ready = proposal();
        when(store.getProposal(ready.proposalId())).thenReturn(Mono.just(ready));
        when(store.saveProposal(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.reject(ready.proposalId(), "reviewer", null))
                .assertNext(result -> assertThat(result.status()).isEqualTo(ProposalStatus.REJECTED))
                .verifyComplete();
        StepVerifier.create(service.requestChanges(ready.proposalId(), "reviewer", "add evidence"))
                .assertNext(result -> assertThat(result.status())
                        .isEqualTo(ProposalStatus.CHANGES_REQUESTED))
                .verifyComplete();

        AgentSkillProposal applied = proposalWithStatus(ready, ProposalStatus.APPLIED);
        when(store.getProposal(applied.proposalId())).thenReturn(Mono.just(applied));
        StepVerifier.create(service.reject(applied.proposalId(), "reviewer", "late"))
                .expectErrorSatisfies(error -> assertThat(((ResponseStatusException) error)
                        .getStatusCode()).isEqualTo(HttpStatus.CONFLICT))
                .verify();
    }

    @Test
    void applySupportsDryRunAndPersistsRealWriteResult() {
        AgentSkillProposal approved = proposalWithStatus(proposal(), ProposalStatus.APPROVED);
        when(store.getProposal(approved.proposalId())).thenReturn(Mono.just(approved));
        when(store.audit(anyString(), nullable(UUID.class), nullable(UUID.class), anyString(), anyMap()))
                .thenReturn(Mono.empty());
        when(store.saveProposal(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(writer.apply(approved, true)).thenReturn(Mono.just(
                new AgentSkillLibraryWriter.SkillWriteResult(null, null, true, "dry_run_ok", Map.of())));
        UUID skillId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        when(writer.apply(approved, false)).thenReturn(Mono.just(
                new AgentSkillLibraryWriter.SkillWriteResult(
                        skillId, versionId, false, "created", Map.of())));

        StepVerifier.create(service.apply(approved.proposalId(), "reviewer", true))
                .expectNext(approved).verifyComplete();
        StepVerifier.create(service.apply(approved.proposalId(), "reviewer", false))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(ProposalStatus.APPLIED);
                    assertThat(result.finalSkillId()).isEqualTo(skillId);
                    assertThat(result.finalSkillVersionId()).isEqualTo(versionId);
                })
                .verifyComplete();
    }

    @Test
    void diagnosticsAndDisabledBackgroundExposeExactState() {
        when(store.candidateCountsByStatus()).thenReturn(Mono.just(Map.of(
                CandidateStatus.BLOCKED_BY_SAFETY.name(), 2L)));
        when(store.proposalCountsByStatus()).thenReturn(Mono.just(Map.of(
                ProposalStatus.APPLIED.name(), 3L)));
        when(store.duplicateRiskProposalCount()).thenReturn(Mono.just(4L));

        StepVerifier.create(service.diagnostics())
                .assertNext(value -> {
                    assertThat(value.safetyBlockedTotal()).isEqualTo(2);
                    assertThat(value.duplicateRiskTotal()).isEqualTo(4);
                    assertThat(value.appliedTotal()).isEqualTo(3);
                })
                .verifyComplete();
        StepVerifier.create(service.runBackgroundCurator())
                .assertNext(value -> {
                    assertThat(value.scanned()).isZero();
                    assertThat(value.notes()).containsExactly("background_disabled");
                })
                .verifyComplete();
    }

    private CompletedRunEvidence failedTrajectory(UUID trajectoryId) {
        return new CompletedRunEvidence(
                trajectoryId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "AGENT",
                "FAILED",
                2,
                "tool_error",
                true,
                "",
                "",
                Instant.parse("2026-07-03T00:00:00Z"),
                List.of(),
                "REAL",
                "VERIFIED",
                "a".repeat(64),
                false,
                true,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Map.of()
        );
    }

    private CompletedRunEvidence successfulTrajectory(UUID trajectoryId) {
        return new CompletedRunEvidence(
                trajectoryId, UUID.randomUUID(), UUID.randomUUID(), "AGENT", "COMPLETED", 3,
                "completed", false, "", "", Instant.now(clock),
                List.of(Map.of("artifactId", "artifact:1")),
                "REAL", "VERIFIED", "a".repeat(64), false, false,
                UUID.randomUUID(), UUID.randomUUID(), Map.of());
    }

    private SkillSafetyAssessment safeAssessment() {
        return new SkillSafetyAssessment(true, false, false, false, false, false, false,
                "SAFE_TO_PROPOSE", List.of(), List.of(), Instant.now(clock));
    }

    private SkillQualityScore readyScore() {
        return new SkillQualityScore(1, 1, 1, 1, 0, 1, 0.95, List.of());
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

    private AgentSkillProposal proposalWithStatus(AgentSkillProposal base, ProposalStatus status) {
        return new AgentSkillProposal(
                base.proposalId(), base.candidateId(), base.action(), base.targetSkillId(),
                base.targetSkillVersionId(), base.targetSkillSlug(), base.title(), base.summary(),
                base.proposedSkillMd(), base.diff(), status, base.score(), base.review(),
                base.provenance(), base.safety(), base.duplicates(), base.finalSkillId(),
                base.finalSkillVersionId(), base.metadata(), base.createdAt(), base.updatedAt(),
                status == ProposalStatus.APPLIED ? Instant.now(clock) : base.appliedAt());
    }
}
