package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.agent.service.KnowledgeAgentExecutionHistoryRecorder;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunEventRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeDecompositionPreviewServiceTest {

    private static final String USERNAME = "qa-user";

    @Mock
    private KnowledgeDecompositionRunRepository runRepository;

    @Mock
    private KnowledgeDecompositionRunEventRepository eventRepository;

    @Mock
    private KnowledgeAnalysisFragmentRepository fragmentRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private KnowledgeStructureParser structureParser;

    @Mock
    private KnowledgeRequirementExtractionSkill extractionSkill;

    @Mock
    private RequirementFragmentReviewSkill reviewSkill;

    @Mock
    private KnowledgeAgentExecutionHistoryRecorder agentHistoryRecorder;

    @Mock
    private KnowledgeAnalysisFragmentRelationService relationService;

    @Mock
    private KnowledgeDecompositionCategoryCatalogService categoryCatalogService;

    @Mock
    private KnowledgeDecompositionProfileService profileService;

    @Mock
    private KnowledgeDecompositionReadinessService readinessService;

    @Mock
    private KnowledgeDecompositionAuditService auditService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    private KnowledgeDecompositionPreviewService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeDecompositionPreviewService(
                runRepository,
                eventRepository,
                fragmentRepository,
                knowledgePageRepository,
                fileMetadataRepository,
                structureParser,
                extractionSkill,
                reviewSkill,
                agentHistoryRecorder,
                relationService,
                categoryCatalogService,
                profileService,
                readinessService,
                auditService,
                securityContextAccessor,
                new ObjectMapper());
        when(categoryCatalogService.enrichConfig(any(), any()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(1) == null ? Map.of() : invocation.getArgument(1)));
        when(categoryCatalogService.limitCategoriesForPrompt(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0) == null ? Map.of() : invocation.getArgument(0));
    }

    @Test
    void previewUsesAgenticExtractionWhenLlmReturnsAcceptedFragments() {
        UUID pageId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .spaceId(spaceId)
                .title("Payment analytics")
                .content("POST /api/payments creates a payment and emits payment.created event.")
                .build();
        RequirementFragment fragment = new RequirementFragment(
                "req-0001-payments",
                "API_CONTRACT",
                "Create payment API",
                "POST /api/payments creates a payment.",
                "FUNCTIONAL",
                "HIGH",
                0.94,
                0.88,
                0.73,
                "The fragment describes a concrete API contract.",
                "POST /api/payments",
                "Payments / API",
                1,
                List.of("payments", "api"),
                "hash-1");
        KnowledgeDecompositionRun completedRun = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .spaceId(spaceId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .totalFragments(1)
                .createdCount(1)
                .qualityStatus(KnowledgeDecompositionRun.QUALITY_PASS)
                .qualityScore(0.93)
                .tokenInput(120L)
                .tokenOutput(80L)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(runRepository.save(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(eventRepository.save(any(KnowledgeDecompositionRunEvent.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });
        when(auditService.recordRunAction(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(runRepository.markRunning(runId)).thenReturn(Mono.just(1));
        when(extractionSkill.execute(any(KnowledgeRequirementExtractionSkill.Context.class))).thenReturn(Mono.just(
                new KnowledgeRequirementExtractionSkill.Result(List.of(fragment), List.of(), 120L, 80L, 250L)));
        when(reviewSkill.execute(List.of(fragment))).thenReturn(Mono.just(
                new RequirementFragmentReviewSkill.Result(List.of(fragment), 0, List.of())));
        when(agentHistoryRecorder.recordSuccessfulExtraction(any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(fragmentRepository.save(any(KnowledgeAnalysisFragment.class))).thenAnswer(invocation -> {
            KnowledgeAnalysisFragment saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return Mono.just(saved);
        });
        when(relationService.rebuildRelations(runId)).thenReturn(Mono.just(List.of()));
        when(runRepository.updateResult(
                eq(runId),
                eq(KnowledgeDecompositionRun.STATUS_COMPLETED),
                eq(1),
                eq(1),
                eq(0),
                eq(0),
                eq(0),
                isNull())).thenReturn(Mono.just(1));
        when(runRepository.updateQuality(
                eq(runId),
                eq(KnowledgeDecompositionRun.QUALITY_PASS),
                eq(0.89),
                eq(120L),
                eq(80L),
                any(java.math.BigDecimal.class))).thenReturn(Mono.just(1));
        when(runRepository.findById(runId)).thenReturn(Mono.just(completedRun));
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.previewPage(pageId, new KnowledgeDecompositionPreviewRequest(
                        spaceId,
                        Map.of("agents", Map.of("apiContractSpecialist", true)),
                        false)))
                .assertNext(response -> {
                    assertThat(response.fragments()).hasSize(1);
                    assertThat(response.fragments().get(0).fragmentType()).isEqualTo("API_CONTRACT");
                    assertThat(response.fragments().get(0).testabilityScore()).isEqualTo(0.88);
                    assertThat(response.fragments().get(0).riskScore()).isEqualTo(0.73);
                    assertThat(response.quality().averageTestability()).isEqualTo(0.88);
                    assertThat(response.quality().averageRisk()).isEqualTo(0.73);
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgeRequirementExtractionSkill.Context> contextCaptor =
                ArgumentCaptor.forClass(KnowledgeRequirementExtractionSkill.Context.class);
        verify(extractionSkill).execute(contextCaptor.capture());
        assertThat(contextCaptor.getValue().config()).containsKey("agents");
        verify(agentHistoryRecorder).recordSuccessfulExtraction(
                any(KnowledgeDecompositionRun.class),
                eq(page),
                any(),
                any(KnowledgeRequirementExtractionSkill.Result.class),
                any(RequirementFragmentReviewSkill.Result.class));
        verify(structureParser, never()).parse(any(), any(), any());
    }

    @Test
    void previewDropsAcceptedFragmentsThatAreNotGroundedInSource() {
        UUID pageId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .spaceId(spaceId)
                .title("Payment analytics")
                .content("POST /api/payments creates a payment and emits payment.created event.")
                .build();
        RequirementFragment grounded = new RequirementFragment(
                "req-0001-payments",
                "API_CONTRACT",
                "Create payment API",
                "POST /api/payments creates a payment.",
                "FUNCTIONAL",
                "HIGH",
                0.94,
                0.88,
                0.73,
                "The fragment describes a concrete API contract.",
                "POST /api/payments creates a payment",
                "Payments / API",
                1,
                List.of("payments", "api"),
                "hash-1");
        RequirementFragment hallucinated = new RequirementFragment(
                "req-0002-demo-validation",
                "TEST_DATA",
                "Valid HAS_ROLLED_BACK event",
                "All required fields present, optional fields omitted.",
                "FUNCTIONAL",
                "MEDIUM",
                0.91,
                0.70,
                0.40,
                "Demo validation case.",
                "All required fields present",
                "chunk-7",
                2,
                List.of("demo"),
                "hash-2");
        KnowledgeDecompositionRun completedRun = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .spaceId(spaceId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .totalFragments(1)
                .createdCount(1)
                .qualityStatus(KnowledgeDecompositionRun.QUALITY_PASS_WITH_WARNINGS)
                .qualityScore(0.93)
                .tokenInput(120L)
                .tokenOutput(80L)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(runRepository.save(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(eventRepository.save(any(KnowledgeDecompositionRunEvent.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });
        when(auditService.recordRunAction(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(runRepository.markRunning(runId)).thenReturn(Mono.just(1));
        when(extractionSkill.execute(any(KnowledgeRequirementExtractionSkill.Context.class))).thenReturn(Mono.just(
                new KnowledgeRequirementExtractionSkill.Result(List.of(grounded, hallucinated), List.of(), 120L, 80L, 250L)));
        when(reviewSkill.execute(List.of(grounded, hallucinated))).thenReturn(Mono.just(
                new RequirementFragmentReviewSkill.Result(List.of(grounded, hallucinated), 0, List.of())));
        when(agentHistoryRecorder.recordSuccessfulExtraction(any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(fragmentRepository.save(any(KnowledgeAnalysisFragment.class))).thenAnswer(invocation -> {
            KnowledgeAnalysisFragment saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return Mono.just(saved);
        });
        when(relationService.rebuildRelations(runId)).thenReturn(Mono.just(List.of()));
        when(runRepository.updateResult(
                eq(runId),
                eq(KnowledgeDecompositionRun.STATUS_COMPLETED),
                eq(1),
                eq(1),
                eq(0),
                eq(0),
                eq(0),
                isNull())).thenReturn(Mono.just(1));
        when(runRepository.updateQuality(
                eq(runId),
                eq(KnowledgeDecompositionRun.QUALITY_PASS_WITH_WARNINGS),
                eq(0.89),
                eq(120L),
                eq(80L),
                any(java.math.BigDecimal.class))).thenReturn(Mono.just(1));
        when(runRepository.findById(runId)).thenReturn(Mono.just(completedRun));
        when(eventRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.previewPage(pageId, new KnowledgeDecompositionPreviewRequest(
                        spaceId,
                        Map.of("agents", Map.of("apiContractSpecialist", true)),
                        false)))
                .assertNext(response -> {
                    assertThat(response.fragments()).hasSize(1);
                    assertThat(response.fragments().get(0).title()).isEqualTo("Create payment API");
                    assertThat(response.fragments().get(0).content()).doesNotContain("All required fields present");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgeAnalysisFragment> savedFragmentCaptor =
                ArgumentCaptor.forClass(KnowledgeAnalysisFragment.class);
        verify(fragmentRepository, times(1)).save(savedFragmentCaptor.capture());
        assertThat(savedFragmentCaptor.getValue().getContent())
                .contains("POST /api/payments")
                .doesNotContain("All required fields present");
        verify(structureParser, never()).parse(any(), any(), any());
    }
}
