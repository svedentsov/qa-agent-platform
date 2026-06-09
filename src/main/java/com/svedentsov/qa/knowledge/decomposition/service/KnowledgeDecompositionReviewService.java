package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.dto.BulkReviewKnowledgeAnalysisFragmentsRequest;
import com.svedentsov.qa.knowledge.analysis.dto.MergeKnowledgeAnalysisFragmentsRequest;
import com.svedentsov.qa.knowledge.analysis.dto.SplitKnowledgeAnalysisFragmentRequest;
import com.svedentsov.qa.knowledge.analysis.dto.UpdateKnowledgeAnalysisFragmentReviewRequest;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunEventRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionReviewService {

    private static final Set<String> REVIEW_STATUSES = Set.of(
            KnowledgeAnalysisFragment.REVIEW_PENDING,
            KnowledgeAnalysisFragment.REVIEW_ACCEPTED,
            KnowledgeAnalysisFragment.REVIEW_REJECTED,
            KnowledgeAnalysisFragment.REVIEW_NEEDS_CHANGES
    );

    private final KnowledgeDecompositionRunRepository runRepository;
    private final KnowledgeDecompositionRunEventRepository eventRepository;
    private final KnowledgeAnalysisFragmentRepository fragmentRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgeDecompositionPreviewService previewService;
    private final KnowledgeAnalysisFragmentRelationService relationService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<KnowledgeDecompositionPreviewResponse> updateFragment(
            UUID runId,
            UUID fragmentId,
            UpdateKnowledgeAnalysisFragmentReviewRequest request) {

        return loadAllowedRun(runId)
                .flatMap(context -> fragmentRepository.findById(fragmentId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Фрагмент декомпозиции не найден: " + fragmentId)))
                        .flatMap(fragment -> {
                            if (!runId.equals(fragment.getRunId())) {
                                return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Фрагмент не относится к запуску."));
                            }
                            applyPatch(fragment, request, context.userName());
                            return fragmentRepository.save(fragment)
                                    .flatMap(saved -> recordEvent(context.run(), "FRAGMENT_REVIEWED", "COMPLETED",
                                            "Фрагмент предпросмотра обновлен на ревью",
                                            Map.of(
                                                    "fragmentId", saved.getId().toString(),
                                                    "sourceFragmentId", safe(saved.getFragmentId()),
                                                    "reviewStatus", safe(saved.getReviewStatus()),
                                                    "reviewedBy", context.userName()
                                            ))
                                            .thenReturn(saved));
                        }))
                .then(previewService.getRunPreview(runId));
    }

    public Mono<KnowledgeDecompositionPreviewResponse> mergeFragments(
            UUID runId,
            MergeKnowledgeAnalysisFragmentsRequest request) {

        List<UUID> ids = request == null || request.fragmentIds() == null
                ? List.of()
                : request.fragmentIds().stream().distinct().toList();
        if (ids.size() < 2) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для объединения нужно выбрать минимум два фрагмента."));
        }
        String reviewStatus = normalizeReviewStatus(request == null ? null : request.reviewStatus());

        return loadAllowedRun(runId)
                .flatMap(context -> fragmentRepository.findAllById(ids)
                        .collectList()
                        .flatMap(fragments -> {
                            if (fragments.size() != ids.size()) {
                                return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Не все фрагменты найдены."));
                            }
                            if (fragments.stream().anyMatch(fragment -> !runId.equals(fragment.getRunId()))) {
                                return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Фрагменты не относятся к запуску."));
                            }
                            List<KnowledgeAnalysisFragment> ordered = fragments.stream()
                                    .sorted(Comparator.comparing(fragment -> ids.indexOf(fragment.getId())))
                                    .toList();
                            KnowledgeAnalysisFragment target = ordered.get(0);
                            List<KnowledgeAnalysisFragment> mergedSources = ordered.subList(1, ordered.size());
                            applyMerge(target, ordered, request, reviewStatus, context.userName());

                            return fragmentRepository.save(target)
                                    .thenMany(Flux.fromIterable(mergedSources)
                                            .concatMap(fragment -> {
                                                fragment.setReviewStatus(KnowledgeAnalysisFragment.REVIEW_REJECTED);
                                                fragment.setTestModelSource(false);
                                                fragment.setMetadataJson(Json.of(toJson(mergeSourceMetadata(
                                                        fragment,
                                                        target,
                                                        request.reviewComment(),
                                                        context.userName()))));
                                                return fragmentRepository.save(fragment);
                                            }))
                                    .then(recordEvent(context.run(), "FRAGMENT_MERGED", "COMPLETED",
                                            "Preview-фрагменты объединены",
                                            Map.of(
                                                    "targetFragmentId", target.getId().toString(),
                                                    "mergedFragmentIds", mergedSources.stream().map(item -> item.getId().toString()).toList(),
                                                    "reviewedBy", context.userName()
                                            )));
                        }))
                .then(relationService.rebuildRelations(runId))
                .then(previewService.getRunPreview(runId));
    }

    public Mono<KnowledgeDecompositionPreviewResponse> splitFragment(
            UUID runId,
            UUID fragmentId,
            SplitKnowledgeAnalysisFragmentRequest request) {

        List<SplitKnowledgeAnalysisFragmentRequest.SplitPart> parts = request == null || request.parts() == null
                ? List.of()
                : request.parts().stream()
                .filter(part -> hasText(part.title()) || hasText(part.content()))
                .toList();
        if (parts.size() < 2) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для разделения нужно передать минимум две части."));
        }
        String reviewStatus = normalizeReviewStatus(request.reviewStatus());

        return loadAllowedRun(runId)
                .flatMap(context -> fragmentRepository.findById(fragmentId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Фрагмент декомпозиции не найден: " + fragmentId)))
                        .flatMap(original -> {
                            if (!runId.equals(original.getRunId())) {
                                return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Фрагмент не относится к запуску."));
                            }
                            SplitKnowledgeAnalysisFragmentRequest.SplitPart firstPart = parts.get(0);
                            applySplitPart(original, firstPart, 1, reviewStatus, request.reviewComment(), context.userName(), original.getFragmentId());

                            List<KnowledgeAnalysisFragment> newFragments = new java.util.ArrayList<>();
                            for (int i = 1; i < parts.size(); i++) {
                                newFragments.add(newSplitFragment(original, parts.get(i), i + 1, reviewStatus,
                                        request.reviewComment(), context.userName()));
                            }

                            return fragmentRepository.save(original)
                                    .thenMany(Flux.fromIterable(newFragments).concatMap(fragmentRepository::save))
                                    .then(recordEvent(context.run(), "FRAGMENT_SPLIT", "COMPLETED",
                                            "Preview-фрагмент разделен на несколько частей",
                                            Map.of(
                                                    "sourceFragmentId", original.getId().toString(),
                                                    "partCount", parts.size(),
                                                    "reviewedBy", context.userName()
                                            )));
                        }))
                .then(relationService.rebuildRelations(runId))
                .then(previewService.getRunPreview(runId));
    }

    public Mono<KnowledgeDecompositionPreviewResponse> bulkReview(
            UUID runId,
            BulkReviewKnowledgeAnalysisFragmentsRequest request) {

        String reviewStatus = normalizeReviewStatus(request == null ? null : request.reviewStatus());
        List<UUID> requestedIds = request == null ? List.of() : nullToEmpty(request.fragmentIds());
        String comment = request == null ? null : request.reviewComment();
        UUID categoryId = request == null ? null : request.categoryId();
        String categoryKey = request == null ? null : request.categoryKey();
        String fragmentType = request == null ? null : request.fragmentType();
        String priority = request == null ? null : request.priority();
        Boolean testModelSource = request == null ? null : request.testModelSource();

        return loadAllowedRun(runId)
                .flatMap(context -> fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)
                        .filter(fragment -> requestedIds.isEmpty() || requestedIds.contains(fragment.getId()))
                        .collectList()
                        .flatMap(fragments -> Flux.fromIterable(fragments)
                                .concatMap(fragment -> {
                                    fragment.setReviewStatus(reviewStatus);
                                    if (categoryId != null) {
                                        fragment.setCategoryId(categoryId);
                                    }
                                    if (categoryKey != null) {
                                        fragment.setCategoryKey(blankToNull(categoryKey));
                                    }
                                    if (hasText(fragmentType)) {
                                        fragment.setFragmentType(fragmentType.trim().toUpperCase(java.util.Locale.ROOT));
                                    }
                                    if (priority != null) {
                                        fragment.setPriority(blankToNull(priority));
                                    }
                                    if (testModelSource != null) {
                                        fragment.setTestModelSource(testModelSource);
                                    }
                                    fragment.setMetadataJson(Json.of(toJson(reviewMetadata(fragment, comment, context.userName()))));
                                    return fragmentRepository.save(fragment);
                                })
                                .count()
                                .flatMap(updatedCount -> recordEvent(context.run(), "FRAGMENT_BULK_REVIEWED", "COMPLETED",
                                        "Массовое ревью фрагментов предпросмотра выполнено",
                                        Map.of(
                                                "reviewStatus", reviewStatus,
                                                "categoryKey", categoryKey == null ? "" : categoryKey,
                                                "updatedCount", updatedCount,
                                                "reviewedBy", context.userName()
                                        )))))
                .then(previewService.getRunPreview(runId));
    }

    private void applyPatch(
            KnowledgeAnalysisFragment fragment,
            UpdateKnowledgeAnalysisFragmentReviewRequest request,
            String userName) {

        if (request == null) {
            return;
        }
        if (request.reviewStatus() != null) {
            fragment.setReviewStatus(normalizeReviewStatus(request.reviewStatus()));
        }
        if (hasText(request.title())) {
            fragment.setTitle(request.title().trim());
        }
        if (hasText(request.content())) {
            fragment.setContent(request.content().trim());
        }
        if (request.sourceSnippet() != null) {
            fragment.setSourceSnippet(blankToNull(request.sourceSnippet()));
        }
        if (request.sourcePath() != null) {
            fragment.setSourcePath(blankToNull(request.sourcePath()));
        }
        if (hasText(request.fragmentType())) {
            fragment.setFragmentType(request.fragmentType().trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (request.categoryId() != null) {
            fragment.setCategoryId(request.categoryId());
        }
        if (request.categoryKey() != null) {
            fragment.setCategoryKey(normalizeCategoryKey(request.categoryKey()));
        }
        if (request.artifactPayload() != null) {
            fragment.setArtifactPayloadJson(Json.of(toJson(request.artifactPayload())));
        }
        if (hasText(request.priority())) {
            fragment.setPriority(request.priority().trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (request.testModelSource() != null) {
            fragment.setTestModelSource(request.testModelSource());
        }
        if (request.confidence() != null) {
            fragment.setConfidence(score(request.confidence()));
        }
        if (request.testabilityScore() != null) {
            fragment.setTestabilityScore(score(request.testabilityScore()));
        }
        if (request.riskScore() != null) {
            fragment.setRiskScore(score(request.riskScore()));
        }
        fragment.setMetadataJson(Json.of(toJson(reviewMetadata(fragment, request.reviewComment(), userName))));
    }

    private Map<String, Object> reviewMetadata(
            KnowledgeAnalysisFragment fragment,
            String comment,
            String userName) {

        Map<String, Object> metadata = new LinkedHashMap<>(mapFromJson(fragment.getMetadataJson()));
        if (hasText(fragment.getCategoryKey())) {
            metadata.put("categoryKey", fragment.getCategoryKey());
        }
        Map<String, Object> artifactPayload = mapFromJson(fragment.getArtifactPayloadJson());
        if (!artifactPayload.isEmpty()) {
            metadata.put("artifactPayload", artifactPayload);
        }
        metadata.put("review", Map.of(
                "status", safe(fragment.getReviewStatus()),
                "reviewedBy", userName,
                "reviewedAt", OffsetDateTime.now().toString(),
                "comment", comment == null ? "" : comment.trim()
        ));
        return metadata;
    }

    private void applyMerge(
            KnowledgeAnalysisFragment target,
            List<KnowledgeAnalysisFragment> fragments,
            MergeKnowledgeAnalysisFragmentsRequest request,
            String reviewStatus,
            String userName) {

        String mergedTitle = hasText(request.title())
                ? request.title().trim()
                : fragments.stream().map(KnowledgeAnalysisFragment::getTitle).filter(this::hasText).collect(Collectors.joining(" + "));
        String mergedContent = hasText(request.content())
                ? request.content().trim()
                : fragments.stream()
                .map(fragment -> "## " + nullToUntitled(fragment.getTitle()) + "\n\n" + nullToBlank(fragment.getContent()))
                .collect(Collectors.joining("\n\n"));
        String mergedSourcePath = fragments.stream()
                .map(KnowledgeAnalysisFragment::getSourcePath)
                .filter(this::hasText)
                .distinct()
                .collect(Collectors.joining(" | "));
        String mergedSnippet = fragments.stream()
                .map(KnowledgeAnalysisFragment::getSourceSnippet)
                .filter(this::hasText)
                .collect(Collectors.joining("\n\n---\n\n"));

        target.setTitle(mergedTitle);
        target.setContent(mergedContent);
        target.setSourcePath(blankToNull(mergedSourcePath));
        target.setSourceSnippet(blankToNull(mergedSnippet));
        target.setCategoryId(request.categoryId() == null ? firstCategoryId(fragments) : request.categoryId());
        target.setCategoryKey(hasText(request.categoryKey()) ? normalizeCategoryKey(request.categoryKey()) : firstCategoryKey(fragments));
        target.setArtifactPayloadJson(Json.of(toJson(request.artifactPayload() == null
                ? firstArtifactPayload(fragments)
                : request.artifactPayload())));
        target.setSourceOrder(fragments.stream()
                .map(KnowledgeAnalysisFragment::getSourceOrder)
                .filter(java.util.Objects::nonNull)
                .min(Integer::compareTo)
                .orElse(target.getSourceOrder()));
        target.setConfidence(average(fragments.stream().map(KnowledgeAnalysisFragment::getConfidence).toList()));
        target.setTestabilityScore(minScore(fragments.stream().map(KnowledgeAnalysisFragment::getTestabilityScore).toList()));
        target.setRiskScore(maxScore(fragments.stream().map(KnowledgeAnalysisFragment::getRiskScore).toList()));
        target.setReviewStatus(reviewStatus);
        target.setTestModelSource(true);
        target.setContentHash(sha256(mergedContent));
        target.setMetadataJson(Json.of(toJson(mergeTargetMetadata(target, fragments, request.reviewComment(), userName))));
    }

    private void applySplitPart(
            KnowledgeAnalysisFragment fragment,
            SplitKnowledgeAnalysisFragmentRequest.SplitPart part,
            int partNumber,
            String reviewStatus,
            String comment,
            String userName,
            String sourceFragmentKey) {

        fragment.setTitle(hasText(part.title()) ? part.title().trim() : nullToUntitled(fragment.getTitle()) + " / часть " + partNumber);
        fragment.setContent(hasText(part.content()) ? part.content().trim() : nullToBlank(fragment.getContent()));
        fragment.setSourceSnippet(part.sourceSnippet() != null ? blankToNull(part.sourceSnippet()) : fragment.getSourceSnippet());
        fragment.setSourcePath(part.sourcePath() != null ? blankToNull(part.sourcePath()) : fragment.getSourcePath());
        if (hasText(part.fragmentType())) {
            fragment.setFragmentType(part.fragmentType().trim().toUpperCase(Locale.ROOT));
        }
        if (part.categoryId() != null) {
            fragment.setCategoryId(part.categoryId());
        }
        if (part.categoryKey() != null) {
            fragment.setCategoryKey(normalizeCategoryKey(part.categoryKey()));
        }
        if (part.artifactPayload() != null) {
            fragment.setArtifactPayloadJson(Json.of(toJson(part.artifactPayload())));
        }
        if (hasText(part.priority())) {
            fragment.setPriority(part.priority().trim().toUpperCase(Locale.ROOT));
        }
        fragment.setReviewStatus(reviewStatus);
        fragment.setContentHash(sha256(fragment.getContent()));
        fragment.setMetadataJson(Json.of(toJson(splitMetadata(fragment, sourceFragmentKey, partNumber, comment, userName))));
    }

    private KnowledgeAnalysisFragment newSplitFragment(
            KnowledgeAnalysisFragment original,
            SplitKnowledgeAnalysisFragmentRequest.SplitPart part,
            int partNumber,
            String reviewStatus,
            String comment,
            String userName) {

        KnowledgeAnalysisFragment fragment = KnowledgeAnalysisFragment.builder()
                .runId(original.getRunId())
                .knowledgePageId(null)
                .sourcePageId(original.getSourcePageId())
                .sourceFileId(original.getSourceFileId())
                .categoryId(part.categoryId() == null ? original.getCategoryId() : part.categoryId())
                .fragmentId(uniquePartId(original.getFragmentId(), partNumber))
                .categoryKey(part.categoryKey() == null ? original.getCategoryKey() : normalizeCategoryKey(part.categoryKey()))
                .fragmentType(hasText(part.fragmentType()) ? part.fragmentType().trim().toUpperCase(Locale.ROOT) : original.getFragmentType())
                .title(hasText(part.title()) ? part.title().trim() : nullToUntitled(original.getTitle()) + " / часть " + partNumber)
                .content(hasText(part.content()) ? part.content().trim() : nullToBlank(original.getContent()))
                .sourcePath(part.sourcePath() != null ? blankToNull(part.sourcePath()) : original.getSourcePath())
                .sourceOrder(original.getSourceOrder() == null ? partNumber : original.getSourceOrder() + partNumber)
                .sourceSnippet(part.sourceSnippet() != null ? blankToNull(part.sourceSnippet()) : original.getSourceSnippet())
                .testModelSource(original.getTestModelSource())
                .priority(hasText(part.priority()) ? part.priority().trim().toUpperCase(Locale.ROOT) : original.getPriority())
                .confidence(original.getConfidence())
                .testabilityScore(original.getTestabilityScore())
                .riskScore(original.getRiskScore())
                .reviewStatus(reviewStatus)
                .artifactPayloadJson(Json.of(toJson(part.artifactPayload() == null
                        ? mapFromJson(original.getArtifactPayloadJson())
                        : part.artifactPayload())))
                .build();
        fragment.setContentHash(sha256(fragment.getContent()));
        fragment.setMetadataJson(Json.of(toJson(splitMetadata(fragment, original.getFragmentId(), partNumber, comment, userName))));
        return fragment;
    }

    private Map<String, Object> mergeTargetMetadata(
            KnowledgeAnalysisFragment target,
            List<KnowledgeAnalysisFragment> fragments,
            String comment,
            String userName) {

        Map<String, Object> metadata = new LinkedHashMap<>(reviewMetadata(target, comment, userName));
        metadata.put("merge", Map.of(
                "role", "target",
                "mergedAt", OffsetDateTime.now().toString(),
                "mergedBy", userName,
                "sourceFragmentIds", fragments.stream().map(item -> item.getId().toString()).toList(),
                "sourceFragmentKeys", fragments.stream().map(KnowledgeAnalysisFragment::getFragmentId).toList()
        ));
        return metadata;
    }

    private Map<String, Object> mergeSourceMetadata(
            KnowledgeAnalysisFragment source,
            KnowledgeAnalysisFragment target,
            String comment,
            String userName) {

        Map<String, Object> metadata = new LinkedHashMap<>(reviewMetadata(source, comment, userName));
        metadata.put("merge", Map.of(
                "role", "source",
                "mergedIntoFragmentId", target.getId().toString(),
                "mergedIntoFragmentKey", target.getFragmentId(),
                "mergedAt", OffsetDateTime.now().toString(),
                "mergedBy", userName
        ));
        return metadata;
    }

    private Map<String, Object> splitMetadata(
            KnowledgeAnalysisFragment fragment,
            String sourceFragmentKey,
            int partNumber,
            String comment,
            String userName) {

        Map<String, Object> metadata = new LinkedHashMap<>(reviewMetadata(fragment, comment, userName));
        metadata.put("split", Map.of(
                "sourceFragmentKey", sourceFragmentKey == null ? "" : sourceFragmentKey,
                "partNumber", partNumber,
                "splitAt", OffsetDateTime.now().toString(),
                "splitBy", userName
        ));
        return metadata;
    }

    private Mono<RunContext> loadAllowedRun(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(new RunContext(run, userName))));
    }

    private Mono<Void> validateRunSource(KnowledgeDecompositionRun run, String userName) {
        String sourceType = run.getSourceType() == null
                ? KnowledgeDecompositionRun.SOURCE_TYPE_FILE
                : run.getSourceType();
        UUID sourceId = run.getSourceId() == null ? run.getFileId() : run.getSourceId();
        if (sourceId == null) {
            return Mono.error(new ResourceNotFoundException("Источник запуска декомпозиции не найден."));
        }
        if (KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(sourceType)) {
            return loadAllowedPage(sourceId, run.getSpaceId()).then();
        }
        return loadAllowedFile(sourceId, run.getSpaceId(), userName).then();
    }

    private Mono<KnowledgePage> loadAllowedPage(UUID pageId, UUID requestedSpaceId) {
        return knowledgePageRepository.findById(pageId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Страница базы знаний не найдена: " + pageId)))
                .flatMap(page -> {
                    if (requestedSpaceId != null && !requestedSpaceId.equals(page.getSpaceId())) {
                        return Mono.error(new AccessDeniedException("Страница относится к другому пространству знаний."));
                    }
                    return Mono.just(page);
                });
    }

    private Mono<FileMetadata> loadAllowedFile(UUID fileId, UUID requestedSpaceId, String userName) {
        return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Файл не найден: " + fileId)))
                .flatMap(file -> {
                    if (!userName.equals(file.getUserName())) {
                        return Mono.error(new AccessDeniedException("Файл принадлежит другому пользователю."));
                    }
                    if (requestedSpaceId != null && !requestedSpaceId.equals(file.getSpaceId())) {
                        return Mono.error(new AccessDeniedException("Файл относится к другому пространству знаний."));
                    }
                    return Mono.just(file);
                });
    }

    private Mono<Void> recordEvent(
            KnowledgeDecompositionRun run,
            String stage,
            String status,
            String message,
            Map<String, ?> payload) {

        return eventRepository.save(KnowledgeDecompositionRunEvent.builder()
                        .runId(run.getId())
                        .stage(stage)
                        .status(status)
                        .message(message)
                        .payloadJson(Json.of(toJson(payload == null ? Collections.emptyMap() : payload)))
                        .build())
                .then();
    }

    private UUID firstCategoryId(List<KnowledgeAnalysisFragment> fragments) {
        return fragments.stream()
                .map(KnowledgeAnalysisFragment::getCategoryId)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String firstCategoryKey(List<KnowledgeAnalysisFragment> fragments) {
        return fragments.stream()
                .map(KnowledgeAnalysisFragment::getCategoryKey)
                .filter(this::hasText)
                .map(this::normalizeCategoryKey)
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> firstArtifactPayload(List<KnowledgeAnalysisFragment> fragments) {
        return fragments.stream()
                .map(fragment -> mapFromJson(fragment.getArtifactPayloadJson()))
                .filter(payload -> !payload.isEmpty())
                .findFirst()
                .orElse(Map.of());
    }

    private String normalizeCategoryKey(String value) {
        return hasText(value)
                ? value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_')
                : null;
    }

    private String normalizeReviewStatus(String reviewStatus) {
        String normalized = reviewStatus == null
                ? KnowledgeAnalysisFragment.REVIEW_PENDING
                : reviewStatus.trim().toUpperCase(java.util.Locale.ROOT);
        if (!REVIEW_STATUSES.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый статус ревью: " + reviewStatus);
        }
        return normalized;
    }

    private List<UUID> nullToEmpty(List<UUID> ids) {
        return ids == null ? List.of() : ids;
    }

    private double score(Double value) {
        if (value == null) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private String nullToUntitled(String value) {
        return hasText(value) ? value.trim() : "Фрагмент аналитики";
    }

    private Double average(List<Double> values) {
        List<Double> present = values.stream().filter(java.util.Objects::nonNull).toList();
        if (present.isEmpty()) {
            return null;
        }
        return present.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
    }

    private Double minScore(List<Double> values) {
        return values.stream().filter(java.util.Objects::nonNull).min(Double::compareTo).orElse(null);
    }

    private Double maxScore(List<Double> values) {
        return values.stream().filter(java.util.Objects::nonNull).max(Double::compareTo).orElse(null);
    }

    private String uniquePartId(String sourceFragmentId, int partNumber) {
        String base = hasText(sourceFragmentId) ? sourceFragmentId.trim() : "fragment";
        String suffix = "-part-" + partNumber + "-" + UUID.randomUUID().toString().substring(0, 8);
        int maxBaseLength = Math.max(1, 255 - suffix.length());
        return (base.length() <= maxBaseLength ? base : base.substring(0, maxBaseLength)) + suffix;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(nullToBlank(value).getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : hash) {
                result.append(String.format("%02x", b));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Map<String, Object> mapFromJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (IOException e) {
            return Collections.emptyMap();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать данные ревью фрагмента", e);
        }
    }

    private record RunContext(KnowledgeDecompositionRun run, String userName) {
    }
}
