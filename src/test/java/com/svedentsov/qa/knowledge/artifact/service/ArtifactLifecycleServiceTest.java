package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactReview;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.dto.PublishArtifactRequest;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactCitationRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactReviewRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactLifecycleServiceTest {

    private static final String USERNAME = "qa-lead";

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private ArtifactReviewRepository reviewRepository;

    @Mock
    private ArtifactRunEventRepository eventRepository;

    @Mock
    private ArtifactCitationRepository citationRepository;

    @Mock
    private AgentTemplateRepository templateRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private ArtifactRunPreviewService previewService;

    @Mock
    private ArtifactRevisionService revisionService;

    private ArtifactLifecycleService service;
    private ArtifactJsonMapper jsonMapper;
    private ArtifactDtoMapper dtoMapper;

    @BeforeEach
    void setUp() {
        jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        dtoMapper = new ArtifactDtoMapper(jsonMapper);
        service = new ArtifactLifecycleService(
                runRepository,
                artifactRepository,
                reviewRepository,
                eventRepository,
                citationRepository,
                templateRepository,
                knowledgePageRepository,
                knowledgeBaseService,
                securityContextAccessor,
                jsonMapper,
                dtoMapper,
                previewService,
                revisionService
        );
    }

    @Test
    void publishWithApproveIfNeededApprovesAndPublishesKnowledgePage() {
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID sourcePageId = UUID.randomUUID();
        UUID publishedPageId = UUID.randomUUID();
        ArtifactRun run = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .qualityStatus(ArtifactRun.QUALITY_PASS)
                .qualityScore(0.93)
                .build();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .runId(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .title("Описание таблицы: payments")
                .status(Artifact.STATUS_DRAFT)
                .payloadJson(Json.of("{\"tableName\":\"payments\",\"columns\":[]}"))
                .renderedMarkdown("# Описание таблицы: payments")
                .createdBy(USERNAME)
                .build();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(sourcePageId)
                .spaceId(UUID.randomUUID())
                .title("Источник платежей")
                .build();
        KnowledgePage savedPage = KnowledgePage.builder()
                .id(publishedPageId)
                .spaceId(sourcePage.getSpaceId())
                .title("Опубликованная таблица платежей")
                .content("# Описание таблицы: payments")
                .artifactPayloadJson(artifact.getPayloadJson())
                .build();
        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .publishPolicyJson(Json.of("""
                        {
                          "target": "KNOWLEDGE_PAGE",
                          "requiresApproval": true,
                          "artifactTypePolicies": {
                            "TABLE_DESCRIPTION_PAGE": {
                              "allowApproveIfNeeded": true
                            }
                          }
                        }
                        """))
                .build();
        ArtifactRunPreviewResponse previewResponse = new ArtifactRunPreviewResponse(
                dtoMapper.toDto(run),
                dtoMapper.toDto(artifact),
                List.of(),
                List.of(),
                List.of()
        );

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)).thenReturn(Mono.just(artifact));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(reviewRepository.save(any(ArtifactReview.class))).thenAnswer(invocation -> {
            ArtifactReview review = invocation.getArgument(0);
            review.setId(UUID.randomUUID());
            return Mono.just(review);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });
        when(citationRepository.findByArtifactIdOrderByArtifactFieldPathAsc(artifactId)).thenReturn(Flux.just(
                ArtifactCitation.builder()
                        .artifactId(artifactId)
                        .sourcePageId(sourcePageId)
                        .build()
        ));
        when(knowledgePageRepository.findById(sourcePageId)).thenReturn(Mono.just(sourcePage));
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenReturn(Mono.just(savedPage));
        when(revisionService.snapshot(any(Artifact.class), eq(ArtifactRevision.CHANGE_PUBLISHED), eq(USERNAME), any()))
                .thenReturn(Mono.just(ArtifactRevision.builder().id(UUID.randomUUID()).artifactId(artifactId).build()));
        when(previewService.getPreview(runId)).thenReturn(Mono.just(previewResponse));

        StepVerifier.create(service.publish(runId, new PublishArtifactRequest(
                        null,
                        "Опубликованная таблица платежей",
                        true,
                        Map.of("source", "acceptance-test"))))
                .assertNext(response -> assertThat(response.artifact().id()).isEqualTo(artifactId))
                .verifyComplete();

        assertThat(artifact.getStatus()).isEqualTo(Artifact.STATUS_PUBLISHED);
        assertThat(artifact.getTargetKnowledgePageId()).isEqualTo(publishedPageId);
        assertThat(run.getStatus()).isEqualTo(ArtifactRun.STATUS_PUBLISHED);

        ArgumentCaptor<KnowledgePage> pageCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(knowledgeBaseService).savePage(pageCaptor.capture());
        assertThat(pageCaptor.getValue().getTitle()).isEqualTo("Опубликованная таблица платежей");
        assertThat(pageCaptor.getValue().getSourceFragmentType()).isEqualTo("ARTIFACT");
        assertThat(pageCaptor.getValue().getSourceFragmentId()).isEqualTo(artifactId.toString());

        ArgumentCaptor<ArtifactReview> reviewCaptor = ArgumentCaptor.forClass(ArtifactReview.class);
        verify(reviewRepository).save(reviewCaptor.capture());
        assertThat(reviewCaptor.getValue().getReviewStatus()).isEqualTo(ArtifactReview.STATUS_APPROVED);

        verify(eventRepository, atLeast(2)).save(any(ArtifactRunEvent.class));
        verify(revisionService).snapshot(any(Artifact.class), eq(ArtifactRevision.CHANGE_PUBLISHED), eq(USERNAME), any());
    }

    @Test
    void rejectStoresFeedbackAndMarksArtifactRejected() {
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        ArtifactRun run = ArtifactRun.builder()
                .id(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_NEEDS_REVIEW)
                .qualityStatus(ArtifactRun.QUALITY_REQUIRES_REVIEW)
                .build();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .runId(runId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .title("Описание таблицы: payments")
                .status(Artifact.STATUS_NEEDS_REVIEW)
                .payloadJson(Json.of("{\"tableName\":\"payments\"}"))
                .build();
        ArtifactRunPreviewResponse previewResponse = new ArtifactRunPreviewResponse(
                dtoMapper.toDto(run),
                dtoMapper.toDto(artifact),
                List.of(),
                List.of(),
                List.of()
        );

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)).thenReturn(Mono.just(artifact));
        when(artifactRepository.save(any(Artifact.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(reviewRepository.save(any(ArtifactReview.class))).thenAnswer(invocation -> {
            ArtifactReview review = invocation.getArgument(0);
            review.setId(UUID.randomUUID());
            return Mono.just(review);
        });
        when(eventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> {
            ArtifactRunEvent event = invocation.getArgument(0);
            event.setId(UUID.randomUUID());
            return Mono.just(event);
        });
        when(previewService.getPreview(runId)).thenReturn(Mono.just(previewResponse));

        StepVerifier.create(service.reject(runId, new ArtifactReviewRequest(
                        "Недостоверное описание колонок.",
                        Map.of("candidateForGoldenSet", true))))
                .assertNext(response -> assertThat(response.artifact().id()).isEqualTo(artifactId))
                .verifyComplete();

        assertThat(artifact.getStatus()).isEqualTo(Artifact.STATUS_REJECTED);
        assertThat(run.getStatus()).isEqualTo(ArtifactRun.STATUS_CANCELLED);

        ArgumentCaptor<ArtifactReview> reviewCaptor = ArgumentCaptor.forClass(ArtifactReview.class);
        verify(reviewRepository).save(reviewCaptor.capture());
        assertThat(reviewCaptor.getValue().getReviewStatus()).isEqualTo(ArtifactReview.STATUS_REJECTED);
        assertThat(reviewCaptor.getValue().getComment()).isEqualTo("Недостоверное описание колонок.");
        assertThat(jsonMapper.toMap(reviewCaptor.getValue().getMetadataJson()))
                .containsEntry("candidateForGoldenSet", true);

        ArgumentCaptor<ArtifactRunEvent> eventCaptor = ArgumentCaptor.forClass(ArtifactRunEvent.class);
        verify(eventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getStage()).isEqualTo("REVIEW_REJECTED");
    }

    @Test
    void publishRejectedArtifactIsBlockedEvenWithApproveIfNeeded() {
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        ArtifactRun run = ArtifactRun.builder()
                .id(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(ArtifactRun.STATUS_CANCELLED)
                .qualityStatus(ArtifactRun.QUALITY_PASS)
                .build();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .runId(runId)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .title("Описание таблицы: payments")
                .status(Artifact.STATUS_REJECTED)
                .payloadJson(Json.of("{\"tableName\":\"payments\"}"))
                .build();
        AgentTemplate template = AgentTemplate.builder()
                .id(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .publishPolicyJson(Json.of("""
                        {
                          "target": "KNOWLEDGE_PAGE",
                          "requiresApproval": true,
                          "allowApproveIfNeeded": true
                        }
                        """))
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)).thenReturn(Mono.just(artifact));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));

        StepVerifier.create(service.publish(runId, new PublishArtifactRequest(
                        null,
                        "Опубликованная таблица платежей",
                        true,
                        Map.of("source", "acceptance-test"))))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("нельзя согласовать или публиковать"))
                .verify();

        assertThat(artifact.getStatus()).isEqualTo(Artifact.STATUS_REJECTED);
        assertThat(run.getStatus()).isEqualTo(ArtifactRun.STATUS_CANCELLED);
        verify(reviewRepository, never()).save(any(ArtifactReview.class));
        verify(knowledgeBaseService, never()).savePage(any(KnowledgePage.class));
    }
}
