package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.ApproveRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PrepareRequirementJourneyUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PublishRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageDepth;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageTargetType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeAction;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeOperation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.JourneyState;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PreparedChangeSetSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PrepareResult;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Risk;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.RiskCategory;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.RiskLevel;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestPriority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestStep;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class J1WorkspaceJourneyExecutorsTest {

    private static final UUID WORKSPACE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000003");
    private static final UUID SESSION_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000004");

    @Test
    void analysisRiskAndDraftAreDeterministicAndEveryCaseTracesToCriterionOrRisk() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        J1WorkspaceArtifactSupport support = spy(new J1WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class),
                mapper));
        Requirement requirement = new Requirement(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "Role protected export",
                "Only an authorized role may export personal data.",
                List.of(
                        new AcceptanceCriterion("AC-1",
                                "An authorized role receives the requested export.", true),
                        new AcceptanceCriterion("AC-2",
                                "A user without permission is denied access.", true)),
                List.of("Exported personal data remains scoped to the current project."),
                List.of(), List.of("requirement://verified/42"));
        RequirementSource source = new RequirementSource(
                requirement,
                UUID.fromString("20000000-0000-0000-0000-000000000002"),
                "1".repeat(64));

        J1RequirementAnalysisExecutor analysis = new J1RequirementAnalysisExecutor(support);
        doReturn(Mono.just(source)).when(support).requirement(any(Command.class));
        Result analyzed = analysis.execute(command(
                        analysis, "requirements",
                        List.of("j1.requirement-set", "j1.clarification-decision")))
                .block(Duration.ofSeconds(2));
        assertThat(analyzed).isNotNull();
        RequirementSetArtifact requirementSet = mapper.convertValue(
                analyzed.artifacts().get("j1.requirement-set"), RequirementSetArtifact.class);
        ClarificationArtifact clarification = mapper.convertValue(
                analyzed.artifacts().get("j1.clarification-decision"),
                ClarificationArtifact.class);
        assertThat(clarification.decision()).isEqualTo("CLEAR");

        J1RiskModelExecutor risk = new J1RiskModelExecutor(support);
        doReturn(Mono.just(requirementSet)).when(support).parent(
                any(Command.class), eq("j1.requirement-set"),
                eq(RequirementSetArtifact.class));
        doReturn(Mono.just(clarification)).when(support).parent(
                any(Command.class), eq("j1.clarification-decision"),
                eq(ClarificationArtifact.class));
        Result riskResult = risk.execute(command(
                        risk, "risks", List.of("j1.risk-model")))
                .block(Duration.ofSeconds(2));
        assertThat(riskResult).isNotNull();
        RiskModelArtifact riskModel = mapper.convertValue(
                riskResult.artifacts().get("j1.risk-model"), RiskModelArtifact.class);
        assertThat(riskModel.risks()).hasSize(requirement.acceptanceCriteria().size());
        assertThat(riskModel.risks())
                .allSatisfy(item -> {
                    assertThat(item.affectedCriterionIds()).hasSize(1);
                    assertThat(item.level()).isIn(RiskLevel.HIGH, RiskLevel.CRITICAL);
                });

        J1TestDraftExecutor draft = new J1TestDraftExecutor(support);
        doReturn(Mono.just(riskModel)).when(support).parent(
                any(Command.class), eq("j1.risk-model"),
                eq(RiskModelArtifact.class));
        Command draftCommand = command(
                draft, "drafts",
                List.of("j1.coverage-matrix", "j1.test-case-change-set"));
        Result first = draft.execute(draftCommand).block(Duration.ofSeconds(2));
        Result replay = draft.execute(draftCommand).block(Duration.ofSeconds(2));
        assertThat(first).isNotNull();
        assertThat(replay).isNotNull();
        DraftChangeSetArtifact firstDraft = mapper.convertValue(
                first.artifacts().get("j1.test-case-change-set"),
                DraftChangeSetArtifact.class);
        DraftChangeSetArtifact replayDraft = mapper.convertValue(
                replay.artifacts().get("j1.test-case-change-set"),
                DraftChangeSetArtifact.class);
        CoverageMatrixArtifact coverage = mapper.convertValue(
                first.artifacts().get("j1.coverage-matrix"),
                CoverageMatrixArtifact.class);

        assertThat(replayDraft).isEqualTo(firstDraft);
        assertThat(firstDraft.candidates()).allSatisfy(candidate -> {
            assertThat(candidate.criterionIds()).isNotEmpty();
            if (candidate.kind() != TestKind.POSITIVE) {
                assertThat(candidate.riskIds()).isNotEmpty();
            }
        });
        assertThat(coverage.rows()).allSatisfy(row ->
                assertThat(row.candidateCaseIds()).isNotEmpty());
        assertThat(coverage.schemaVersion()).isEqualTo("j1-coverage-matrix-v2");
        assertThat(support.hasValidCoverageEvidence(coverage)).isTrue();
        assertThat(coverage.evidenceHash())
                .isEqualTo(support.hashWithoutField(coverage, "evidenceHash"));
        assertThat(firstDraft.candidates().stream()
                .filter(candidate -> candidate.kind() != TestKind.POSITIVE))
                .hasSize(riskModel.risks().size());
    }

    @Test
    void coverageEvidenceHashCoversRowsAndExcludesOnlyItsOwnField() {
        J1WorkspaceArtifactSupport support = support();
        CoverageMatrixArtifact unsigned = coverageFixture("j1-coverage-matrix-v2");
        String evidenceHash = support.coverageEvidenceHash(unsigned);
        CoverageMatrixArtifact signed = unsigned.withEvidenceHash(evidenceHash);

        assertThat(support.hasValidCoverageEvidence(signed)).isTrue();
        assertThat(support.coverageEvidenceHash(signed.withEvidenceHash("f".repeat(64))))
                .as("the evidenceHash field must not hash itself")
                .isEqualTo(evidenceHash);

        List<CoverageRow> changedRows = new java.util.ArrayList<>(signed.rows());
        CoverageRow original = changedRows.getFirst();
        changedRows.set(0, new CoverageRow(
                original.targetType(), original.referenceId(),
                List.of(original.candidateCaseIds().getFirst(),
                        UUID.fromString("50000000-0000-0000-0000-000000000099"))));
        CoverageMatrixArtifact changed = new CoverageMatrixArtifact(
                signed.schemaVersion(), signed.requirementId(), signed.risks(), signed.plan(),
                changedRows, J1WorkspaceArtifactSupport.ZERO_HASH);

        assertThat(support.coverageEvidenceHash(changed)).isNotEqualTo(evidenceHash);
        assertThat(support.hasValidCoverageEvidence(changed.withEvidenceHash(evidenceHash)))
                .as("changing rows while keeping the old hash must fail closed")
                .isFalse();
    }

    @Test
    void reviewRejectsLegacyOrRowTamperedCoverageEvidence() {
        J1WorkspaceArtifactSupport support = support();
        J1TestReviewExecutor review = new J1TestReviewExecutor(
                support,
                mock(PrepareRequirementJourneyUseCase.class),
                mock(RequirementPublishPauseCoordinator.class),
                mock(TestCaseRepository.class),
                mock(TestCaseProjectRepository.class));
        DraftChangeSetArtifact drafts = new DraftChangeSetArtifact(
                "j1-test-case-change-set-v1",
                coverageFixture("j1-coverage-matrix-v2").requirementId(),
                List.of(), "deterministic-test-draft-rules-v1", support.hash(List.of()));

        CoverageMatrixArtifact legacy = coverageFixture("j1-coverage-matrix-v1")
                .withEvidenceHash("a".repeat(64));
        assertThat(support.hasValidCoverageEvidence(legacy)).isFalse();
        assertThatThrownBy(() -> review.exactCoverageCandidateCaseIds(legacy, drafts))
                .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class)
                .hasMessage("J1_DRAFT_EVIDENCE_HASH_MISMATCH");

        CoverageMatrixArtifact signed = coverageFixture("j1-coverage-matrix-v2");
        signed = signed.withEvidenceHash(support.coverageEvidenceHash(signed));
        CoverageRow row = signed.rows().getFirst();
        CoverageMatrixArtifact tampered = new CoverageMatrixArtifact(
                signed.schemaVersion(), signed.requirementId(), signed.risks(), signed.plan(),
                List.of(new CoverageRow(
                        row.targetType(), row.referenceId() + "-changed", row.candidateCaseIds())),
                signed.evidenceHash());
        assertThatThrownBy(() -> review.exactCoverageCandidateCaseIds(tampered, drafts))
                .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class)
                .hasMessage("J1_DRAFT_EVIDENCE_HASH_MISMATCH");
    }

    @Test
    void reviewUsesCurrentProjectCasesForDuplicateEvidenceAndDeterministicQuality() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        J1WorkspaceArtifactSupport support = spy(new J1WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class), mapper));
        PrepareRequirementJourneyUseCase prepare = mock(PrepareRequirementJourneyUseCase.class);
        RequirementPublishPauseCoordinator pauses = mock(RequirementPublishPauseCoordinator.class);
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TestCaseProjectRepository projectRepository = mock(TestCaseProjectRepository.class);
        J1TestReviewExecutor review = new J1TestReviewExecutor(
                support, prepare, pauses, repository, projectRepository);

        Requirement requirement = new Requirement(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                "Export project report", "A project report can be exported.",
                List.of(new AcceptanceCriterion(
                        "AC-1", "The report download is returned.", true)),
                List.of("The report is limited to the project."), List.of(),
                List.of("requirement://verified/84"));
        Risk risk = new Risk(
                UUID.fromString("30000000-0000-0000-0000-000000000002"),
                RiskCategory.DATA, RiskLevel.HIGH, "Cross-project data disclosure",
                List.of("AC-1"), "Keep the query project-scoped.");
        TestPlan plan = new TestPlan(
                UUID.fromString("30000000-0000-0000-0000-000000000003"),
                requirement.requirementId(),
                List.of(
                        new CoverageTarget(CoverageTargetType.ACCEPTANCE_CRITERION,
                                "AC-1", CoverageDepth.NORMAL, "Direct criterion evidence."),
                        new CoverageTarget(CoverageTargetType.RISK,
                                risk.riskId().toString(), CoverageDepth.DEEP, "High-risk evidence.")),
                requirement.businessRules(), List.of(), "Direct and adverse checks.");
        TestCase candidate = new TestCase(
                UUID.fromString("30000000-0000-0000-0000-000000000004"),
                "report-download-ac-1", "Verify AC-1 report download",
                TestPriority.HIGH, TestKind.POSITIVE, requirement.businessRules(),
                List.of(new TestStep(1, "Request the current project report download.",
                        "The report download is returned.")),
                List.of("AC-1"), List.of(risk.riskId()), List.of("j1", "acceptance"));
        List<TestCase> candidates = List.of(candidate);
        CoverageMatrixArtifact unsignedCoverage = new CoverageMatrixArtifact(
                "j1-coverage-matrix-v2", requirement.requirementId(), List.of(risk), plan,
                List.of(
                        new CoverageRow(CoverageTargetType.ACCEPTANCE_CRITERION,
                                "AC-1", List.of(candidate.testCaseId())),
                        new CoverageRow(CoverageTargetType.RISK,
                                risk.riskId().toString(), List.of(candidate.testCaseId()))),
                J1WorkspaceArtifactSupport.ZERO_HASH);
        CoverageMatrixArtifact coverage = unsignedCoverage.withEvidenceHash(
                support.coverageEvidenceHash(unsignedCoverage));
        DraftChangeSetArtifact drafts = new DraftChangeSetArtifact(
                "j1-test-case-change-set-v1", requirement.requirementId(),
                candidates, "deterministic-test-draft-rules-v1", support.hash(candidates));
        doReturn(Mono.just(new RequirementSource(
                requirement, UUID.fromString("30000000-0000-0000-0000-000000000005"),
                "4".repeat(64)))).when(support).requirement(any(Command.class));
        doReturn(Mono.just(coverage)).when(support).parent(
                any(Command.class), eq("j1.coverage-matrix"),
                eq(CoverageMatrixArtifact.class));
        doReturn(Mono.just(drafts)).when(support).parent(
                any(Command.class), eq("j1.test-case-change-set"),
                eq(DraftChangeSetArtifact.class));

        UUID existingId = UUID.fromString("30000000-0000-0000-0000-000000000006");
        com.svedentsov.qa.tms.domain.testcase.entity.TestCase existing =
                new com.svedentsov.qa.tms.domain.testcase.entity.TestCase();
        existing.setId(existingId);
        existing.setProjectId(PROJECT_ID);
        existing.setTitle(candidate.title());
        existing.setDescription("Stored project test");
        existing.setType(TestType.POSITIVE);
        existing.setPriority(Priority.HIGH);
        existing.setStatus(TestCaseStatus.ACTIVE);
        existing.setPreconditions("The project exists.");
        existing.setStepsJson(Json.of("[]"));
        existing.setExpectedResult(candidate.steps().getFirst().expectedResult());
        existing.setUpdatedAt(OffsetDateTime.parse("2026-07-12T00:00:00Z"));
        when(repository.findAllByProjectIdOrderByCreatedAtDesc(PROJECT_ID))
                .thenReturn(Flux.just(existing));
        TestCaseProject project = new TestCaseProject();
        project.setId(PROJECT_ID);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        when(projectRepository.findById(PROJECT_ID)).thenReturn(Mono.just(project));

        AtomicReference<PrepareCommand> captured = new AtomicReference<>();
        UUID journeyId = UUID.fromString("30000000-0000-0000-0000-00000000000c");
        UUID changeSetId = UUID.fromString("30000000-0000-0000-0000-00000000000d");
        String changeSetHash = "9".repeat(64);
        ChangeSet changeSet = new ChangeSet(
                changeSetId, requirement.requirementId(), plan.planId(),
                List.of(new ChangeOperation(candidate.testCaseId(), ChangeAction.SKIP_DUPLICATE,
                        existingId.toString(), "Exact project duplicate.")),
                "One exact duplicate is skipped.");
        PreparedChangeSetSnapshot snapshot = new PreparedChangeSetSnapshot(
                journeyId, WORKSPACE_ID, "workspace-j1:" + RUN_ID,
                new com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement
                        .RequirementJourneyContracts.Scope("tenant-a", PROJECT_ID, SESSION_ID),
                JourneyState.READY_FOR_APPROVAL, "8".repeat(64), changeSet,
                changeSetHash, candidates, drafts.candidatesHash());
        when(prepare.prepare(any())).thenAnswer(invocation -> {
            captured.set(invocation.getArgument(0));
            return Mono.just(new PrepareResult(
                    journeyId, JourneyState.READY_FOR_APPROVAL, true,
                    changeSetId, changeSetHash));
        });
        when(prepare.findPreparedChangeSet(any(), any(), any(), any()))
                .thenReturn(Mono.just(snapshot));
        RequirementPublishPauseCoordinator.Registration registration =
                new RequirementPublishPauseCoordinator.Registration(
                        UUID.fromString("30000000-0000-0000-0000-00000000000e"),
                        UUID.fromString("30000000-0000-0000-0000-00000000000f"),
                        UUID.fromString("30000000-0000-0000-0000-000000000010"),
                        UUID.fromString("30000000-0000-0000-0000-000000000011"),
                        UUID.fromString("30000000-0000-0000-0000-000000000012"),
                        Instant.parse("2026-07-12T00:16:00Z"));
        when(pauses.register(any())).thenReturn(Mono.just(registration));

        Instant verifiedAt = Instant.parse("2026-07-12T00:01:00Z");
        ParentArtifactReference parent = new ParentArtifactReference(
                UUID.fromString("30000000-0000-0000-0000-000000000007"),
                "j1.test-case-change-set", "5".repeat(64), 100,
                UUID.fromString("30000000-0000-0000-0000-000000000008"),
                UUID.fromString("30000000-0000-0000-0000-000000000009"),
                UUID.fromString("30000000-0000-0000-0000-00000000000a"),
                "6".repeat(64), "workspace-receipt-verifier-v1", "verification-1",
                "7".repeat(64), verifiedAt);
        Command command = new Command(
                WORKSPACE_ID, RUN_ID,
                UUID.fromString("30000000-0000-0000-0000-00000000000b"),
                "review", review.binding(), new Scope("tenant-a", PROJECT_ID, SESSION_ID),
                Optional.empty(), ParentArtifactSet.exact(List.of(parent)),
                "8".repeat(64), Map.of(), List.of("j1.review-and-dedup"),
                List.of("schema"));

        Result result = review.execute(command).block(Duration.ofSeconds(2));
        assertThat(result).isNotNull();
        PrepareCommand prepared = captured.get();
        assertThat(prepared).isNotNull();
        assertThat(prepared.duplicateScan().completedAt()).isEqualTo(verifiedAt);
        assertThat(prepared.duplicateScan().scannedCandidateIds())
                .containsExactly(candidate.testCaseId());
        assertThat(prepared.duplicateScan().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.existingTmsCaseId()).isEqualTo(existingId.toString());
            assertThat(finding.kind()).isEqualTo(DuplicateKind.EXACT);
            assertThat(finding.decision()).isEqualTo(DuplicateDecision.SKIP_AS_DUPLICATE);
            assertThat(finding.similarityBasisPoints()).isEqualTo(10_000);
        });
        assertThat(prepared.qualityReviews()).singleElement().satisfies(quality -> {
            assertThat(quality.candidateCaseId()).isEqualTo(candidate.testCaseId());
            assertThat(quality.passesGate()).isTrue();
            assertThat(quality.traceability()).isEqualTo(100);
        });
        ReviewArtifact artifact = mapper.convertValue(
                result.artifacts().get("j1.review-and-dedup"), ReviewArtifact.class);
        assertThat(artifact.schemaVersion()).isEqualTo("j1-review-and-dedup-v2");
        assertThat(artifact.requirementId()).isEqualTo(requirement.requirementId());
        assertThat(artifact.coverageEvidenceHash()).isEqualTo(coverage.evidenceHash());
        assertThat(artifact.coverageCandidateCaseIds()).containsExactly(candidate.testCaseId());
        assertThat(artifact.candidatesHash()).isEqualTo(drafts.candidatesHash());
        assertThat(artifact.changeSetHash()).isEqualTo(changeSetHash);
        assertThat(artifact.changeOperations()).containsExactlyElementsOf(changeSet.operations());
        assertThat(artifact.skippedDuplicateBindings()).singleElement().satisfies(binding -> {
            assertThat(binding.candidateCaseId()).isEqualTo(candidate.testCaseId());
            assertThat(binding.existingTmsCaseId()).isEqualTo(existingId);
            assertThat(binding.existingTmsProjectId()).isEqualTo(PROJECT_ID);
            assertThat(binding.duplicateFindingEvidenceHash())
                    .isEqualTo(prepared.duplicateScan().findings().getFirst().evidenceHash());
            assertThat(binding.existingTmsCaseEvidenceHash()).matches("[0-9a-f]{64}");
        });
        assertThat(artifact.evidenceHash())
                .isEqualTo(support.hashWithoutField(artifact, "evidenceHash"));
        assertThat(result.artifacts().get("j1.review-and-dedup"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsOnlyKeys(
                        "schemaVersion", "requirementId", "coverageEvidenceHash",
                        "coverageCandidateCaseIds", "journeyId", "changeSetId",
                        "changeSetHash", "candidatesHash", "changeOperations",
                        "skippedDuplicateBindings", "pauseId", "publicationId",
                        "publishStepId", "publishTaskId", "initialApprovalId",
                        "initialApprovalExpiresAt", "duplicateScan", "qualityReviews",
                        "projectCaseCount", "evidenceHash");
    }

    @Test
    void pendingPublishApprovalCarriesTheJ1FlowIdentity() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        J1WorkspaceArtifactSupport support = spy(new J1WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class), mapper));
        RequirementPublishPauseCoordinator pauses = mock(RequirementPublishPauseCoordinator.class);
        J1TmsPublishExecutor publish = new J1TmsPublishExecutor(
                support,
                mock(PrepareRequirementJourneyUseCase.class),
                mock(ApproveRequirementChangeSetUseCase.class),
                mock(PublishRequirementChangeSetUseCase.class),
                pauses);

        UUID pauseId = UUID.fromString("40000000-0000-0000-0000-000000000001");
        UUID journeyId = UUID.fromString("40000000-0000-0000-0000-000000000002");
        UUID changeSetId = UUID.fromString("40000000-0000-0000-0000-000000000003");
        UUID publicationId = UUID.fromString("40000000-0000-0000-0000-000000000004");
        UUID publishStepId = UUID.fromString("40000000-0000-0000-0000-000000000005");
        UUID publishTaskId = UUID.fromString("40000000-0000-0000-0000-000000000006");
        UUID approvalId = UUID.fromString("40000000-0000-0000-0000-000000000007");
        String changeSetHash = "c".repeat(64);
        Instant now = Instant.parse("2026-07-12T10:00:00Z");
        UUID requirementId = UUID.fromString("40000000-0000-0000-0000-000000000008");
        UUID candidateId = UUID.fromString("40000000-0000-0000-0000-000000000009");
        ReviewArtifact review = new ReviewArtifact(
                "j1-review-and-dedup-v2", requirementId, "b".repeat(64), List.of(candidateId),
                journeyId, changeSetId, changeSetHash, "d".repeat(64),
                List.of(new ChangeOperation(candidateId, ChangeAction.CREATE, "", "new case")),
                List.of(),
                pauseId, publicationId, publishStepId, publishTaskId, approvalId,
                now.plusSeconds(900), null, List.of(), 0, "e".repeat(64));
        RequirementPublishPauseCoordinator.PauseView view =
                new RequirementPublishPauseCoordinator.PauseView(
                        pauseId, WORKSPACE_ID, RUN_ID, UUID.randomUUID(), publishStepId,
                        publishTaskId, journeyId, changeSetId, changeSetHash,
                        new com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement
                                .RequirementJourneyContracts.Scope(
                                "tenant-a", PROJECT_ID, SESSION_ID),
                        publicationId, approvalId, "reviewer", now, now.plusSeconds(900),
                        RequirementPublishPauseCoordinator.ApprovalState.PENDING,
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now);
        doReturn(Mono.just(review)).when(support).parent(
                any(Command.class), eq("j1.review-and-dedup"), eq(ReviewArtifact.class));
        when(pauses.find(pauseId)).thenReturn(Mono.just(view));
        Command command = new Command(
                WORKSPACE_ID, RUN_ID, publishStepId, "publish", publish.binding(),
                new Scope("tenant-a", PROJECT_ID, SESSION_ID), Optional.empty(),
                ParentArtifactSet.exact(List.of()), "f".repeat(64), Map.of(),
                List.of("j1.tms-publish-receipt"), List.of("schema"));

        StepVerifier.create(publish.execute(command))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(WorkspaceJourneyApprovalPauseException.class);
                    WorkspaceJourneyApprovalPauseException pause =
                            (WorkspaceJourneyApprovalPauseException) error;
                    assertThat(pause.flowId())
                            .isEqualTo(RequirementPublishPauseCoordinator.FLOW_ID);
                    assertThat(pause.pauseId()).isEqualTo(pauseId);
                    assertThat(pause.failureCode()).isEqualTo("J1_APPROVAL_PENDING");
                })
                .verify();
    }

    private Command command(Executor executor, String stepKey, List<String> expectedArtifacts) {
        return new Command(
                WORKSPACE_ID, RUN_ID, UUID.nameUUIDFromBytes(stepKey.getBytes()), stepKey,
                executor.binding(), new Scope("tenant-a", PROJECT_ID, SESSION_ID),
                Optional.empty(), ParentArtifactSet.exact(List.of()),
                "a".repeat(64), Map.of(), expectedArtifacts, List.of("schema"));
    }

    private J1WorkspaceArtifactSupport support() {
        return new J1WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class),
                new ObjectMapper().findAndRegisterModules());
    }

    private CoverageMatrixArtifact coverageFixture(String schemaVersion) {
        UUID requirementId = UUID.fromString("50000000-0000-0000-0000-000000000001");
        UUID riskId = UUID.fromString("50000000-0000-0000-0000-000000000002");
        UUID candidateId = UUID.fromString("50000000-0000-0000-0000-000000000003");
        Risk risk = new Risk(
                riskId, RiskCategory.FUNCTIONAL, RiskLevel.HIGH,
                "The verified behavior may regress.", List.of("AC-1"),
                "Keep direct risk-oriented coverage.");
        TestPlan plan = new TestPlan(
                UUID.fromString("50000000-0000-0000-0000-000000000004"),
                requirementId,
                List.of(new CoverageTarget(
                        CoverageTargetType.ACCEPTANCE_CRITERION, "AC-1",
                        CoverageDepth.NORMAL, "Direct criterion evidence.")),
                List.of(), List.of(), "Verify the acceptance criterion directly.");
        return new CoverageMatrixArtifact(
                schemaVersion, requirementId, List.of(risk), plan,
                List.of(new CoverageRow(
                        CoverageTargetType.ACCEPTANCE_CRITERION,
                        "AC-1", List.of(candidateId))),
                J1WorkspaceArtifactSupport.ZERO_HASH);
    }
}
