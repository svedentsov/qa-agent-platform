package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunEventRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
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
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionLifecycleService {

    private static final String EVENT_RUNNING = "RUNNING";
    private static final String EVENT_COMPLETED = "COMPLETED";
    private static final String EVENT_FAILED = "FAILED";
    private static final String EVENT_CANCELLED = "CANCELLED";
    private static final int MAX_PAGE_TITLE_LENGTH = 255;

    private final KnowledgeDecompositionRunRepository runRepository;
    private final KnowledgeDecompositionRunEventRepository eventRepository;
    private final KnowledgeAnalysisFragmentRepository fragmentRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgeBaseService knowledgeBaseService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<KnowledgeDecompositionRunDto> approveRun(UUID runId) {
        return loadAllowedRun(runId)
                .flatMap(context -> {
                    KnowledgeDecompositionRun run = context.run();
                    if (!KnowledgeDecompositionRun.STATUS_COMPLETED.equals(run.getStatus())) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Утвердить можно только завершенный запуск декомпозиции."));
                    }
                    return markApproved(run, context.userName())
                            .flatMap(saved -> recordEvent(saved, "RUN_APPROVED", EVENT_COMPLETED,
                                    "Запуск декомпозиции утвержден", Map.of("approvedBy", context.userName()))
                                    .thenReturn(saved));
                })
                .map(this::toDto);
    }

    public Mono<KnowledgeDecompositionRunDto> cancelRun(UUID runId) {
        return loadAllowedRun(runId)
                .flatMap(context -> {
                    KnowledgeDecompositionRun run = context.run();
                    if (isFinalStatus(run.getStatus())) {
                        return Mono.just(run);
                    }

                    OffsetDateTime now = OffsetDateTime.now();
                    run.setStatus(KnowledgeDecompositionRun.STATUS_CANCELLED);
                    run.setCancelledAt(now);
                    run.setCompletedAt(now);

                    return runRepository.save(run)
                            .flatMap(saved -> recordEvent(saved, "RUN_CANCELLED", EVENT_CANCELLED,
                                    "Запуск декомпозиции отменен", Map.of("cancelledBy", context.userName()))
                                    .thenReturn(saved));
                })
                .map(this::toDto);
    }

    public Mono<KnowledgeDecompositionRunDto> persistPreview(UUID runId) {
        return loadAllowedRun(runId)
                .flatMap(context -> validatePersistablePreview(context.run())
                        .then(markApproved(context.run(), context.userName()))
                        .flatMap(run -> recordEvent(run, "PERSIST_STARTED", EVENT_RUNNING,
                                "Сохранение фрагментов предпросмотра начато", Map.of("runId", run.getId().toString()))
                                .thenReturn(run))
                        .flatMap(run -> fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(run.getId())
                                .collectList()
                                .flatMap(fragments -> persistFragments(run, fragments))
                                .flatMap(stats -> completePersist(run, stats))));
    }

    private Mono<KnowledgeDecompositionRunDto> completePersist(
            KnowledgeDecompositionRun run,
            PersistStats stats) {

        String status = stats.errorCount() > 0
                ? KnowledgeDecompositionRun.STATUS_FAILED
                : KnowledgeDecompositionRun.STATUS_COMPLETED;
        String errorMessage = stats.errorCount() == 0
                ? null
                : String.join("; ", stats.errors());

        return runRepository.updateResult(
                        run.getId(),
                        status,
                        stats.totalFragments(),
                        stats.createdCount(),
                        stats.updatedCount(),
                        stats.skippedCount(),
                        stats.errorCount(),
                        errorMessage)
                .then(recordEvent(run,
                        stats.errorCount() > 0 ? "PERSIST_FAILED" : "PERSIST_COMPLETED",
                        stats.errorCount() > 0 ? EVENT_FAILED : EVENT_COMPLETED,
                        stats.errorCount() > 0
                                ? "Сохранение предпросмотра завершилось с ошибками"
                                : "Фрагменты предпросмотра сохранены",
                        stats.toPayload()))
                .then(runRepository.findById(run.getId()))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + run.getId())))
                .map(this::toDto);
    }

    private Mono<PersistStats> persistFragments(
            KnowledgeDecompositionRun run,
            List<KnowledgeAnalysisFragment> fragments) {

        if (fragments.isEmpty()) {
            return Mono.just(PersistStats.empty());
        }

        return Flux.fromIterable(fragments)
                .concatMap(fragment -> persistFragment(run, fragment)
                        .onErrorResume(error -> Mono.just(PersistFragmentResult.error(
                                fragment.getFragmentId(),
                                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()))))
                .collectList()
                .map(results -> PersistStats.from(fragments.size(), results));
    }

    private Mono<PersistFragmentResult> persistFragment(
            KnowledgeDecompositionRun run,
            KnowledgeAnalysisFragment fragment) {

        if (KnowledgeAnalysisFragment.REVIEW_REJECTED.equals(fragment.getReviewStatus())
                || KnowledgeAnalysisFragment.REVIEW_NEEDS_CHANGES.equals(fragment.getReviewStatus())) {
            return Mono.just(PersistFragmentResult.skipped(fragment.getFragmentId()));
        }
        if (!hasText(fragment.getFragmentId())) {
            return Mono.just(PersistFragmentResult.skipped("missing-fragment-id"));
        }

        return findExistingPage(run, fragment)
                .map(existing -> new ExistingPageSelection(existing, false))
                .switchIfEmpty(Mono.just(new ExistingPageSelection(null, true)))
                .flatMap(selection -> {
                    KnowledgePage page = toKnowledgePage(run, fragment, selection.page());
                    return knowledgeBaseService.savePage(page)
                            .flatMap(saved -> {
                                fragment.setKnowledgePageId(saved.getId());
                                fragment.setReviewStatus(KnowledgeAnalysisFragment.REVIEW_ACCEPTED);
                                return fragmentRepository.save(fragment)
                                        .thenReturn(selection.created()
                                                ? PersistFragmentResult.created(fragment.getFragmentId())
                                                : PersistFragmentResult.updated(fragment.getFragmentId()));
                            });
                });
    }

    private Mono<KnowledgePage> findExistingPage(
            KnowledgeDecompositionRun run,
            KnowledgeAnalysisFragment fragment) {

        UUID sourcePageId = fragment.getSourcePageId();
        UUID sourceFileId = fragment.getSourceFileId();
        if (sourcePageId == null && KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(run.getSourceType())) {
            sourcePageId = run.getSourceId();
        }
        if (sourceFileId == null && KnowledgeDecompositionRun.SOURCE_TYPE_FILE.equals(run.getSourceType())) {
            sourceFileId = run.getSourceId() == null ? run.getFileId() : run.getSourceId();
        }

        Mono<KnowledgePage> byFragmentId = Mono.empty();
        if (sourcePageId != null && hasText(fragment.getFragmentId())) {
            byFragmentId = knowledgePageRepository.findBySourcePageIdAndSourceFragmentId(sourcePageId, fragment.getFragmentId());
        } else if (sourceFileId != null && hasText(fragment.getFragmentId())) {
            byFragmentId = knowledgePageRepository.findBySourceFileIdAndSourceFragmentId(sourceFileId, fragment.getFragmentId());
        }

        Mono<KnowledgePage> byContentHash = Mono.empty();
        if (sourcePageId != null && hasText(fragment.getContentHash())) {
            byContentHash = hasText(fragment.getCategoryKey())
                    ? knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHashAndCategoryKey(
                            sourcePageId, fragment.getContentHash(), fragment.getCategoryKey())
                    .switchIfEmpty(knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(sourcePageId, fragment.getContentHash()))
                    : knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(sourcePageId, fragment.getContentHash());
        } else if (sourceFileId != null && hasText(fragment.getContentHash())) {
            byContentHash = hasText(fragment.getCategoryKey())
                    ? knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHashAndCategoryKey(
                            sourceFileId, fragment.getContentHash(), fragment.getCategoryKey())
                    .switchIfEmpty(knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHash(sourceFileId, fragment.getContentHash()))
                    : knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHash(sourceFileId, fragment.getContentHash());
        }

        return byFragmentId.switchIfEmpty(byContentHash);
    }

    private KnowledgePage toKnowledgePage(
            KnowledgeDecompositionRun run,
            KnowledgeAnalysisFragment fragment,
            KnowledgePage existing) {

        boolean sourceIsPage = KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(run.getSourceType());
        UUID sourceId = run.getSourceId() == null ? run.getFileId() : run.getSourceId();
        UUID sourcePageId = fragment.getSourcePageId() == null && sourceIsPage ? sourceId : fragment.getSourcePageId();
        UUID sourceFileId = fragment.getSourceFileId() == null && !sourceIsPage ? sourceId : fragment.getSourceFileId();

        return KnowledgePage.builder()
                .id(existing == null ? null : existing.getId())
                .title(trimTitle(fragment.getTitle()))
                .content(buildPageContent(fragment))
                .spaceId(run.getSpaceId())
                .sourceFileId(sourceFileId)
                .sourcePageId(sourcePageId)
                .decompositionCategoryId(fragment.getCategoryId())
                .decompositionCategoryKey(fragment.getCategoryKey())
                .sourceFragmentId(fragment.getFragmentId())
                .sourceFragmentType(fragment.getFragmentType())
                .sourcePath(fragment.getSourcePath())
                .sourceOrder(fragment.getSourceOrder())
                .sourceContentHash(fragment.getContentHash())
                .decompositionRunId(run.getId())
                .testModelSource(Boolean.TRUE.equals(fragment.getTestModelSource()))
                .requirementType(mapRequirementType(fragment.getFragmentType()))
                .requirementPriority(mapPriority(fragment.getPriority()))
                .classificationConfidence(fragment.getConfidence())
                .classificationReason(classificationReason(fragment))
                .artifactPayloadJson(fragment.getArtifactPayloadJson())
                .changeDescription("Сохранено из предпросмотра декомпозиции аналитики")
                .build();
    }

    private String buildPageContent(KnowledgeAnalysisFragment fragment) {
        StringBuilder content = new StringBuilder();
        content.append("---\n");
        appendFrontMatter(content, "schema", "knowledge-analysis-fragment/v1");
        appendFrontMatter(content, "fragmentId", fragment.getFragmentId());
        appendFrontMatter(content, "categoryKey", fragment.getCategoryKey());
        appendFrontMatter(content, "type", fragment.getFragmentType());
        appendFrontMatter(content, "sourcePath", fragment.getSourcePath());
        appendFrontMatter(content, "sourceOrder", fragment.getSourceOrder());
        appendFrontMatter(content, "contentHash", fragment.getContentHash());
        appendFrontMatter(content, "testModelSource", Boolean.TRUE.equals(fragment.getTestModelSource()));
        appendFrontMatter(content, "priority", fragment.getPriority());
        appendFrontMatter(content, "confidence", fragment.getConfidence());
        content.append("---\n\n");
        content.append(nullToBlank(fragment.getContent()).trim());

        if (hasText(fragment.getSourceSnippet())) {
            content.append("\n\n## Источник\n\n");
            content.append(fragment.getSourceSnippet().trim());
        }

        return content.toString().trim();
    }

    private void appendFrontMatter(StringBuilder content, String key, Object value) {
        if (value == null) {
            return;
        }
        String text = String.valueOf(value);
        if (text.isBlank()) {
            return;
        }
        content.append(key).append(": ").append(text.replace("\n", " ").trim()).append('\n');
    }

    private Mono<KnowledgeDecompositionRun> validatePersistablePreview(KnowledgeDecompositionRun run) {
        if (!Boolean.TRUE.equals(run.getPreviewOnly())
                && !KnowledgeDecompositionRun.RUN_MODE_PREVIEW.equals(run.getRunMode())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Сохранять предпросмотр можно только для preview-запуска."));
        }
        if (!KnowledgeDecompositionRun.STATUS_COMPLETED.equals(run.getStatus())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Сохранять можно только завершенный предпросмотр."));
        }
        return Mono.just(run);
    }

    private Mono<KnowledgeDecompositionRun> markApproved(KnowledgeDecompositionRun run, String userName) {
        if (run.getApprovedAt() == null) {
            run.setApprovedAt(OffsetDateTime.now());
        }
        if (!hasText(run.getApprovedBy())) {
            run.setApprovedBy(userName);
        }
        return runRepository.save(run);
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

    private boolean isFinalStatus(String status) {
        return KnowledgeDecompositionRun.STATUS_COMPLETED.equals(status)
                || KnowledgeDecompositionRun.STATUS_FAILED.equals(status)
                || KnowledgeDecompositionRun.STATUS_CANCELLED.equals(status);
    }

    private String mapRequirementType(String fragmentType) {
        return switch (nullToBlank(fragmentType).toUpperCase(Locale.ROOT)) {
            case "BUSINESS_RULE" -> "BUSINESS_RULE";
            case "NON_FUNCTIONAL_REQUIREMENT" -> "NON_FUNCTIONAL";
            case "DEPENDENCY", "CONFIGURATION" -> "CONSTRAINT";
            case "OPEN_QUESTION", "REFERENCE", "OVERVIEW" -> null;
            default -> "FUNCTIONAL";
        };
    }

    private String mapPriority(String priority) {
        return switch (nullToBlank(priority).toUpperCase(Locale.ROOT)) {
            case "P0", "CRITICAL" -> "CRITICAL";
            case "P1", "HIGH" -> "HIGH";
            case "P2", "MEDIUM" -> "MEDIUM";
            case "P3", "LOW" -> "LOW";
            case "OPTIONAL" -> "OPTIONAL";
            default -> null;
        };
    }

    private String classificationReason(KnowledgeAnalysisFragment fragment) {
        Map<String, Object> metadata = mapFromJson(fragment.getMetadataJson());
        Object reason = metadata.get("classificationReason");
        if (reason instanceof String text && hasText(text)) {
            return text.trim();
        }
        return switch (nullToBlank(fragment.getFragmentType()).toUpperCase(Locale.ROOT)) {
            case "WORKFLOW" -> "Обнаружен сценарий или процессный поток.";
            case "INTEGRATION_EVENT" -> "Обнаружен интеграционный event/topic или асинхронный контракт.";
            case "API_CONTRACT" -> "Обнаружены API, запрос/ответ или endpoint.";
            case "DATA_CONTRACT" -> "Обнаружены схема, DTO, payload или контракт данных.";
            case "CONFIGURATION" -> "Обнаружены конфигурация, настройка или feature flag.";
            case "BUSINESS_RULE" -> "Обнаружены правило, валидация или условие.";
            case "OPEN_QUESTION" -> "Обнаружен открытый вопрос или неполное место аналитики.";
            case "REFERENCE" -> "Обнаружен справочный или вспомогательный фрагмент.";
            default -> "Фрагмент сохранен из предпросмотра декомпозиции аналитики.";
        };
    }

    private KnowledgeDecompositionRunDto toDto(KnowledgeDecompositionRun run) {
        return KnowledgeDecompositionRunDto.from(run, mapFromJson(run.getConfigJson()));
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

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать событие декомпозиции", e);
        }
    }

    private String trimTitle(String title) {
        String normalized = hasText(title) ? title.trim() : "Фрагмент аналитики";
        return normalized.length() <= MAX_PAGE_TITLE_LENGTH
                ? normalized
                : normalized.substring(0, MAX_PAGE_TITLE_LENGTH);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private record RunContext(KnowledgeDecompositionRun run, String userName) {
    }

    private record ExistingPageSelection(KnowledgePage page, boolean created) {
    }

    private record PersistFragmentResult(
            String fragmentId,
            boolean created,
            boolean updated,
            boolean skipped,
            String errorMessage) {

        private static PersistFragmentResult created(String fragmentId) {
            return new PersistFragmentResult(fragmentId, true, false, false, null);
        }

        private static PersistFragmentResult updated(String fragmentId) {
            return new PersistFragmentResult(fragmentId, false, true, false, null);
        }

        private static PersistFragmentResult skipped(String fragmentId) {
            return new PersistFragmentResult(fragmentId, false, false, true, null);
        }

        private static PersistFragmentResult error(String fragmentId, String errorMessage) {
            return new PersistFragmentResult(fragmentId, false, false, false, errorMessage);
        }
    }

    private record PersistStats(
            int totalFragments,
            int createdCount,
            int updatedCount,
            int skippedCount,
            int errorCount,
            List<String> errors) {

        private static PersistStats empty() {
            return new PersistStats(0, 0, 0, 0, 0, List.of());
        }

        private static PersistStats from(int totalFragments, List<PersistFragmentResult> results) {
            List<String> errors = new ArrayList<>();
            int created = 0;
            int updated = 0;
            int skipped = 0;
            for (PersistFragmentResult result : results) {
                if (result.created()) {
                    created += 1;
                }
                if (result.updated()) {
                    updated += 1;
                }
                if (result.skipped()) {
                    skipped += 1;
                }
                if (result.errorMessage() != null) {
                    errors.add(result.fragmentId() + ": " + result.errorMessage());
                }
            }
            return new PersistStats(totalFragments, created, updated, skipped, errors.size(), errors);
        }

        private Map<String, Object> toPayload() {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("totalFragments", totalFragments);
            payload.put("createdCount", createdCount);
            payload.put("updatedCount", updatedCount);
            payload.put("skippedCount", skippedCount);
            payload.put("errorCount", errorCount);
            payload.put("errors", errors);
            return payload;
        }
    }
}
