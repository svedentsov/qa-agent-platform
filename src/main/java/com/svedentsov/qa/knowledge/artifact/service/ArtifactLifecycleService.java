package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactReview;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.dto.PublishArtifactRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpdateArtifactDraftRequest;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactCitationRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactReviewRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactLifecycleService {

    private static final String SOURCE_FRAGMENT_TYPE_ARTIFACT = "ARTIFACT";

    private final ArtifactRunRepository runRepository;
    private final ArtifactRepository artifactRepository;
    private final ArtifactReviewRepository reviewRepository;
    private final ArtifactRunEventRepository eventRepository;
    private final ArtifactCitationRepository citationRepository;
    private final AgentTemplateRepository templateRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeBaseService knowledgeBaseService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;
    private final ArtifactRunPreviewService previewService;
    private final ArtifactRevisionService revisionService;

    @Transactional
    public Mono<ArtifactRunPreviewResponse> approve(UUID runId, ArtifactReviewRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> approveContext(context, actor, request))
                        .then(Mono.defer(() -> previewService.getPreview(runId))));
    }

    @Transactional
    public Mono<ArtifactRunPreviewResponse> requestChanges(UUID runId, ArtifactReviewRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> {
                            context.artifact().setStatus(Artifact.STATUS_NEEDS_REVIEW);
                            context.run().setStatus(ArtifactRun.STATUS_NEEDS_REVIEW);
                            return Mono.when(
                                            artifactRepository.save(context.artifact()),
                                            runRepository.save(context.run()),
                                            saveReview(context, ArtifactReview.STATUS_NEEDS_CHANGES, actor, request),
                                            saveEvent(runId, "REVIEW_NEEDS_CHANGES", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Запрошены правки артефакта.", Map.of("reviewer", actor))
                                    )
                                    .then();
                        })
                        .then(Mono.defer(() -> previewService.getPreview(runId))));
    }

    @Transactional
    public Mono<ArtifactRunPreviewResponse> reject(UUID runId, ArtifactReviewRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> {
                            context.artifact().setStatus(Artifact.STATUS_REJECTED);
                            context.run().setStatus(ArtifactRun.STATUS_CANCELLED);
                            context.run().setCompletedAt(OffsetDateTime.now());
                            return Mono.when(
                                            artifactRepository.save(context.artifact()),
                                            runRepository.save(context.run()),
                                            saveReview(context, ArtifactReview.STATUS_REJECTED, actor, request),
                                            saveEvent(runId, "REVIEW_REJECTED", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Артефакт отклонен.", Map.of("reviewer", actor))
                                    )
                                    .then();
                        })
                        .then(Mono.defer(() -> previewService.getPreview(runId))));
    }

    @Transactional
    public Mono<ArtifactRunPreviewResponse> updateDraft(UUID runId, UpdateArtifactDraftRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> {
                            ensureArtifactEditable(context.artifact());
                            Artifact artifact = context.artifact();
                            ArtifactRun run = context.run();
                            if (request != null && hasText(request.title())) {
                                artifact.setTitle(request.title().trim());
                            }
                            if (request != null && request.payload() != null) {
                                artifact.setPayloadJson(jsonMapper.toJson(request.payload()));
                            }
                            if (request != null && request.renderedMarkdown() != null) {
                                artifact.setRenderedMarkdown(request.renderedMarkdown());
                            }
                            artifact.setStatus(Artifact.STATUS_DRAFT);
                            run.setStatus(ArtifactRun.STATUS_RUNNING);
                            run.setCompletedAt(null);
                            return runRepository.save(run)
                                    .flatMap(savedRun -> artifactRepository.save(artifact)
                                            .flatMap(savedArtifact -> revisionService.snapshot(savedArtifact,
                                                            ArtifactRevision.CHANGE_MANUAL_EDIT,
                                                            actor,
                                                            request == null ? null : request.changeDescription())
                                                    .then(saveEvent(runId, "MANUAL_EDIT", ArtifactRunEvent.STATUS_COMPLETED,
                                                            "Черновик артефакта изменен вручную.", Map.of("editor", actor)))
                                                    .then(previewService.revalidateArtifact(savedRun, savedArtifact))));
                        }));
    }

    @Transactional
    public Mono<ArtifactRunPreviewResponse> cancel(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> {
                            if (ArtifactRun.STATUS_PUBLISHED.equals(context.run().getStatus())) {
                                return Mono.error(new IllegalStateException("Опубликованные запуски артефактов нельзя отменить."));
                            }
                            context.run().setStatus(ArtifactRun.STATUS_CANCELLED);
                            context.run().setCompletedAt(OffsetDateTime.now());
                            if (!Artifact.STATUS_PUBLISHED.equals(context.artifact().getStatus())) {
                                context.artifact().setStatus(Artifact.STATUS_DEPRECATED);
                            }
                            return Mono.when(
                                            runRepository.save(context.run()),
                                            artifactRepository.save(context.artifact()),
                                            saveEvent(runId, "CANCELLED", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Запуск артефактного агента отменен.", Map.of("actor", actor))
                                    )
                                    .then();
                        })
                        .then(Mono.defer(() -> previewService.getPreview(runId))));
    }

    @Transactional
    public Mono<ArtifactRunPreviewResponse> publish(UUID runId, PublishArtifactRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> loadRunArtifact(runId)
                        .flatMap(context -> loadPublishPolicy(context)
                                .flatMap(policy -> ensureApprovedForPublish(context, actor, request, policy))
                                .flatMap(this::publishContext))
                        .then(Mono.defer(() -> previewService.getPreview(runId))));
    }

    public Flux<ArtifactReviewDto> listReviews(UUID runId) {
        return reviewRepository.findByRunIdOrderByCreatedAtAsc(runId)
                .map(dtoMapper::toDto);
    }

    private Mono<RunArtifact> ensureApprovedForPublish(
            RunArtifact context,
            String actor,
            PublishArtifactRequest request,
        Map<String, Object> publishPolicy) {

        ensurePublishTargetSupported(publishPolicy);
        ensurePublishableState(context);
        boolean requiresApproval = booleanPolicy(publishPolicy, "requiresApproval", true);
        boolean allowApproveIfNeeded = booleanPolicy(publishPolicy, "allowApproveIfNeeded", true);

        if (!requiresApproval) {
            ensureQualityAllowsApproval(context.run());
            return Mono.just(context.withPublishRequest(request));
        }
        if (Artifact.STATUS_APPROVED.equals(context.artifact().getStatus())
                && ArtifactRun.STATUS_APPROVED.equals(context.run().getStatus())) {
            return Mono.just(context.withPublishRequest(request));
        }
        if (request != null && Boolean.TRUE.equals(request.approveIfNeeded())) {
            if (!allowApproveIfNeeded) {
                return Mono.error(new IllegalStateException("Политика публикации запрещает автоматическое согласование."));
            }
            ArtifactReviewRequest reviewRequest = new ArtifactReviewRequest(
                    "Автоматически согласовано при публикации.",
                    request.metadata()
            );
            return approveContext(context, actor, reviewRequest)
                    .thenReturn(context.withPublishRequest(request));
        }
        return Mono.error(new IllegalStateException("Перед публикацией артефакт должен быть согласован."));
    }

    private Mono<Map<String, Object>> loadPublishPolicy(RunArtifact context) {
        if (context.run().getTemplateId() == null) {
            return Mono.just(Map.of());
        }
        return templateRepository.findById(context.run().getTemplateId())
                .map(template -> publishPolicyForArtifactType(template, context.artifact().getArtifactType()))
                .defaultIfEmpty(Map.of());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> publishPolicyForArtifactType(AgentTemplate template, String artifactType) {
        Map<String, Object> policy = new LinkedHashMap<>(jsonMapper.toMap(template.getPublishPolicyJson()));
        Object rawPolicies = policy.get("artifactTypePolicies");
        if (rawPolicies instanceof Map<?, ?> policiesByType) {
            Object rawTypePolicy = policiesByType.get(artifactType);
            if (rawTypePolicy instanceof Map<?, ?> typePolicy) {
                typePolicy.forEach((key, value) -> policy.put(String.valueOf(key), value));
            }
        }
        return policy;
    }

    private void ensurePublishTargetSupported(Map<String, Object> publishPolicy) {
        String target = valueAsString(publishPolicy.get("target"), "KNOWLEDGE_PAGE");
        if (!"KNOWLEDGE_PAGE".equalsIgnoreCase(target)) {
            throw new IllegalStateException("Неподдерживаемая цель публикации артефакта: " + target);
        }
    }

    private boolean booleanPolicy(Map<String, Object> policy, String key, boolean fallback) {
        Object raw = policy.get(key);
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw == null || !hasText(String.valueOf(raw))) {
            return fallback;
        }
        return Boolean.parseBoolean(String.valueOf(raw));
    }

    private Mono<RunArtifact> approveContext(RunArtifact context, String actor, ArtifactReviewRequest request) {
        ensurePublishableState(context);
        ensureQualityAllowsApproval(context.run());
        context.artifact().setStatus(Artifact.STATUS_APPROVED);
        context.run().setStatus(ArtifactRun.STATUS_APPROVED);
        context.run().setCompletedAt(OffsetDateTime.now());
        return Mono.when(
                        artifactRepository.save(context.artifact()),
                        runRepository.save(context.run()),
                        saveReview(context, ArtifactReview.STATUS_APPROVED, actor, request),
                        saveEvent(context.run().getId(), "REVIEW_APPROVED", ArtifactRunEvent.STATUS_COMPLETED,
                                "Артефакт согласован.", Map.of("reviewer", actor))
                )
                .thenReturn(context);
    }

    private Mono<RunArtifact> publishContext(RunArtifact context) {
        Artifact artifact = context.artifact();
        ArtifactRun run = context.run();
        PublishArtifactRequest request = context.publishRequest();

        return loadSourcePage(artifact)
                .defaultIfEmpty(KnowledgePage.builder().build())
                .flatMap(sourcePage -> {
                    KnowledgePage page = KnowledgePage.builder()
                            .id(request == null ? null : request.targetKnowledgePageId())
                            .title(publishTitle(artifact, request))
                            .content(publishContent(artifact))
                            .spaceId(sourcePage.getSpaceId())
                            .sourcePageId(sourcePage.getId())
                            .sourceFragmentType(SOURCE_FRAGMENT_TYPE_ARTIFACT)
                            .sourceFragmentId(artifact.getId().toString())
                            .sourcePath("Артефактный агент / " + artifact.getTitle())
                            .sourceOrder(0)
                            .testModelSource(false)
                            .artifactPayloadJson(artifact.getPayloadJson())
                            .changeDescription("Опубликовано из запуска артефактного агента " + run.getId())
                            .build();
                    return knowledgeBaseService.savePage(page);
                })
                .flatMap(savedPage -> {
                    artifact.setStatus(Artifact.STATUS_PUBLISHED);
                    artifact.setTargetKnowledgePageId(savedPage.getId());
                    run.setStatus(ArtifactRun.STATUS_PUBLISHED);
                    run.setCompletedAt(OffsetDateTime.now());
                    return Mono.when(
                                    artifactRepository.save(artifact)
                                            .flatMap(savedArtifact -> revisionService.snapshot(savedArtifact,
                                            ArtifactRevision.CHANGE_PUBLISHED,
                                            savedArtifact.getCreatedBy(),
                                            "Опубликовано как страница базы знаний " + savedPage.getId())
                                                    .thenReturn(savedArtifact)),
                                    runRepository.save(run),
                                    saveEvent(run.getId(), "PUBLISHED", ArtifactRunEvent.STATUS_COMPLETED,
                                            "Артефакт опубликован как страница базы знаний.", Map.of(
                                                    "artifactId", artifact.getId().toString(),
                                                    "knowledgePageId", savedPage.getId().toString()
                                            ))
                            )
                            .thenReturn(context);
                });
    }

    private Mono<RunArtifact> loadRunArtifact(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск артефактного агента не найден: " + runId)))
                .flatMap(run -> artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Артефакт для запуска не найден: " + runId)))
                        .map(artifact -> new RunArtifact(run, artifact, null)));
    }

    private Mono<KnowledgePage> loadSourcePage(Artifact artifact) {
        return citationRepository.findByArtifactIdOrderByArtifactFieldPathAsc(artifact.getId())
                .map(ArtifactCitation::getSourcePageId)
                .filter(Objects::nonNull)
                .next()
                .flatMap(knowledgePageRepository::findById);
    }

    private Mono<ArtifactReview> saveReview(
            RunArtifact context,
            String status,
            String reviewer,
            ArtifactReviewRequest request) {

        return reviewRepository.save(ArtifactReview.builder()
                .artifactId(context.artifact().getId())
                .runId(context.run().getId())
                .reviewStatus(status)
                .reviewer(reviewer)
                .comment(request == null ? null : request.comment())
                .metadataJson(jsonMapper.toJson(request == null || request.metadata() == null
                        ? Map.of()
                        : request.metadata()))
                .build());
    }

    private Mono<ArtifactRunEvent> saveEvent(
            UUID runId,
            String stage,
            String status,
            String message,
            Map<String, Object> payload) {

        return eventRepository.save(ArtifactRunEvent.builder()
                .runId(runId)
                .stage(stage)
                .status(status)
                .message(message)
                .payloadJson(jsonMapper.toJson(payload == null ? Map.of() : payload))
                .build());
    }

    private void ensureQualityAllowsApproval(ArtifactRun run) {
        if (ArtifactRun.QUALITY_FAIL.equals(run.getQualityStatus())) {
            throw new IllegalStateException("Нельзя согласовать артефакт с проваленным гейтом качества.");
        }
    }

    private void ensurePublishableState(RunArtifact context) {
        if (Artifact.STATUS_REJECTED.equals(context.artifact().getStatus())
                || Artifact.STATUS_DEPRECATED.equals(context.artifact().getStatus())
                || ArtifactRun.STATUS_CANCELLED.equals(context.run().getStatus())) {
            throw new IllegalStateException("Отклоненные или отмененные запуски артефактов нельзя согласовать или публиковать.");
        }
    }

    private void ensureArtifactEditable(Artifact artifact) {
        if (Artifact.STATUS_PUBLISHED.equals(artifact.getStatus())
                || Artifact.STATUS_REJECTED.equals(artifact.getStatus())
                || Artifact.STATUS_DEPRECATED.equals(artifact.getStatus())) {
            throw new IllegalStateException("Редактировать можно только черновики, артефакты на ревью или согласованные артефакты.");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String valueAsString(Object value, String fallback) {
        return value == null || !hasText(String.valueOf(value)) ? fallback : String.valueOf(value).trim();
    }

    private String publishTitle(Artifact artifact, PublishArtifactRequest request) {
        if (request != null && request.title() != null && !request.title().isBlank()) {
            return request.title().trim();
        }
        return artifact.getTitle();
    }

    private String publishContent(Artifact artifact) {
        if (artifact.getRenderedMarkdown() != null && !artifact.getRenderedMarkdown().isBlank()) {
            return artifact.getRenderedMarkdown();
        }
        return "```json\n" + artifact.getPayloadJson().asString() + "\n```";
    }

    private record RunArtifact(
            ArtifactRun run,
            Artifact artifact,
            PublishArtifactRequest publishRequest
    ) {
        RunArtifact withPublishRequest(PublishArtifactRequest request) {
            return new RunArtifact(run, artifact, request);
        }
    }
}
