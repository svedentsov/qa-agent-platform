package com.svedentsov.qa.tms.domain.requirement.service;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.agent.TmsRequirementExtractorAgent;
import com.svedentsov.qa.tms.api.dto.GenerateDraftRequest;
import com.svedentsov.qa.tms.api.dto.GeneratedTestCasesResponse;
import com.svedentsov.qa.tms.api.dto.RequirementDto;
import com.svedentsov.qa.tms.api.dto.RequirementLinkDto;
import com.svedentsov.qa.tms.api.dto.TraceabilityMatrixDto;
import com.svedentsov.qa.tms.application.service.TestCaseWorkflowService;
import com.svedentsov.qa.tms.application.service.TraceabilityService;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.entity.RequirementTestCaseLink;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementTestCaseLinkRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для работы с требованиями и матрицей трассировки.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RequirementService {

    private final RequirementRepository requirementRepository;
    private final RequirementTestCaseLinkRepository linkRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseSourceRepository sourceRepository;
    private final TestCaseWorkflowService testCaseWorkflowService;
    private final TraceabilityService traceabilityService;
    private final TmsRequirementExtractorAgent requirementExtractorAgent;
    private final RequirementMatchingTaskService taskService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final ContentExtractionService contentExtractionService;

    // ==================== Requirements CRUD ====================

    /**
     * Получает все требования проекта.
     */
    public Flux<RequirementDto> getRequirementsByProject(UUID projectId) {
        return requirementRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
                .map(this::toDTO);
    }

    /**
     * Получает требование по ID.
     */
    public Mono<RequirementDto> getRequirementById(UUID id) {
        return requirementRepository.findById(id)
                .map(this::toDTO);
    }

    /**
     * Создаёт требование вручную.
     */
    @Transactional
    public Mono<RequirementDto> createRequirement(RequirementDto dto, String createdBy) {
        Requirement requirement = Requirement.builder()
                .projectId(dto.projectId())
                .title(dto.title())
                .description(dto.description())
                .type(Requirement.RequirementType.valueOf(dto.type()))
                .priority(Requirement.RequirementPriority.valueOf(dto.priority()))
                .sourceType(Requirement.SourceType.MANUAL)
                .status(Requirement.RequirementStatus.DRAFT)
                .createdBy(createdBy)
                .build();

        return requirementRepository.save(requirement)
                .map(this::toDTO);
    }

    /**
     * Утверждает требование.
     */
    @Transactional
    public Mono<RequirementDto> approveRequirement(UUID id, String approver) {
        return requirementRepository.findById(id)
                .flatMap(requirement -> {
                    requirement.approve(approver);
                    return requirementRepository.save(requirement);
                })
                .map(this::toDTO);
    }

    /**
     * Отклоняет требование.
     */
    @Transactional
    public Mono<RequirementDto> rejectRequirement(UUID id) {
        return requirementRepository.findById(id)
                .flatMap(requirement -> {
                    requirement.reject();
                    return requirementRepository.save(requirement);
                })
                .map(this::toDTO);
    }

    /**
     * Обновляет требование.
     */
    @Transactional
    public Mono<RequirementDto> updateRequirement(UUID id, RequirementDto dto, String updatedBy) {
        return requirementRepository.findById(id)
                .flatMap(requirement -> {
                    if (dto.title() != null) {
                        requirement.setTitle(dto.title());
                    }
                    if (dto.description() != null) {
                        requirement.setDescription(dto.description());
                    }
                    if (dto.type() != null) {
                        requirement.setType(Requirement.RequirementType.valueOf(dto.type()));
                    }
                    if (dto.priority() != null) {
                        requirement.setPriority(Requirement.RequirementPriority.valueOf(dto.priority()));
                    }
                    if (dto.status() != null) {
                        requirement.setStatus(Requirement.RequirementStatus.valueOf(dto.status()));
                    }
                    requirement.setUpdatedBy(updatedBy);
                    requirement.setUpdatedAt(OffsetDateTime.now());
                    return requirementRepository.save(requirement);
                })
                .map(this::toDTO);
    }

    /**
     * Удаляет требование.
     */
    @Transactional
    public Mono<Void> deleteRequirement(UUID id) {
        return linkRepository.deactivateByRequirementId(id)
                .then(requirementRepository.deleteById(id));
    }

    // ==================== AI Extraction ====================

    /**
     * Извлекает требования из документа с помощью AI.
     */
    public Mono<AgentResult> extractRequirements(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            Float confidenceThreshold,
            String extractionMode,
            List<String> types,
            String priority,
            Integer maxRequirements) {

        return resolveDocumentContent(documentContent, sourceType, sourceId)
                .flatMap(resolvedContent -> {
                    log.info("[EXTRACT_REQUIREMENTS] Начало извлечения требований: projectId={}, documentTitle={}, sourceType={}, contentLength={} символов",
                            projectId, documentTitle, sourceType, resolvedContent.length());

                    Map<String, Object> payload = new HashMap<>();
                    payload.put(TmsRequirementExtractorAgent.MODE_KEY, "EXTRACT");
                    payload.put(TmsRequirementExtractorAgent.PROJECT_ID_KEY, projectId.toString());
                    payload.put(TmsRequirementExtractorAgent.DOCUMENT_TITLE_KEY, documentTitle);
                    payload.put(TmsRequirementExtractorAgent.DOCUMENT_CONTENT_KEY, resolvedContent);
                    payload.put(TmsRequirementExtractorAgent.SOURCE_TYPE_KEY, sourceType.name());
                    if (sourceId != null) {
                        payload.put(TmsRequirementExtractorAgent.SOURCE_ID_KEY, sourceId.toString());
                    }
                    payload.put(TmsRequirementExtractorAgent.SOURCE_REFERENCE_KEY, sourceReference);
                    if (confidenceThreshold != null) {
                        payload.put(TmsRequirementExtractorAgent.CONFIDENCE_THRESHOLD_KEY, confidenceThreshold);
                    }
                    payload.put(TmsRequirementExtractorAgent.EXTRACTION_MODE_KEY,
                            extractionMode != null && !extractionMode.isBlank() ? extractionMode : "BALANCED");
                    if (types != null && !types.isEmpty()) {
                        payload.put(TmsRequirementExtractorAgent.REQUIREMENT_TYPES_KEY, types);
                    }
                    if (priority != null && !priority.isBlank()) {
                        payload.put(TmsRequirementExtractorAgent.TARGET_PRIORITY_KEY, priority);
                    }
                    if (maxRequirements != null && maxRequirements > 0) {
                        payload.put(TmsRequirementExtractorAgent.MAX_REQUIREMENTS_KEY, maxRequirements);
                    }

                    AgentContext context = new AgentContext(UUID.randomUUID(), UUID.randomUUID().toString(), payload);

                    return requirementExtractorAgent.execute(context)
                            .doOnSuccess(result -> {
                                if (result.status() == AgentResult.Status.SUCCESS) {
                                    log.info("[EXTRACT_REQUIREMENTS] Успешно завершено: {}", result.summary());
                                } else {
                                    log.warn("[EXTRACT_REQUIREMENTS] Завершено с ошибкой: {}", result.summary());
                                }
                            })
                            .doOnError(e -> log.error("[EXTRACT_REQUIREMENTS] Ошибка: {}", e.getMessage(), e));
                });
    }
    /**
     * Сопоставляет требования с тест-кейсами с помощью AI.
     * Поддерживает отмену через RequirementMatchingTaskService.
     */
    public Mono<AgentResult> matchRequirementsWithTestCases(
            UUID projectId,
            List<UUID> requirementIds,
            List<UUID> testCaseIds,
            Float confidenceThreshold,
            Integer maxLinks) {

        // Генерируем taskId для возможности отмены
        UUID taskId = UUID.randomUUID();

        Map<String, Object> payload = new HashMap<>();
        payload.put(TmsRequirementExtractorAgent.MODE_KEY, "MATCH");
        payload.put(TmsRequirementExtractorAgent.PROJECT_ID_KEY, projectId.toString());
        payload.put(TmsRequirementExtractorAgent.TASK_ID_KEY, taskId.toString());

        if (requirementIds != null && !requirementIds.isEmpty()) {
            payload.put(TmsRequirementExtractorAgent.REQUIREMENT_IDS_KEY,
                    requirementIds.stream().map(UUID::toString).toList());
        }
        if (testCaseIds != null && !testCaseIds.isEmpty()) {
            payload.put(TmsRequirementExtractorAgent.TEST_CASE_IDS_KEY,
                    testCaseIds.stream().map(UUID::toString).toList());
        }
        if (confidenceThreshold != null) {
            payload.put(TmsRequirementExtractorAgent.CONFIDENCE_THRESHOLD_KEY, confidenceThreshold);
        }
        if (maxLinks != null) {
            payload.put(TmsRequirementExtractorAgent.MAX_LINKS_KEY, maxLinks);
        }

        AgentContext context = new AgentContext(taskId, UUID.randomUUID().toString(), payload);

        // Регистрируем задачу (не блокируя выполнение)
        taskService.registerTask(taskId);

        // Выполняем агента с возможностью отмены
        return requirementExtractorAgent.execute(context)
                .map(result -> {
                    // Добавляем taskId в результат для возможности отмены
                    if (result.details() != null) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> details = new HashMap<>((Map<String, Object>) result.details());
                        details.put("taskId", taskId.toString());
                        return new AgentResult(
                                result.agentName(),
                                result.status(),
                                result.summary(),
                                details
                        );
                    } else {
                        return new AgentResult(
                                result.agentName(),
                                result.status(),
                                result.summary(),
                                Map.of("taskId", taskId.toString())
                        );
                    }
                })
                .doOnTerminate(() -> taskService.unregisterTask(taskId));
    }

    /**
     * Сопоставляет одно требование с тест-кейсами с помощью AI.
     */
    public Mono<AgentResult> matchSingleRequirementWithTestCases(UUID requirementId) {
        return requirementRepository.findById(requirementId)
                .flatMap(requirement -> {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put(TmsRequirementExtractorAgent.MODE_KEY, "MATCH");
                    payload.put(TmsRequirementExtractorAgent.PROJECT_ID_KEY, requirement.getProjectId().toString());
                    payload.put(TmsRequirementExtractorAgent.REQUIREMENT_IDS_KEY, List.of(requirementId.toString()));

                    AgentContext context = new AgentContext(UUID.randomUUID(), UUID.randomUUID().toString(), payload);

                    return requirementExtractorAgent.execute(context);
                })
                .switchIfEmpty(Mono.just(new AgentResult(
                        "requirement-matcher",
                        AgentResult.Status.FAILURE,
                        "Требование не найдено: " + requirementId,
                        null
                )));
    }

    /**
     * Полный цикл: извлечение требований и сопоставление с тест-кейсами.
     */
    public Mono<AgentResult> extractAndMatch(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            Float confidenceThreshold,
            String extractionMode,
            List<String> types,
            String priority,
            Integer maxRequirements) {
        log.info("[EXTRACT_AND_MATCH] Начало: projectId={}, documentTitle={}, sourceType={}, extractionMode={}, confidenceThreshold={}, priority={}, maxRequirements={}, types={}",
                projectId, documentTitle, sourceType, extractionMode, confidenceThreshold, priority, maxRequirements, types);

        return resolveDocumentContent(documentContent, sourceType, sourceId)
                .flatMap(resolvedContent -> {
                    log.info("[EXTRACT_AND_MATCH] Подготовлен контент для извлечения: documentTitle={}, contentLength={} символов",
                            documentTitle, resolvedContent.length());

                    Map<String, Object> payload = new HashMap<>();
                    payload.put(TmsRequirementExtractorAgent.MODE_KEY, "EXTRACT_AND_MATCH");
                    payload.put(TmsRequirementExtractorAgent.PROJECT_ID_KEY, projectId.toString());
                    payload.put(TmsRequirementExtractorAgent.DOCUMENT_TITLE_KEY, documentTitle);
                    payload.put(TmsRequirementExtractorAgent.DOCUMENT_CONTENT_KEY, resolvedContent);
                    payload.put(TmsRequirementExtractorAgent.SOURCE_TYPE_KEY, sourceType.name());
                    if (sourceId != null) {
                        payload.put(TmsRequirementExtractorAgent.SOURCE_ID_KEY, sourceId.toString());
                    }
                    payload.put(TmsRequirementExtractorAgent.SOURCE_REFERENCE_KEY, sourceReference);
                    if (confidenceThreshold != null) {
                        payload.put(TmsRequirementExtractorAgent.CONFIDENCE_THRESHOLD_KEY, confidenceThreshold);
                    }
                    payload.put(TmsRequirementExtractorAgent.EXTRACTION_MODE_KEY,
                            extractionMode != null && !extractionMode.isBlank() ? extractionMode : "BALANCED");
                    if (types != null && !types.isEmpty()) {
                        payload.put(TmsRequirementExtractorAgent.REQUIREMENT_TYPES_KEY, types);
                    }
                    if (priority != null && !priority.isBlank()) {
                        payload.put(TmsRequirementExtractorAgent.TARGET_PRIORITY_KEY, priority);
                    }
                    if (maxRequirements != null && maxRequirements > 0) {
                        payload.put(TmsRequirementExtractorAgent.MAX_REQUIREMENTS_KEY, maxRequirements);
                    }

                    AgentContext context = new AgentContext(UUID.randomUUID(), UUID.randomUUID().toString(), payload);

                    return requirementExtractorAgent.execute(context);
                });
    }

    private Mono<String> resolveDocumentContent(String documentContent, Requirement.SourceType sourceType, UUID sourceId) {
        if (hasText(documentContent)) {
            return Mono.just(documentContent);
        }
        if (sourceType == null || sourceId == null) {
            return Mono.just("");
        }

        return switch (sourceType) {
            case FILE -> knowledgePageRepository.findBySourceFileId(sourceId)
                    .flatMap(page -> hasText(page.getContent()) ? Mono.just(page.getContent()) : Mono.empty())
                    .switchIfEmpty(extractContentFromFile(sourceId))
                    .defaultIfEmpty("");
            case KNOWLEDGE_BASE -> knowledgePageRepository.findById(sourceId)
                    .flatMap(page -> hasText(page.getContent()) ? Mono.just(page.getContent()) : Mono.empty())
                    .defaultIfEmpty("");
            case MANUAL -> Mono.just("");
        };
    }

    private Mono<String> extractContentFromFile(UUID sourceId) {
        return fileMetadataRepository.findById(sourceId)
                .flatMap(metadata -> Mono.fromCallable(() -> contentExtractionService.extractContent(
                                Path.of(metadata.getFilePath()), metadata.getMimeType()))
                        .subscribeOn(Schedulers.boundedElastic()))
                .doOnNext(content -> log.info("[REQUIREMENTS_IMPORT] Loaded {} characters from file sourceId={}", content.length(), sourceId))
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("[REQUIREMENTS_IMPORT] File source not found or empty: sourceId={}", sourceId);
                    return Mono.just("");
                }));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
    /**
     * Генерирует черновики тест-кейсов из требований проекта и автоматически связывает их с требованиями.
     */
    @Transactional
    public Mono<GeneratedTestCasesResponse> generateDraftsFromRequirements(
            UUID projectId,
            List<UUID> requirementIds,
            GenerateDraftRequest request,
            String initiatedBy) {
        Mono<List<Requirement>> requirementsMono = requirementIds != null && !requirementIds.isEmpty()
                ? requirementRepository.findAllById(requirementIds).collectList()
                : requirementRepository.findByProjectIdOrderByCreatedAtDesc(projectId).collectList();

        return requirementsMono
                .filter(requirements -> !requirements.isEmpty())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Требования для генерации не найдены")))
                .flatMap(requirements -> {
                    boolean hasForeignProjectRequirements = requirements.stream()
                            .anyMatch(requirement -> !projectId.equals(requirement.getProjectId()));
                    if (hasForeignProjectRequirements) {
                        return Mono.error(new IllegalArgumentException("Список содержит требования из другого проекта"));
                    }

                    String sourceContent = buildGenerationContent(requirements);
                    OffsetDateTime now = OffsetDateTime.now();
                    TestCaseSource source = TestCaseSource.builder()
                            .projectId(projectId)
                            .sourceType(TestCaseSource.SourceType.MANUAL)
                            .title("Requirements draft generation (" + requirements.size() + ")")
                            .content(sourceContent)
                            .contentHash(Integer.toString(sourceContent.hashCode()))
                            .createdBy(initiatedBy)
                            .createdAt(now)
                            .extractedAt(now)
                            .build();

                    return sourceRepository.save(source)
                            .flatMap(savedSource -> testCaseWorkflowService.startDraftGeneration(
                                            savedSource.getId(),
                                            request,
                                            initiatedBy
                                    )
                                    .flatMap(response -> linkGeneratedTestCases(requirements, response, initiatedBy)));
                });
    }

    // ==================== Links Management ====================

    /**
     * Получает связи для требования.
     */
    public Flux<RequirementLinkDto> getLinksByRequirement(UUID requirementId) {
        return linkRepository.findByRequirementIdAndIsActiveTrueOrderByCreatedAtDesc(requirementId)
                .flatMap(this::enrichLink);
    }

    /**
     * Получает связи для тест-кейса.
     */
    public Flux<RequirementLinkDto> getLinksByTestCase(UUID testCaseId) {
        return linkRepository.findByTestCaseIdAndIsActiveTrueOrderByCreatedAtDesc(testCaseId)
                .flatMap(this::enrichLink);
    }

    /**
     * Создаёт связь вручную.
     *
     * @param confidence уверенность связи (0.0-1.0), если null - используется 1.0 (100%)
     */
    @Transactional
    public Mono<RequirementLinkDto> createLink(UUID requirementId, UUID testCaseId,
                                               String linkType, String reason,
                                               Float confidence, String createdBy) {
        return linkRepository.existsByRequirementIdAndTestCaseIdAndIsActiveTrue(requirementId, testCaseId)
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(new IllegalStateException("Связь уже существует"));
                    }

                    // Если уверенность не указана, используем 100% (ручная связь по умолчанию)
                    float linkConfidence = confidence != null ? confidence : 1.0f;

                    RequirementTestCaseLink link = RequirementTestCaseLink.builder()
                            .requirementId(requirementId)
                            .testCaseId(testCaseId)
                            .linkType(RequirementTestCaseLink.LinkType.valueOf(linkType))
                            .confidence(linkConfidence)
                            .linkedBy(RequirementTestCaseLink.LinkSource.MANUAL)
                            .reason(reason)
                            .isActive(true)
                            .createdBy(createdBy)
                            .build();

                    return linkRepository.save(link);
                })
                .flatMap(savedLink -> attachRequirementDocumentToTestCase(savedLink.getRequirementId(), savedLink.getTestCaseId(), createdBy)
                        .thenReturn(savedLink))
                .flatMap(this::enrichLink);
    }

    /**
     * Оценивает уверенность связи между требованием и тест-кейсом с помощью AI.
     */
    public Mono<LinkEvaluationResult> evaluateLinkConfidence(UUID requirementId, UUID testCaseId) {
        return Mono.zip(
                        requirementRepository.findById(requirementId),
                        testCaseRepository.findById(testCaseId)
                )
                .flatMap(tuple -> {
                    Requirement requirement = tuple.getT1();
                    TestCase testCase = tuple.getT2();

                    // Используем существующий skill для оценки
                    Map<String, Object> payload = new HashMap<>();
                    payload.put(TmsRequirementExtractorAgent.MODE_KEY, "EVALUATE_LINK");
                    payload.put(TmsRequirementExtractorAgent.REQUIREMENT_ID_KEY, requirementId.toString());
                    payload.put(TmsRequirementExtractorAgent.TEST_CASE_ID_KEY, testCaseId.toString());

                    AgentContext context = new AgentContext(UUID.randomUUID(), UUID.randomUUID().toString(), payload);

                    return requirementExtractorAgent.execute(context)
                            .map(result -> {
                                if (result.status() == AgentResult.Status.SUCCESS && result.details() != null) {
                                    @SuppressWarnings("unchecked")
                                    Map<String, Object> details = (Map<String, Object>) result.details();
                                    return new LinkEvaluationResult(
                                            ((Number) details.getOrDefault("confidence", 0.8f)).floatValue(),
                                            (String) details.getOrDefault("linkType", "RELATED"),
                                            (String) details.getOrDefault("reason", ""),
                                            (String) details.getOrDefault("evidence", "")
                                    );
                                }
                                // Если AI не смог оценить, возвращаем среднюю уверенность
                                return new LinkEvaluationResult(0.5f, "RELATED", "Не удалось оценить автоматически", null);
                            });
                })
                .switchIfEmpty(Mono.just(new LinkEvaluationResult(0.0f, "RELATED", "Требование или тест-кейс не найдены", null)));
    }

    /**
     * Удаляет связь.
     */
    @Transactional
    public Mono<Void> deleteLink(UUID linkId) {
        return linkRepository.findById(linkId)
                .flatMap(link -> {
                    link.deactivate();
                    return linkRepository.save(link);
                })
                .then();
    }

    // ==================== Traceability Matrix ====================

    /**
     * Строит матрицу трассировки для проекта.
     */
    public Mono<TraceabilityMatrixDto> getTraceabilityMatrix(UUID projectId) {
        return Mono.zip(
                        requirementRepository.findByProjectIdOrderByCreatedAtDesc(projectId).collectList(),
                        testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId).collectList(),
                        linkRepository.findByProjectId(projectId).collectList()
                )
                .map(tuple -> buildMatrix(projectId, tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    /**
     * Получает непокрытые требования.
     */
    public Flux<RequirementDto> getUncoveredRequirements(UUID projectId) {
        return requirementRepository.findUncoveredRequirements(projectId)
                .map(this::toDTO);
    }

    /**
     * Получает статистику покрытия.
     */
    public Mono<CoverageStats> getCoverageStats(UUID projectId) {
        return Mono.zip(
                        requirementRepository.countByProjectId(projectId),
                        requirementRepository.findCoveredRequirements(projectId).count(),
                        requirementRepository.findUncoveredRequirements(projectId).count()
                )
                .map(tuple -> new CoverageStats(
                        tuple.getT1().intValue(),
                        tuple.getT2().intValue(),
                        tuple.getT3().intValue()
                ));
    }

    // ==================== Private Helpers ====================

    private RequirementDto toDTO(Requirement req) {
        return new RequirementDto(
                req.getId(),
                req.getProjectId(),
                req.getTitle(),
                req.getDescription(),
                req.getType().name(),
                req.getPriority().name(),
                req.getSourceType() != null ? req.getSourceType().name() : null,
                req.getSourceId(),
                req.getSourceReference(),
                req.getConfidence(),
                req.getStatus().name(),
                req.getMetadata(),
                req.getCreatedBy(),
                req.getCreatedAt(),
                req.getUpdatedBy(),
                req.getUpdatedAt(),
                req.getApprovedBy(),
                req.getApprovedAt()
        );
    }

    private Mono<RequirementLinkDto> enrichLink(RequirementTestCaseLink link) {
        return Mono.zip(
                        requirementRepository.findById(link.getRequirementId()),
                        testCaseRepository.findById(link.getTestCaseId())
                )
                .map(tuple -> {
                    Requirement req = tuple.getT1();
                    TestCase tc = tuple.getT2();
                    return new RequirementLinkDto(
                            link.getId(),
                            link.getRequirementId(),
                            req != null ? req.getTitle() : "Unknown",
                            link.getTestCaseId(),
                            tc != null ? tc.getTitle() : "Unknown",
                            link.getLinkType().name(),
                            link.getConfidence(),
                            link.getLinkedBy().name(),
                            link.getReason(),
                            link.getEvidence(),
                            link.getIsActive(),
                            link.getCreatedBy(),
                            link.getCreatedAt()
                    );
                });
    }

    private TraceabilityMatrixDto buildMatrix(
            UUID projectId,
            List<Requirement> requirements,
            List<TestCase> testCases,
            List<RequirementTestCaseLink> links) {

        // Строим мапы для быстрого доступа
        Map<UUID, Requirement> reqMap = requirements.stream()
                .collect(Collectors.toMap(Requirement::getId, r -> r));
        Map<UUID, TestCase> tcMap = testCases.stream()
                .collect(Collectors.toMap(TestCase::getId, tc -> tc));

        // Группируем связи по требованиям
        Map<UUID, List<RequirementTestCaseLink>> linksByReq = links.stream()
                .filter(RequirementTestCaseLink::getIsActive)
                .collect(Collectors.groupingBy(RequirementTestCaseLink::getRequirementId));

        // Строим строки матрицы (требования)
        List<TraceabilityMatrixDto.RequirementRow> rows = requirements.stream()
                .map(req -> {
                    List<RequirementTestCaseLink> reqLinks = linksByReq.getOrDefault(req.getId(), List.of());
                    int linkedCount = reqLinks.size();
                    double coverageScore = calculateCoverageScore(reqLinks);

                    return new TraceabilityMatrixDto.RequirementRow(
                            req.getId(),
                            req.getTitle(),
                            req.getType().name(),
                            req.getPriority().name(),
                            req.getStatus().name(),
                            linkedCount,
                            coverageScore
                    );
                })
                .toList();

        // Строим столбцы матрицы (тест-кейсы)
        List<TraceabilityMatrixDto.TestCaseColumn> columns = testCases.stream()
                .map(tc -> new TraceabilityMatrixDto.TestCaseColumn(
                        tc.getId(),
                        tc.getTitle(),
                        tc.getType().name(),
                        tc.isAutomated()
                ))
                .toList();

        // Строим ячейки матрицы
        List<TraceabilityMatrixDto.MatrixCell> cells = links.stream()
                .filter(RequirementTestCaseLink::getIsActive)
                .map(link -> new TraceabilityMatrixDto.MatrixCell(
                        link.getRequirementId(),
                        link.getTestCaseId(),
                        link.getLinkType().name(),
                        link.getConfidence(),
                        link.getLinkedBy().name()
                ))
                .toList();

        // Вычисляем статистику
        int totalReqs = requirements.size();
        int coveredReqs = (int) linksByReq.keySet().stream()
                .filter(reqMap::containsKey)
                .count();
        int uncoveredReqs = totalReqs - coveredReqs;
        double coveragePct = totalReqs > 0 ? (coveredReqs * 100.0 / totalReqs) : 0;

        // Сводка покрытия
        int totalLinks = links.size();
        int aiLinks = (int) links.stream().filter(RequirementTestCaseLink::isAiGenerated).count();
        int manualLinks = totalLinks - aiLinks;
        int fullCoverage = (int) links.stream().filter(RequirementTestCaseLink::isFullCoverage).count();
        int partialCoverage = (int) links.stream().filter(RequirementTestCaseLink::isPartialCoverage).count();
        int related = totalLinks - fullCoverage - partialCoverage;
        double avgConfidence = links.stream()
                .mapToDouble(RequirementTestCaseLink::getConfidence)
                .average()
                .orElse(0.0);

        TraceabilityMatrixDto.CoverageSummary summary = new TraceabilityMatrixDto.CoverageSummary(
                totalLinks, aiLinks, manualLinks, fullCoverage, partialCoverage, related, avgConfidence
        );

        return new TraceabilityMatrixDto(
                projectId,
                null, // projectName можно загрузить отдельно
                totalReqs,
                coveredReqs,
                uncoveredReqs,
                coveragePct,
                rows,
                columns,
                cells,
                summary
        );
    }

    private double calculateCoverageScore(List<RequirementTestCaseLink> links) {
        if (links.isEmpty()) {
            return 0.0;
        }

        double score = links.stream()
                .mapToDouble(link -> {
                    return switch (link.getLinkType()) {
                        case COVERS -> 1.0;
                        case PARTIALLY_COVERS -> 0.5;
                        case RELATED -> 0.25;
                    };
                })
                .sum();

        return Math.min(score, 1.0);
    }

    private String buildGenerationContent(List<Requirement> requirements) {
        StringBuilder content = new StringBuilder();
        content.append("Project requirements for test case draft generation.\n\n");
        for (int i = 0; i < requirements.size(); i++) {
            Requirement requirement = requirements.get(i);
            content.append(i + 1).append(". ").append(requirement.getTitle()).append('\n');
            if (requirement.getDescription() != null && !requirement.getDescription().isBlank()) {
                content.append("Description: ").append(requirement.getDescription()).append('\n');
            }
            content.append("Type: ").append(requirement.getType()).append('\n');
            content.append("Priority: ").append(requirement.getPriority()).append("\n\n");
        }
        return content.toString();
    }

    private Mono<GeneratedTestCasesResponse> linkGeneratedTestCases(
            List<Requirement> requirements,
            GeneratedTestCasesResponse response,
            String initiatedBy) {
        List<UUID> generatedTestCaseIds = response.testCaseIds() != null ? response.testCaseIds() : List.of();
        if (generatedTestCaseIds.isEmpty()) {
            return Mono.just(response);
        }

        return Flux.fromIterable(requirements)
                .concatMap(requirement -> Flux.fromIterable(generatedTestCaseIds)
                        .concatMap(testCaseId -> linkRepository.existsByRequirementIdAndTestCaseIdAndIsActiveTrue(
                                        requirement.getId(),
                                        testCaseId
                                )
                                .flatMap(exists -> {
                                    if (exists) {
                                        return Mono.empty();
                                    }
                                    RequirementTestCaseLink link = RequirementTestCaseLink.builder()
                                            .requirementId(requirement.getId())
                                            .testCaseId(testCaseId)
                                            .linkType(RequirementTestCaseLink.LinkType.COVERS)
                                            .confidence(0.9f)
                                            .linkedBy(RequirementTestCaseLink.LinkSource.AI)
                                            .reason("Generated from selected requirement set")
                                            .isActive(true)
                                            .createdBy(initiatedBy)
                                            .build();
                                    return linkRepository.save(link)
                                            .flatMap(savedLink -> attachRequirementDocumentToTestCase(
                                                    savedLink.getRequirementId(),
                                                    savedLink.getTestCaseId(),
                                                    initiatedBy
                                            ))
                                            .then();
                                })))
                .then(Mono.just(response));
    }

    private Mono<Void> attachRequirementDocumentToTestCase(UUID requirementId, UUID testCaseId, String createdBy) {
        return requirementRepository.findById(requirementId)
                .flatMap(requirement -> {
                    if (requirement.getSourceType() == null || requirement.getSourceId() == null) {
                        return Mono.empty();
                    }
                    return traceabilityService
                            .ensureDocumentForRequirementSource(
                                    requirement.getSourceType(),
                                    requirement.getSourceId(),
                                    requirement.getSourceReference(),
                                    createdBy
                            )
                            .flatMap(document -> traceabilityService.linkTestCaseToDocument(
                                    testCaseId,
                                    document.getId(),
                                    TraceabilityLink.LinkType.DERIVED_FROM,
                                    createdBy
                            ))
                            .then();
                })
                .onErrorResume(error -> {
                    log.warn("Не удалось прикрепить документ требования {} к тест-кейсу {}: {}",
                            requirementId, testCaseId, error.getMessage());
                    return Mono.empty();
                });
    }

    // ==================== Inner Classes ====================

    public record CoverageStats(
            int totalRequirements,
            int coveredRequirements,
            int uncoveredRequirements
    ) {
        public double coveragePercentage() {
            return totalRequirements > 0
                    ? (coveredRequirements * 100.0 / totalRequirements)
                    : 0.0;
        }
    }

    /**
     * Результат оценки связи.
     */
    public record LinkEvaluationResult(
            float confidence,
            String suggestedLinkType,
            String reason,
            String evidence
    ) {
    }
}
