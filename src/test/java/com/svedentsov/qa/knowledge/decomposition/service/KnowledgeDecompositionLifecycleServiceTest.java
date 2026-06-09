package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunEventRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeDecompositionLifecycleServiceTest {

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
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    private KnowledgeDecompositionLifecycleService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeDecompositionLifecycleService(
                runRepository,
                eventRepository,
                fragmentRepository,
                knowledgePageRepository,
                fileMetadataRepository,
                knowledgeBaseService,
                securityContextAccessor,
                new ObjectMapper());
    }

    @Test
    void persistPreviewCreatesKnowledgePagesAndKeepsTraceability() {
        UUID runId = UUID.randomUUID();
        UUID sourcePageId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID savedPageId = UUID.randomUUID();

        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(sourcePageId)
                .spaceId(spaceId)
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .previewOnly(true)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .build();
        KnowledgeDecompositionRun finalRun = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(sourcePageId)
                .spaceId(spaceId)
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .previewOnly(true)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .approvedBy(USERNAME)
                .approvedAt(OffsetDateTime.now())
                .totalFragments(2)
                .createdCount(1)
                .updatedCount(0)
                .skippedCount(1)
                .errorCount(0)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(sourcePageId)
                .spaceId(spaceId)
                .title("Source analytics")
                .build();
        KnowledgeAnalysisFragment accepted = KnowledgeAnalysisFragment.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .sourcePageId(sourcePageId)
                .fragmentId("workflow-1")
                .fragmentType("WORKFLOW")
                .title("Approval workflow")
                .content("User can approve a request.")
                .sourcePath("1. Approval")
                .sourceOrder(1)
                .sourceSnippet("Original workflow snippet")
                .contentHash("hash-1")
                .testModelSource(true)
                .priority("P1")
                .confidence(0.91)
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_PENDING)
                .metadataJson(Json.of("{}"))
                .build();
        KnowledgeAnalysisFragment rejected = KnowledgeAnalysisFragment.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .sourcePageId(sourcePageId)
                .fragmentId("note-1")
                .fragmentType("REFERENCE")
                .title("Reference note")
                .content("Background only.")
                .sourceOrder(2)
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_REJECTED)
                .metadataJson(Json.of("{}"))
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run), Mono.just(finalRun));
        when(knowledgePageRepository.findById(sourcePageId)).thenReturn(Mono.just(sourcePage));
        when(runRepository.save(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(eventRepository.save(any(KnowledgeDecompositionRunEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)).thenReturn(Flux.just(accepted, rejected));
        when(knowledgePageRepository.findBySourcePageIdAndSourceFragmentId(sourcePageId, "workflow-1")).thenReturn(Mono.empty());
        when(knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(sourcePageId, "hash-1")).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage page = invocation.getArgument(0);
            page.setId(savedPageId);
            return Mono.just(page);
        });
        when(fragmentRepository.save(any(KnowledgeAnalysisFragment.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.updateResult(
                eq(runId),
                eq(KnowledgeDecompositionRun.STATUS_COMPLETED),
                eq(2),
                eq(1),
                eq(0),
                eq(1),
                eq(0),
                isNull())).thenReturn(Mono.just(1));

        StepVerifier.create(service.persistPreview(runId))
                .assertNext(dto -> {
                    assertThat(dto.id()).isEqualTo(runId);
                    assertThat(dto.approvedBy()).isEqualTo(USERNAME);
                    assertThat(dto.totalFragments()).isEqualTo(2);
                    assertThat(dto.createdCount()).isEqualTo(1);
                    assertThat(dto.skippedCount()).isEqualTo(1);
                    assertThat(dto.errorCount()).isZero();
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> pageCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(knowledgeBaseService).savePage(pageCaptor.capture());
        KnowledgePage savedPage = pageCaptor.getValue();
        assertThat(savedPage.getId()).isEqualTo(savedPageId);
        assertThat(savedPage.getSpaceId()).isEqualTo(spaceId);
        assertThat(savedPage.getSourcePageId()).isEqualTo(sourcePageId);
        assertThat(savedPage.getSourceFragmentId()).isEqualTo("workflow-1");
        assertThat(savedPage.getSourcePath()).isEqualTo("1. Approval");
        assertThat(savedPage.getSourceOrder()).isEqualTo(1);
        assertThat(savedPage.getSourceContentHash()).isEqualTo("hash-1");
        assertThat(savedPage.getDecompositionRunId()).isEqualTo(runId);
        assertThat(savedPage.getTestModelSource()).isTrue();
        assertThat(savedPage.getRequirementType()).isEqualTo("FUNCTIONAL");
        assertThat(savedPage.getRequirementPriority()).isEqualTo("HIGH");
        assertThat(savedPage.getClassificationConfidence()).isEqualTo(0.91);
        assertThat(savedPage.getContent()).contains("fragmentId: workflow-1");
        assertThat(savedPage.getContent()).contains("Original workflow snippet");

        ArgumentCaptor<KnowledgeAnalysisFragment> fragmentCaptor = ArgumentCaptor.forClass(KnowledgeAnalysisFragment.class);
        verify(fragmentRepository).save(fragmentCaptor.capture());
        assertThat(fragmentCaptor.getValue().getKnowledgePageId()).isEqualTo(savedPageId);
        assertThat(fragmentCaptor.getValue().getReviewStatus()).isEqualTo(KnowledgeAnalysisFragment.REVIEW_ACCEPTED);
    }
}
