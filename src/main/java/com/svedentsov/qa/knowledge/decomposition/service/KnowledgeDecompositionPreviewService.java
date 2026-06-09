package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.agent.service.KnowledgeAgentExecutionHistoryRecorder;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentDto;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.dto.BatchKnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.BatchKnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryQualityDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionQualitySummaryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunEventDto;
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
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionPreviewService {

    private static final String EVENT_RUNNING = "RUNNING";
    private static final String EVENT_COMPLETED = "COMPLETED";
    private static final String EVENT_FAILED = "FAILED";

    private final KnowledgeDecompositionRunRepository runRepository;
    private final KnowledgeDecompositionRunEventRepository eventRepository;
    private final KnowledgeAnalysisFragmentRepository fragmentRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgeStructureParser structureParser;
    private final KnowledgeRequirementExtractionSkill extractionSkill;
    private final RequirementFragmentReviewSkill reviewSkill;
    private final KnowledgeAgentExecutionHistoryRecorder agentHistoryRecorder;
    private final KnowledgeAnalysisFragmentRelationService relationService;
    private final KnowledgeDecompositionCategoryCatalogService categoryCatalogService;
    private final KnowledgeDecompositionProfileService profileService;
    private final KnowledgeDecompositionReadinessService readinessService;
    private final KnowledgeDecompositionAuditService auditService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<KnowledgeDecompositionPreviewResponse> previewPage(
            UUID pageId,
            KnowledgeDecompositionPreviewRequest request) {

        UUID requestedSpaceId = request == null ? null : request.spaceId();

        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedPage(pageId, requestedSpaceId)
                        .flatMap(page -> resolvePreviewProfile(request)
                                .flatMap(profile -> categoryCatalogService.enrichConfig(
                                                page.getSpaceId(),
                                                profile.config())
                                        .map(config -> new KnowledgeDecompositionPreviewRequest(
                                                requestedSpaceId,
                                                config,
                                                request == null ? null : request.generateDrafts(),
                                                profile.profileId(),
                                                profile.profileVersionId())))
                                .flatMap(effectiveRequest -> createPreviewRun(page, userName, effectiveRequest)
                                        .flatMap(run -> executePreview(run, page, effectiveRequest)))));
    }

    public Mono<KnowledgeDecompositionPreviewResponse> retryPagePreview(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(run))
                        .flatMap(run -> {
                            if (!KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(run.getSourceType())) {
                                return Mono.error(new ResponseStatusException(
                                        HttpStatus.BAD_REQUEST,
                                        "Повтор preview сейчас поддержан для knowledge-страниц."));
                            }
                            return previewPage(run.getSourceId(), new KnowledgeDecompositionPreviewRequest(
                                    run.getSpaceId(),
                                    mapFromJson(run.getConfigJson()),
                                    run.getGenerateDrafts(),
                                    run.getProfileId(),
                                    run.getProfileVersionId()
                            ));
                        }));
    }

    public Flux<KnowledgeAnalysisFragmentDto> getRunFragments(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(run))
                        .thenMany(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)
                                .map(this::toFragmentDto)));
    }

    public Flux<KnowledgeDecompositionRunEventDto> getRunEvents(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(run))
                        .thenMany(eventRepository.findByRunIdOrderByCreatedAtAsc(runId)
                                .map(this::toEventDto)));
    }

    public Mono<KnowledgeDecompositionPreviewResponse> getRunPreview(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск декомпозиции не найден: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(run))
                        .flatMap(run -> fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)
                                .collectList()
                                .flatMap(fragments -> {
                                    long tokenInput = nullToZero(run.getTokenInput());
                                    long tokenOutput = nullToZero(run.getTokenOutput());
                                    KnowledgeDecompositionQualitySummaryDto quality = buildQualitySummary(
                                            fragments,
                                            List.of(),
                                            tokenInput,
                                            tokenOutput,
                                            "CURRENT_REVIEW_STATE",
                                            false,
                                            mapFromJson(run.getConfigJson()));
                                    return runRepository.updateQuality(
                                                    runId,
                                                    quality.qualityStatus(),
                                                    quality.qualityScore(),
                                                    tokenInput,
                                                    tokenOutput,
                                                    BigDecimal.valueOf(quality.estimatedLlmCost()))
                                            .then(toPreviewResponse(runId, quality, fragments, null));
                        })));
    }

    public Mono<BatchKnowledgeDecompositionPreviewResponse> previewPages(BatchKnowledgeDecompositionPreviewRequest request) {
        List<UUID> pageIds = request == null || request.pageIds() == null
                ? List.of()
                : request.pageIds().stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .limit(request.safeMaxPages())
                .toList();
        if (pageIds.isEmpty()) {
            return Mono.just(new BatchKnowledgeDecompositionPreviewResponse(0, 0, 0, List.of()));
        }

        return Flux.fromIterable(pageIds)
                .concatMap(pageId -> previewPage(pageId, new KnowledgeDecompositionPreviewRequest(
                                request.spaceId(),
                                request.overrideConfig(),
                                request.generateDrafts(),
                                request.profileId(),
                                request.profileVersionId()
                        ))
                        .map(preview -> new BatchKnowledgeDecompositionPreviewResponse.BatchPreviewItem(
                                pageId,
                                preview.run().id(),
                                preview.run().status(),
                                preview.quality().qualityStatus(),
                                preview.quality().qualityScore(),
                                preview.fragments().size(),
                                null
                        ))
                        .onErrorResume(error -> Mono.just(new BatchKnowledgeDecompositionPreviewResponse.BatchPreviewItem(
                                pageId,
                                null,
                                KnowledgeDecompositionRun.STATUS_FAILED,
                                KnowledgeDecompositionRun.QUALITY_FAIL,
                                0.0,
                                0,
                                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()
                        ))))
                .collectList()
                .flatMap(items -> {
                    int failed = (int) items.stream()
                            .filter(item -> KnowledgeDecompositionRun.STATUS_FAILED.equals(item.status()))
                            .count();
                    int completed = items.size() - failed;
                    return auditService.recordRunAction(null,
                                    "BATCH_PREVIEW_COMPLETED", "BATCH", null,
                                    "Пакетный preview knowledge-страниц завершен", Map.of(
                                            "requestedCount", pageIds.size(),
                                            "completedCount", completed,
                                            "failedCount", failed
                                    ))
                            .thenReturn(new BatchKnowledgeDecompositionPreviewResponse(pageIds.size(), completed, failed, items));
                });
    }

    private Mono<KnowledgeDecompositionRun> createPreviewRun(
            KnowledgePage page,
            String requestedBy,
            KnowledgeDecompositionPreviewRequest request) {

        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .fileId(null)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(page.getId())
                .spaceId(page.getSpaceId())
                .profileId(request == null ? null : request.profileId())
                .profileVersionId(request == null ? null : request.profileVersionId())
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .previewOnly(true)
                .generateDrafts(request != null && request.shouldGenerateDrafts())
                .configJson(Json.of(toJson(request == null || request.overrideConfig() == null
                        ? Map.of()
                        : request.overrideConfig())))
                .requestedBy(requestedBy)
                .build();

        return runRepository.save(run);
    }

    private Mono<KnowledgeDecompositionPreviewResponse> executePreview(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            KnowledgeDecompositionPreviewRequest request) {

        Map<String, Object> requestedConfig = mergeConfig(defaultPreviewConfig(), request == null ? null : request.overrideConfig());
        Map<String, Object> effectiveConfig = categoryCatalogService.limitCategoriesForPrompt(
                requestedConfig,
                page.getTitle() + "\n" + page.getContent());
        run.setConfigJson(Json.of(toJson(effectiveConfig)));

        return recordEvent(run, "RUN_CREATED", EVENT_COMPLETED, "Запуск предпросмотра создан",
                        runCreatedPayload(run, request, effectiveConfig))
                .then(runRepository.save(run))
                .then(auditService.recordRunAction(run.getId(), "PREVIEW_CREATED", "RUN", run.getId(),
                        "Preview-запуск декомпозиции создан", Map.of(
                                "sourceType", run.getSourceType(),
                                "sourceId", run.getSourceId() == null ? "" : run.getSourceId().toString()
                        )))
                .then(runRepository.markRunning(run.getId()))
                .then(recordEvent(run, "STRUCTURE_PARSE", EVENT_RUNNING, "Разбор структуры исходной страницы", Map.of(
                        "pageId", page.getId().toString(),
                        "parser", "deterministic-structure-parser/v1"
                )))
                .then(extractPreviewFragments(run, page, effectiveConfig))
                .flatMap(extraction -> saveFragments(run, page, extraction.fragments())
                        .flatMap(fragments -> relationService.rebuildRelations(run.getId()).thenReturn(fragments))
                        .map(fragments -> new PersistedPreviewExtraction(extraction, fragments)))
                .flatMap(result -> completePreview(run, page, result))
                .onErrorResume(error -> failPreview(run, error));
    }

    private Mono<PreviewProfileSelection> resolvePreviewProfile(KnowledgeDecompositionPreviewRequest request) {
        Map<String, Object> overrides = request == null || request.overrideConfig() == null
                ? Map.of()
                : request.overrideConfig();
        if (request == null || request.profileId() == null) {
            return Mono.just(new PreviewProfileSelection(null, null, overrides));
        }
        return profileService.resolveProfileVersion(request.profileId(), request.profileVersionId())
                .map(profile -> new PreviewProfileSelection(
                        profile.profileId(),
                        profile.profileVersionId(),
                        mergeConfig(profile.config(), overrides)));
    }

    private Map<String, Object> runCreatedPayload(
            KnowledgeDecompositionRun run,
            KnowledgeDecompositionPreviewRequest request,
            Map<String, Object> effectiveConfig) {

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("configSource", request != null && request.overrideConfig() != null ? "REQUEST_OVERRIDE" : "DEFAULT");
        payload.put("granularity", String.valueOf(effectiveConfig.getOrDefault("granularity", "HYBRID")));
        if (run.getProfileId() != null) {
            payload.put("profileId", run.getProfileId().toString());
        }
        if (run.getProfileVersionId() != null) {
            payload.put("profileVersionId", run.getProfileVersionId().toString());
        }
        return payload;
    }

    private Mono<PreviewExtraction> extractPreviewFragments(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> effectiveConfig) {

        if (isStructureOnlyMode(effectiveConfig)) {
            return fallbackExtraction(run, page, effectiveConfig, List.of("Config is set to structure-only mode without LLM extraction."));
        }

        return recordEvent(run, "AGENT_EXTRACTION", EVENT_RUNNING,
                        "Агентное извлечение аналитических фрагментов начато",
                        Map.of(
                                "skill", KnowledgeRequirementExtractionSkill.NAME,
                                "reviewSkill", RequirementFragmentReviewSkill.NAME,
                                "mode", "AGENTIC"
                        ))
                .then(extractionSkill.execute(new KnowledgeRequirementExtractionSkill.Context(
                        page.getTitle(),
                        page.getContent(),
                        effectiveConfig)))
                .flatMap(extraction -> reviewSkill.execute(extraction.fragments())
                        .flatMap(review -> {
                            List<String> warnings = new ArrayList<>();
                            warnings.addAll(extraction.errors());
                            warnings.addAll(review.errors());
                            List<RequirementFragment> acceptedFragments = review.acceptedFragments();
                            if (acceptedFragments.isEmpty()) {
                                warnings.add("Агентное извлечение не вернуло пригодных фрагментов; применен структурный fallback.");
                                return agentHistoryRecorder.recordExtractionFallback(
                                                run,
                                                page,
                                                effectiveConfig,
                                                extraction,
                                                review,
                                                "No accepted fragments returned by agentic extraction")
                                        .then(fallbackExtraction(run, page, effectiveConfig, warnings));
                            }
                            List<RequirementFragment> groundedFragments = groundedAcceptedFragments(page, acceptedFragments, warnings);
                            if (groundedFragments.isEmpty()) {
                                warnings.add("Agentic extraction returned no source-grounded fragments; structure fallback was applied.");
                                return agentHistoryRecorder.recordExtractionFallback(
                                                run,
                                                page,
                                                effectiveConfig,
                                                extraction,
                                                review,
                                                "No source-grounded fragments returned by agentic extraction")
                                        .then(fallbackExtraction(run, page, effectiveConfig, warnings));
                            }
                            List<KnowledgeStructureParser.ParsedFragment> parsed = toParsedFragments(groundedFragments, warnings);
                            return agentHistoryRecorder.recordSuccessfulExtraction(
                                            run,
                                            page,
                                            effectiveConfig,
                                            extraction,
                                            review)
                                    .then(recordEvent(run, "AGENT_EXTRACTION", EVENT_COMPLETED,
                                            "Агентное извлечение аналитических фрагментов завершено",
                                            Map.of(
                                                    "extractedFragments", extraction.fragments().size(),
                                                    "acceptedFragments", review.acceptedFragments().size(),
                                                    "groundedFragments", groundedFragments.size(),
                                                    "rejectedUngroundedFragments", Math.max(0, acceptedFragments.size() - groundedFragments.size()),
                                                    "skippedFragments", review.skippedCount(),
                                                    "inputTokens", extraction.inputTokens(),
                                                    "outputTokens", extraction.outputTokens(),
                                                    "durationMs", extraction.llmDurationMs()
                                            )))
                                    .thenReturn(new PreviewExtraction(
                                            parsed,
                                            warnings,
                                            extraction.inputTokens(),
                                            extraction.outputTokens(),
                                            extraction.llmDurationMs(),
                                            "AGENTIC",
                                            false));
                        }))
                .onErrorResume(error -> {
                    String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                    return agentHistoryRecorder.recordExtractionFailure(run, page, effectiveConfig, message)
                            .then(fallbackExtraction(run, page, effectiveConfig, List.of(
                            "Агентное извлечение завершилось ошибкой; применен структурный fallback: " + message)));
                });
    }

    private Mono<PreviewExtraction> fallbackExtraction(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> effectiveConfig,
            List<String> warnings) {

        return recordEvent(run, "STRUCTURE_FALLBACK", EVENT_RUNNING,
                        "Структурный fallback декомпозиции начат",
                        Map.of("parser", "deterministic-structure-parser/v1"))
                .then(Mono.fromCallable(() -> structureParser.parse(page.getTitle(), page.getContent(), effectiveConfig))
                        .subscribeOn(Schedulers.boundedElastic()))
                .flatMap(parsed -> recordEvent(run, "STRUCTURE_FALLBACK", EVENT_COMPLETED,
                                "Структурный fallback декомпозиции завершен",
                                Map.of("fragmentCount", parsed.size()))
                        .thenReturn(new PreviewExtraction(
                                parsed,
                                warnings == null ? List.of() : warnings,
                                estimateTokens(page.getContent()),
                                parsed.stream()
                                        .map(KnowledgeStructureParser.ParsedFragment::content)
                                        .mapToLong(this::estimateTokens)
                                        .sum(),
                                0L,
                                "STRUCTURE_FALLBACK",
                                true)));
    }

    private List<RequirementFragment> groundedAcceptedFragments(
            KnowledgePage page,
            List<RequirementFragment> fragments,
            List<String> warnings) {

        if (fragments == null || fragments.isEmpty()) {
            return List.of();
        }
        String sourceText = evidenceText(pageSourceText(page));
        List<RequirementFragment> grounded = new ArrayList<>();
        for (RequirementFragment fragment : fragments) {
            if (fragmentGroundedInSource(sourceText, fragment)) {
                grounded.add(fragment);
                continue;
            }
            if (warnings != null) {
                warnings.add("Ungrounded decomposition fragment rejected: " + defaultString(fragment.title(), fragment.sourceFragmentId()));
            }
        }
        return grounded;
    }

    private boolean fragmentGroundedInSource(String normalizedSourceText, RequirementFragment fragment) {
        if (!hasText(normalizedSourceText) || fragment == null) {
            return false;
        }
        return candidateGroundedInSource(normalizedSourceText, fragment.sourceSnippet(), 12)
                || candidateGroundedInSource(normalizedSourceText, fragment.content(), 48);
    }

    private boolean candidateGroundedInSource(String normalizedSourceText, String candidate, int minChars) {
        String normalizedCandidate = evidenceText(candidate);
        if (normalizedCandidate.length() < minChars) {
            return false;
        }
        return normalizedSourceText.contains(normalizedCandidate);
    }

    private String pageSourceText(KnowledgePage page) {
        if (page == null) {
            return "";
        }
        return defaultString(page.getTitle(), "") + "\n" + defaultString(page.getContent(), "");
    }

    private String evidenceText(String value) {
        return defaultString(value, "")
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    private List<KnowledgeStructureParser.ParsedFragment> toParsedFragments(
            List<RequirementFragment> fragments,
            List<String> warnings) {

        return fragments.stream()
                .map(fragment -> {
                    Map<String, Object> metadata = new LinkedHashMap<>();
                    metadata.put("parser", KnowledgeRequirementExtractionSkill.NAME);
                    metadata.put("reviewSkill", RequirementFragmentReviewSkill.NAME);
                    metadata.put("requirementType", fragment.requirementType());
                    metadata.put("tags", fragment.tags());
                    metadata.put("classificationReason", fragment.classificationReason());
                    if (warnings != null && !warnings.isEmpty()) {
                        metadata.put("warnings", warnings);
                    }
                    return new KnowledgeStructureParser.ParsedFragment(
                            fragment.sourceFragmentId(),
                            uuidValue(fragment.categoryId()),
                            defaultString(fragment.categoryKey(), fragment.fragmentType()),
                            fragment.fragmentType(),
                            fragment.title(),
                            fragment.content(),
                            fragment.sourcePath(),
                            fragment.order(),
                            fragment.sourceSnippet(),
                            fragment.contentHash(),
                            testModelSource(fragment.fragmentType()),
                            priorityToTestPriority(fragment.priority()),
                            fragment.confidence(),
                            testabilityScore(fragment),
                            riskScore(fragment),
                            metadata,
                            fragment.artifactPayload()
                    );
                })
                .toList();
    }

    private boolean isStructureOnlyMode(Map<String, Object> config) {
        Map<String, Object> execution = nestedConfig(config, "execution");
        Object mode = execution.get("extractionMode");
        if (mode instanceof String text && !text.isBlank()) {
            return "STRUCTURE_ONLY".equalsIgnoreCase(text.trim())
                    || "DETERMINISTIC".equalsIgnoreCase(text.trim());
        }
        Map<String, Object> agents = nestedConfig(config, "agents");
        if (agents.isEmpty()) {
            return false;
        }
        return agents.values().stream().noneMatch(value -> Boolean.TRUE.equals(value));
    }

    private Map<String, Object> nestedConfig(Map<String, Object> config, String key) {
        Object value = config == null ? null : config.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((itemKey, itemValue) -> result.put(String.valueOf(itemKey), itemValue));
        return result;
    }

    private boolean testModelSource(String fragmentType) {
        return !List.of("OPEN_QUESTION", "REFERENCE", "OVERVIEW").contains(nullToBlank(fragmentType));
    }

    private String priorityToTestPriority(String priority) {
        return switch (nullToBlank(priority).toUpperCase(java.util.Locale.ROOT)) {
            case "CRITICAL" -> "P0";
            case "HIGH" -> "P1";
            case "MEDIUM" -> "P2";
            case "LOW", "OPTIONAL" -> "P3";
            default -> priority;
        };
    }

    private double testabilityScore(RequirementFragment fragment) {
        if (fragment.testabilityScore() != null) {
            return rounded(fragment.testabilityScore());
        }
        return switch (nullToBlank(fragment.fragmentType()).toUpperCase(java.util.Locale.ROOT)) {
            case "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "BUSINESS_RULE" -> 0.78;
            case "INTEGRATION_EVENT", "INTEGRATION_FLOW", "CONFIGURATION", "TEST_DATA" -> 0.70;
            case "OPEN_QUESTION" -> 0.25;
            case "REFERENCE", "OVERVIEW" -> 0.35;
            default -> 0.62;
        };
    }

    private double riskScore(RequirementFragment fragment) {
        if (fragment.riskScore() != null) {
            return rounded(fragment.riskScore());
        }
        return switch (nullToBlank(fragment.priority()).toUpperCase(java.util.Locale.ROOT)) {
            case "CRITICAL" -> 0.9;
            case "HIGH" -> 0.72;
            case "MEDIUM" -> 0.52;
            case "LOW" -> 0.35;
            default -> 0.45;
        };
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private int sourceLength(String sourceText, List<KnowledgeAnalysisFragment> fragments) {
        if (sourceText != null) {
            return sourceText.length();
        }
        return fragments.stream()
                .map(KnowledgeAnalysisFragment::getContent)
                .mapToInt(text -> text == null ? 0 : text.length())
                .sum();
    }

    private String syntheticSourceText(List<KnowledgeAnalysisFragment> fragments) {
        return fragments.stream()
                .map(fragment -> String.join(" ",
                        nullToBlank(fragment.getTitle()),
                        nullToBlank(fragment.getFragmentType()),
                        nullToBlank(fragment.getSourcePath()),
                        nullToBlank(fragment.getContent())))
                .collect(Collectors.joining("\n"));
    }

    private Mono<List<KnowledgeAnalysisFragment>> saveFragments(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            List<KnowledgeStructureParser.ParsedFragment> parsed) {

        return recordEvent(run, "FRAGMENT_BUILD", EVENT_RUNNING,
                        "Сохранение фрагментов предпросмотра", Map.of("fragmentCount", parsed.size()))
                .thenMany(Flux.fromIterable(parsed)
                        .map(fragment -> toEntity(run, page, fragment))
                        .concatMap(fragmentRepository::save))
                .collectList();
    }

    private Mono<KnowledgeDecompositionPreviewResponse> completePreview(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            PersistedPreviewExtraction result) {

        List<KnowledgeAnalysisFragment> fragments = result.fragments();
        KnowledgeDecompositionQualitySummaryDto quality = buildQualitySummary(
                fragments,
                result.extraction().warnings(),
                result.extraction().inputTokens(),
                result.extraction().outputTokens(),
                result.extraction().extractionMode(),
                result.extraction().fallbackUsed(),
                mapFromJson(run.getConfigJson()));
        long tokenInput = result.extraction().inputTokens();
        long tokenOutput = result.extraction().outputTokens();

        return runRepository.updateResult(
                        run.getId(),
                        KnowledgeDecompositionRun.STATUS_COMPLETED,
                        fragments.size(),
                        fragments.size(),
                        0,
                        0,
                        0,
                        null)
                .then(runRepository.updateQuality(
                        run.getId(),
                        quality.qualityStatus(),
                        quality.qualityScore(),
                        tokenInput,
                        tokenOutput,
                        BigDecimal.valueOf(quality.estimatedLlmCost())))
                .then(recordEvent(run, "QUALITY_GATE", EVENT_COMPLETED,
                        "Итоговая оценка качества предпросмотра рассчитана", qualityPayload(quality)))
                .then(recordEvent(run, "PREVIEW_READY", EVENT_COMPLETED,
                        "Предпросмотр декомпозиции готов к проверке", Map.of("fragmentCount", fragments.size())))
                .then(auditService.recordRunAction(run.getId(), "PREVIEW_READY", "RUN", run.getId(),
                        "Preview-запуск декомпозиции готов к ревью", Map.of(
                                "fragmentCount", fragments.size(),
                                "qualityStatus", quality.qualityStatus(),
                                "qualityScore", quality.qualityScore()
                        )))
                .then(toPreviewResponse(run.getId(), quality, fragments, page.getTitle() + "\n" + page.getContent()));
    }

    private Mono<KnowledgeDecompositionPreviewResponse> failPreview(KnowledgeDecompositionRun run, Throwable error) {
        String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        KnowledgeDecompositionQualitySummaryDto quality = new KnowledgeDecompositionQualitySummaryDto(
                KnowledgeDecompositionRun.QUALITY_FAIL,
                0.0,
                0,
                0,
                0.0,
                0.0,
                0.0,
                Collections.emptyMap(),
                Collections.emptyMap(),
                0,
                0,
                List.of(),
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0.0,
                0.0,
                0.0,
                "FAILED",
                false,
                List.of(message),
                List.of(message),
                List.of()
        );

        return runRepository.updateResult(
                        run.getId(),
                        KnowledgeDecompositionRun.STATUS_FAILED,
                        0,
                        0,
                        0,
                        0,
                        1,
                        message)
                .then(runRepository.updateQuality(run.getId(), KnowledgeDecompositionRun.QUALITY_FAIL, 0.0, 0L, 0L, BigDecimal.ZERO))
                .then(recordEvent(run, "PREVIEW_FAILED", EVENT_FAILED, message, Map.of("errorType", error.getClass().getSimpleName())))
                .then(auditService.recordRunAction(run.getId(), "PREVIEW_FAILED", "RUN", run.getId(),
                        "Preview-запуск декомпозиции завершился ошибкой", Map.of(
                                "errorType", error.getClass().getSimpleName(),
                                "message", message
                        )))
                .then(toPreviewResponse(run.getId(), quality, List.of(), null));
    }

    private Mono<KnowledgeDecompositionPreviewResponse> toPreviewResponse(
            UUID runId,
            KnowledgeDecompositionQualitySummaryDto quality,
            List<KnowledgeAnalysisFragment> fragments,
            String sourceText) {

        Mono<KnowledgeDecompositionRunDto> runDto = runRepository.findById(runId)
                .map(run -> KnowledgeDecompositionRunDto.from(run, mapFromJson(run.getConfigJson())));
        Mono<List<KnowledgeDecompositionRunEventDto>> events = eventRepository.findByRunIdOrderByCreatedAtAsc(runId)
                .map(this::toEventDto)
                .collectList();

        return Mono.zip(runDto, events)
                .map(tuple -> new KnowledgeDecompositionPreviewResponse(
                        tuple.getT1(),
                        quality,
                        readinessService.verdict(quality, fragments),
                        readinessService.performanceGuardrails(sourceLength(sourceText, fragments), fragments),
                        readinessService.agentEvaluation(fragments),
                        readinessService.goldenEvaluation(sourceText == null ? syntheticSourceText(fragments) : sourceText, quality, fragments),
                        fragments.stream().map(this::toFragmentDto).toList(),
                        tuple.getT2()
                ));
    }

    private KnowledgeAnalysisFragment toEntity(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            KnowledgeStructureParser.ParsedFragment fragment) {

        return KnowledgeAnalysisFragment.builder()
                .runId(run.getId())
                .sourcePageId(page.getId())
                .sourceFileId(page.getSourceFileId())
                .categoryId(fragment.categoryId())
                .fragmentId(fragment.fragmentId())
                .categoryKey(fragment.categoryKey())
                .fragmentType(fragment.fragmentType())
                .title(fragment.title())
                .content(fragment.content())
                .sourcePath(fragment.sourcePath())
                .sourceOrder(fragment.sourceOrder())
                .sourceSnippet(fragment.sourceSnippet())
                .contentHash(fragment.contentHash())
                .testModelSource(fragment.testModelSource())
                .priority(fragment.priority())
                .confidence(fragment.confidence())
                .testabilityScore(fragment.testabilityScore())
                .riskScore(fragment.riskScore())
                .reviewStatus(KnowledgeAnalysisFragment.REVIEW_PENDING)
                .metadataJson(Json.of(toJson(fragment.metadata())))
                .artifactPayloadJson(Json.of(toJson(fragment.artifactPayload() == null ? Map.of() : fragment.artifactPayload())))
                .build();
    }

    private KnowledgeDecompositionQualitySummaryDto buildQualitySummary(
            List<KnowledgeAnalysisFragment> fragments,
            List<String> extractionWarnings,
            long inputTokens,
            long outputTokens,
            String extractionMode,
            boolean fallbackUsed,
            Map<String, Object> config) {
        int total = fragments.size();
        int testSources = (int) fragments.stream()
                .filter(fragment -> Boolean.TRUE.equals(fragment.getTestModelSource()))
                .count();
        Map<String, Long> countsByType = fragments.stream()
                .collect(Collectors.groupingBy(
                        KnowledgeAnalysisFragment::getFragmentType,
                        LinkedHashMap::new,
                        Collectors.counting()
                ));
        Map<String, Long> countsByCategory = fragments.stream()
                .collect(Collectors.groupingBy(
                        fragment -> defaultString(fragment.getCategoryKey(), "UNCATEGORIZED"),
                        LinkedHashMap::new,
                        Collectors.counting()
                ));
        Map<String, Map<String, Object>> categorySpecs = categorySpecsByKey(config);
        List<KnowledgeDecompositionCategoryQualityDto> categoryQuality = buildCategoryQuality(fragments, categorySpecs, total);
        int categoryValidationIssueCount = categoryQuality.stream()
                .map(KnowledgeDecompositionCategoryQualityDto::missingRequiredFieldCount)
                .filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();

        double averageConfidence = average(fragments.stream().map(KnowledgeAnalysisFragment::getConfidence).toList());
        double averageTestability = average(fragments.stream().map(KnowledgeAnalysisFragment::getTestabilityScore).toList());
        double averageRisk = average(fragments.stream().map(KnowledgeAnalysisFragment::getRiskScore).toList());
        double coverage = total == 0 ? 0.0 : (double) testSources / total;
        int reviewPending = countReviewStatus(fragments, KnowledgeAnalysisFragment.REVIEW_PENDING);
        int reviewAccepted = countReviewStatus(fragments, KnowledgeAnalysisFragment.REVIEW_ACCEPTED);
        int reviewRejected = countReviewStatus(fragments, KnowledgeAnalysisFragment.REVIEW_REJECTED);
        int needsChanges = countReviewStatus(fragments, KnowledgeAnalysisFragment.REVIEW_NEEDS_CHANGES);
        int highRisk = (int) fragments.stream()
                .filter(fragment -> valueOrZero(fragment.getRiskScore()) >= 0.70)
                .count();
        int lowTestability = (int) fragments.stream()
                .filter(fragment -> Boolean.TRUE.equals(fragment.getTestModelSource()))
                .filter(fragment -> valueOrZero(fragment.getTestabilityScore()) < 0.70)
                .count();
        int missingCitation = (int) fragments.stream()
                .filter(fragment -> !hasText(fragment.getSourceSnippet()) && !hasText(fragment.getSourcePath()))
                .count();
        int missingCategory = (int) fragments.stream()
                .filter(fragment -> !hasText(fragment.getCategoryKey()))
                .count();
        int duplicateCount = duplicateCount(fragments);
        double duplicateRate = total == 0 ? 0.0 : rounded((double) duplicateCount / total);
        double citationIntegrity = total == 0 ? 0.0 : rounded((double) (total - missingCitation) / total);
        double reviewReadiness = total == 0 ? 0.0 : rounded((double) (reviewAccepted + reviewRejected) / total);
        double estimatedCost = estimateLlmCost(inputTokens, outputTokens);
        double categoryPenalty = total == 0 ? 0.0 : Math.min(0.16, (double) categoryValidationIssueCount / total * 0.12);
        double categoryCoverage = total == 0 ? 0.0 : rounded((double) (total - missingCategory) / total);
        double score = rounded((averageConfidence * 0.22)
                + (averageTestability * 0.30)
                + (coverage * 0.16)
                + (citationIntegrity * 0.14)
                + ((1.0 - duplicateRate) * 0.08)
                + (reviewReadiness * 0.06)
                + (categoryCoverage * 0.04)
                - categoryPenalty);

        List<String> warnings = new ArrayList<>(extractionWarnings == null ? List.of() : extractionWarnings);
        List<String> blockingIssues = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();
        if (total == 0) {
            blockingIssues.add("Фрагменты не извлечены.");
        }
        if (averageConfidence < 0.65) {
            warnings.add("Средняя уверенность классификатора ниже 0.65.");
        }
        if (averageTestability < 0.70) {
            warnings.add("Средняя оценка тестируемости ниже 0.70.");
        }
        if (countsByType.getOrDefault("OPEN_QUESTION", 0L) > 0) {
            warnings.add("Найдены открытые вопросы, требуется проверка.");
        }
        if (needsChanges > 0) {
            blockingIssues.add("Есть фрагменты со статусом NEEDS_CHANGES.");
        }
        if (duplicateRate > 0.08) {
            blockingIssues.add("Доля дубликатов выше допустимого порога 0.08.");
        }
        if (citationIntegrity < 0.95) {
            warnings.add("Не все фрагменты имеют sourcePath или sourceSnippet.");
        }
        if (missingCategory > 0) {
            warnings.add("Фрагменты без categoryKey: " + missingCategory + ".");
            recommendations.add("Назначить категорию фрагментам без categoryKey перед persist.");
        }
        if (categoryValidationIssueCount > 0) {
            blockingIssues.add("Есть нарушения обязательных правил категорий: " + categoryValidationIssueCount + ".");
            recommendations.add("Заполнить обязательные поля artifactPayload по category template.");
        }
        if (fallbackUsed) {
            warnings.add("Использован структурный fallback, результат требует внимательного ревью.");
        }
        categoryQuality.stream()
                .flatMap(item -> item.recommendations().stream())
                .forEach(recommendations::add);

        String status;
        if (total == 0 || !blockingIssues.isEmpty()) {
            status = KnowledgeDecompositionRun.QUALITY_FAIL;
        } else if (score >= 0.85 && warnings.isEmpty()) {
            status = KnowledgeDecompositionRun.QUALITY_PASS;
        } else if (score >= 0.72) {
            status = KnowledgeDecompositionRun.QUALITY_PASS_WITH_WARNINGS;
        } else if (score >= 0.55) {
            status = KnowledgeDecompositionRun.QUALITY_REQUIRES_REVIEW;
        } else {
            status = KnowledgeDecompositionRun.QUALITY_FAIL;
        }

        return new KnowledgeDecompositionQualitySummaryDto(
                status,
                score,
                total,
                testSources,
                averageConfidence,
                averageTestability,
                averageRisk,
                countsByType,
                countsByCategory,
                missingCategory,
                categoryValidationIssueCount,
                categoryQuality,
                reviewPending,
                reviewAccepted,
                reviewRejected,
                needsChanges,
                highRisk,
                lowTestability,
                missingCitation,
                duplicateCount,
                duplicateRate,
                citationIntegrity,
                estimatedCost,
                extractionMode == null ? "UNKNOWN" : extractionMode,
                fallbackUsed,
                blockingIssues,
                warnings,
                recommendations.stream().distinct().toList()
        );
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

    private Mono<Void> validateRunSource(KnowledgeDecompositionRun run, String userName) {
        if (!KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(run.getSourceType())) {
            UUID fileId = run.getSourceId() == null ? run.getFileId() : run.getSourceId();
            return loadAllowedFile(fileId, run.getSpaceId(), userName).then();
        }
        return loadAllowedPage(run.getSourceId(), run.getSpaceId()).then();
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

    private KnowledgeAnalysisFragmentDto toFragmentDto(KnowledgeAnalysisFragment fragment) {
        return KnowledgeAnalysisFragmentDto.from(
                fragment,
                mapFromJson(fragment.getMetadataJson()),
                mapFromJson(fragment.getArtifactPayloadJson()));
    }

    private KnowledgeDecompositionRunEventDto toEventDto(KnowledgeDecompositionRunEvent event) {
        return KnowledgeDecompositionRunEventDto.from(event, mapFromJson(event.getPayloadJson()));
    }

    private Map<String, Object> defaultPreviewConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("schema", "knowledge-decomposition-config/v1");
        config.put("granularity", "HYBRID");
        config.put("fragmentTypes", List.of(
                "FEATURE_GOAL",
                "BUSINESS_RULE",
                "WORKFLOW",
                "INTEGRATION_FLOW",
                "INTEGRATION_EVENT",
                "API_CONTRACT",
                "CONFIGURATION",
                "DATA_CONTRACT",
                "TEST_DATA",
                "NON_FUNCTIONAL_REQUIREMENT",
                "OPEN_QUESTION",
                "REFERENCE",
                "REQUIREMENT"
        ));
        config.put("structure", Map.of(
                "preserveHeadingTree", true,
                "preserveTables", true,
                "preserveCodeBlocks", true,
                "maxSectionChars", 9000,
                "chunkOverlapChars", 1000
        ));
        config.put("agents", KnowledgeAgentCatalog.defaultSpecialistConfig());
        config.put("qualityGates", Map.of(
                "minCoverageScore", 0.85,
                "minCitationIntegrity", 0.95,
                "maxDuplicateRate", 0.08,
                "minAverageTestability", 0.7,
                "failOnBlockingOpenQuestions", false
        ));
        config.put("draftGeneration", Map.of(
                "enabled", false,
                "generatePerFragment", false,
                "defaultMaxDraftsPerFragment", 6
        ));
        config.put("humanReview", Map.of(
                "requiredBeforePersist", true,
                "requiredForLowConfidence", true,
                "lowConfidenceThreshold", 0.65
        ));
        return config;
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

    private Map<String, Object> mergeConfig(Map<String, Object> base, Map<String, Object> overrides) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (base != null) {
            merged.putAll(base);
        }
        if (overrides == null || overrides.isEmpty()) {
            return merged;
        }
        overrides.forEach((key, value) -> {
            Object current = merged.get(key);
            if (current instanceof Map<?, ?> currentMap && value instanceof Map<?, ?> valueMap) {
                merged.put(key, mergeConfig(castMap(currentMap), castMap(valueMap)));
            } else {
                merged.put(key, value);
            }
        });
        return merged;
    }

    private Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private Map<String, Map<String, Object>> categorySpecsByKey(Map<String, Object> config) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> spec : categoryCatalogService.categorySpecs(config)) {
            Object key = spec.get("key");
            if (key != null && hasText(String.valueOf(key))) {
                result.put(String.valueOf(key), spec);
            }
        }
        return result;
    }

    private List<KnowledgeDecompositionCategoryQualityDto> buildCategoryQuality(
            List<KnowledgeAnalysisFragment> fragments,
            Map<String, Map<String, Object>> categorySpecs,
            int totalFragments) {

        Map<String, List<KnowledgeAnalysisFragment>> byCategory = fragments.stream()
                .collect(Collectors.groupingBy(
                        fragment -> defaultString(fragment.getCategoryKey(), "UNCATEGORIZED"),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        return byCategory.entrySet().stream()
                .map(entry -> buildCategoryQualityRow(entry.getKey(), entry.getValue(), categorySpecs, totalFragments))
                .toList();
    }

    private KnowledgeDecompositionCategoryQualityDto buildCategoryQualityRow(
            String categoryKey,
            List<KnowledgeAnalysisFragment> fragments,
            Map<String, Map<String, Object>> categorySpecs,
            int totalFragments) {

        Map<String, Object> spec = categorySpecs.getOrDefault(categoryKey, Map.of());
        String categoryName = String.valueOf(spec.getOrDefault("name", categoryKey));
        Map<String, Object> validationRules = mapValue(spec.get("validationRules"));
        List<String> requiredFields = requiredFields(validationRules);
        int missingRequired = 0;
        List<String> issues = new ArrayList<>();

        for (KnowledgeAnalysisFragment fragment : fragments) {
            Map<String, Object> payload = mapFromJson(fragment.getArtifactPayloadJson());
            List<String> missing = missingRequiredFields(payload, validationRules);
            if (!missing.isEmpty()) {
                missingRequired += missing.size();
                issues.add(fragment.getFragmentId() + ": не заполнены " + String.join(", ", missing));
            }
        }

        int weakConfidence = (int) fragments.stream()
                .filter(fragment -> valueOrZero(fragment.getConfidence()) < 0.65)
                .count();
        List<String> recommendations = new ArrayList<>();
        if (weakConfidence > 0) {
            recommendations.add(categoryName + ": проверить " + weakConfidence + " low-confidence фрагм.");
        }
        if (missingRequired > 0) {
            recommendations.add(categoryName + ": заполнить обязательные поля " + String.join(", ", requiredFields) + ".");
        }
        if ("UNCATEGORIZED".equals(categoryKey)) {
            recommendations.add("Назначить категории фрагментам без categoryKey.");
        }

        return new KnowledgeDecompositionCategoryQualityDto(
                categoryKey,
                categoryName,
                (long) fragments.size(),
                totalFragments == 0 ? 0.0 : rounded((double) fragments.size() / totalFragments),
                average(fragments.stream().map(KnowledgeAnalysisFragment::getConfidence).toList()),
                average(fragments.stream().map(KnowledgeAnalysisFragment::getTestabilityScore).toList()),
                average(fragments.stream().map(KnowledgeAnalysisFragment::getRiskScore).toList()),
                weakConfidence,
                missingRequired,
                issues.stream().limit(8).toList(),
                recommendations
        );
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        return castMap(map);
    }

    private List<String> requiredFields(Map<String, Object> validationRules) {
        LinkedHashSet<String> fields = new LinkedHashSet<>();
        fields.addAll(stringList(validationRules.get("required")));
        fields.addAll(stringList(validationRules.get("requiredAll")));
        fields.addAll(stringList(validationRules.get("requiredAny")));
        return new ArrayList<>(fields);
    }

    private List<String> missingRequiredFields(Map<String, Object> payload, Map<String, Object> validationRules) {
        List<String> missing = new ArrayList<>();
        for (String field : stringList(validationRules.get("required"))) {
            if (!payloadHasValue(payload, field)) {
                missing.add(field);
            }
        }
        for (String field : stringList(validationRules.get("requiredAll"))) {
            if (!payloadHasValue(payload, field)) {
                missing.add(field);
            }
        }
        List<String> requiredAny = stringList(validationRules.get("requiredAny"));
        if (!requiredAny.isEmpty() && requiredAny.stream().noneMatch(field -> payloadHasValue(payload, field))) {
            missing.add("одно из: " + String.join(", ", requiredAny));
        }
        return missing.stream().distinct().toList();
    }

    private boolean payloadHasValue(Map<String, Object> payload, String field) {
        if (payload == null || !hasText(field)) {
            return false;
        }
        Object value = payload.get(field);
        if (value == null) {
            return false;
        }
        if (value instanceof String text) {
            return hasText(text);
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        if (value instanceof Iterable<?> iterable) {
            return iterable.iterator().hasNext();
        }
        return true;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .toList();
    }

    private Map<String, Object> qualityPayload(KnowledgeDecompositionQualitySummaryDto quality) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("qualityStatus", quality.qualityStatus());
        payload.put("qualityScore", quality.qualityScore());
        payload.put("totalFragments", quality.totalFragments());
        payload.put("testModelSourceCount", quality.testModelSourceCount());
        payload.put("averageConfidence", quality.averageConfidence());
        payload.put("averageTestability", quality.averageTestability());
        payload.put("averageRisk", quality.averageRisk());
        payload.put("countsByType", quality.countsByType());
        payload.put("countsByCategory", quality.countsByCategory());
        payload.put("missingCategoryCount", quality.missingCategoryCount());
        payload.put("categoryValidationIssueCount", quality.categoryValidationIssueCount());
        payload.put("categoryQuality", quality.categoryQuality());
        payload.put("reviewPendingCount", quality.reviewPendingCount());
        payload.put("reviewAcceptedCount", quality.reviewAcceptedCount());
        payload.put("reviewRejectedCount", quality.reviewRejectedCount());
        payload.put("needsChangesCount", quality.needsChangesCount());
        payload.put("highRiskCount", quality.highRiskCount());
        payload.put("lowTestabilityCount", quality.lowTestabilityCount());
        payload.put("missingCitationCount", quality.missingCitationCount());
        payload.put("duplicateCount", quality.duplicateCount());
        payload.put("duplicateRate", quality.duplicateRate());
        payload.put("citationIntegrity", quality.citationIntegrity());
        payload.put("estimatedLlmCost", quality.estimatedLlmCost());
        payload.put("extractionMode", quality.extractionMode());
        payload.put("fallbackUsed", quality.fallbackUsed());
        payload.put("blockingIssues", quality.blockingIssues());
        payload.put("warnings", quality.warnings());
        payload.put("recommendations", quality.recommendations());
        return payload;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать метаданные декомпозиции", e);
        }
    }

    private long estimateTokens(String content) {
        if (content == null || content.isBlank()) {
            return 0L;
        }
        return Math.max(1L, Math.round(content.length() / 4.0));
    }

    private long nullToZero(Long value) {
        return value == null ? 0L : value;
    }

    private double valueOrZero(Double value) {
        return value == null ? 0.0 : value;
    }

    private int countReviewStatus(List<KnowledgeAnalysisFragment> fragments, String status) {
        return (int) fragments.stream()
                .filter(fragment -> status.equals(fragment.getReviewStatus()))
                .count();
    }

    private int duplicateCount(List<KnowledgeAnalysisFragment> fragments) {
        Set<String> seenHashes = new HashSet<>();
        int duplicates = 0;
        for (KnowledgeAnalysisFragment fragment : fragments) {
            String hash = fragment.getContentHash();
            if (!hasText(hash)) {
                continue;
            }
            if (!seenHashes.add(hash)) {
                duplicates += 1;
            }
        }
        return duplicates;
    }

    private double estimateLlmCost(long inputTokens, long outputTokens) {
        double inputCost = inputTokens * 0.00000015;
        double outputCost = outputTokens * 0.00000060;
        return BigDecimal.valueOf(inputCost + outputCost)
                .setScale(6, java.math.RoundingMode.HALF_UP)
                .doubleValue();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String defaultString(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private UUID uuidValue(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private double average(List<Double> values) {
        return rounded(values.stream()
                .filter(value -> value != null)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0));
    }

    private double rounded(double value) {
        return Math.round(Math.max(0.0, Math.min(1.0, value)) * 100.0) / 100.0;
    }

    private record PreviewExtraction(
            List<KnowledgeStructureParser.ParsedFragment> fragments,
            List<String> warnings,
            long inputTokens,
            long outputTokens,
            long llmDurationMs,
            String extractionMode,
            boolean fallbackUsed
    ) {
    }

    private record PersistedPreviewExtraction(
            PreviewExtraction extraction,
            List<KnowledgeAnalysisFragment> fragments
    ) {
    }

    private record PreviewProfileSelection(UUID profileId, UUID profileVersionId, Map<String, Object> config) {
    }
}
