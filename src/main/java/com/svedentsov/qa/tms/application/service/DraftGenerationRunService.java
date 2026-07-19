package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationCompareResponse;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationResultDto;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationRunRequest;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationRunResponse;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftItemResultDto;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.MetricsDto;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.QualityCheckDto;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.TraceabilityLinkResultDto;
import com.svedentsov.qa.tms.api.dto.GenerateDraftRequest;
import com.svedentsov.qa.tms.domain.draftgeneration.entity.DraftGenerationRun;
import com.svedentsov.qa.tms.domain.draftgeneration.entity.DraftGenerationRun.RunStatus;
import com.svedentsov.qa.tms.domain.draftgeneration.entity.DraftGenerationRun.RunVerdict;
import com.svedentsov.qa.tms.domain.draftgeneration.repository.DraftGenerationRunRepository;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.entity.RequirementTestCaseLink;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementTestCaseLinkRepository;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class DraftGenerationRunService {

    private static final String AGENT_NAME = "test-case-draft-generator";

    private final DraftGenerationRunRepository runRepository;
    private final RequirementRepository requirementRepository;
    private final RequirementTestCaseLinkRepository linkRepository;
    private final TestCaseRepository testCaseRepository;
    private final RequirementService requirementService;
    private final DraftGenerationQualityService qualityService;
    private final DraftGenerationProgressService progressService;
    private final ObjectMapper objectMapper;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public Mono<DraftGenerationRunResponse> createRun(DraftGenerationRunRequest request, String createdBy) {
        if (request.projectId() == null) {
            return Mono.error(new IllegalArgumentException("projectId обязателен"));
        }

        OffsetDateTime now = OffsetDateTime.now();
        DraftGenerationRun run = DraftGenerationRun.builder()
                .agentName(AGENT_NAME)
                .projectId(request.projectId())
                .status(RunStatus.QUEUED)
                .progress(0)
                .currentStage("QUEUED")
                .requirementIdsJson(toJson(safeRequirementIds(request)))
                .settingsJson(toJson(settingsMap(request)))
                .additionalContext(request.additionalContext())
                .extractedJson(toJson(Map.of()))
                .qualityReportJson(toJson(List.of()))
                .metricsJson(toJson(Map.of()))
                .draftItemsJson(toJson(List.of()))
                .testCaseIdsJson(toJson(List.of()))
                .startedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .createdBy(requireActor(createdBy, "createdBy"))
                .build();

        return runRepository.save(run)
                .doOnNext(saved -> progressService.emit(saved.getId(), saved.getProjectId(), "QUEUED", "QUEUED", 0, "Прогон генерации черновиков поставлен в очередь"))
                .map(this::toResponse);
    }

    public Mono<DraftGenerationRunResponse> getRun(UUID runId) {
        return runRepository.findById(runId).map(this::toResponse);
    }

    public Flux<DraftGenerationRunResponse> getHistory(UUID projectId, String agentName, Integer limit) {
        int normalizedLimit = limit == null || limit <= 0 ? 10 : Math.min(limit, 50);
        return runRepository.findHistory(projectId, hasText(agentName) ? agentName : null, normalizedLimit)
                .map(this::toResponse);
    }

    public Mono<DraftGenerationRunResponse> retryRun(UUID runId, String createdBy) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Прогон генерации черновиков не найден: " + runId)))
                .flatMap(previous -> createRun(requestFromRun(previous), createdBy));
    }

    private String requireActor(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    public Mono<DraftGenerationCompareResponse> compare(UUID leftRunId, UUID rightRunId) {
        return Mono.zip(
                        runRepository.findById(leftRunId),
                        runRepository.findById(rightRunId)
                )
                .map(tuple -> {
                    DraftGenerationRun left = tuple.getT1();
                    DraftGenerationRun right = tuple.getT2();
                    Map<String, Object> differences = new LinkedHashMap<>();
                    differences.put("статус", Map.of("левый", left.getStatus(), "правый", right.getStatus()));
                    differences.put("вердикт", Map.of("левый", left.getVerdict(), "правый", right.getVerdict()));
                    differences.put("количествоЧерновиков", Map.of(
                            "левый", parseList(left.getDraftItemsJson()).size(),
                            "правый", parseList(right.getDraftItemsJson()).size()
                    ));
                    differences.put("проверкиКачества", Map.of(
                            "левый", parseList(left.getQualityReportJson()),
                            "правый", parseList(right.getQualityReportJson())
                    ));
                    return new DraftGenerationCompareResponse(leftRunId, rightRunId, differences);
                });
    }

    public Mono<Void> executeRunAsync(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required"));
        }
        return backgroundAuthorizationService.captureLease(
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("draft-generation-run:" + runId))
                .doOnNext(authorizationSnapshot -> backgroundTaskSupervisor.launch(
                        "draft-generation-run:" + runId,
                        backgroundAuthorizationService.authorizeStreamingSideEffect(
                                        authorizationSnapshot,
                                        () -> executeRun(runId, authorizationSnapshot)
                                                .subscribeOn(Schedulers.boundedElastic()))
                                .doOnComplete(() -> log.info(
                                        "Прогон генерации черновиков {} завершен", runId))
                                .doOnError(error -> log.error(
                                        "Прогон генерации черновиков {} завершился ошибкой: {}",
                                        runId,
                                        error.getMessage(),
                                        error
                                ))
                                .then()
                ))
                .then();
    }

    public Mono<DraftGenerationRunResponse> executeRun(UUID runId) {
        return executeRun(runId, null);
    }

    private Mono<DraftGenerationRunResponse> executeRun(
            UUID runId,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Прогон генерации черновиков не найден: " + runId)))
                .flatMap(run -> updateStage(run, RunStatus.RUNNING, "LOAD_REQUIREMENTS", 8, "Загружаем выбранные требования")
                        .then(loadRequirements(run))
                        .flatMap(requirements -> executeWithRequirements(
                                run,
                                requirements,
                                authorizationSnapshot))
                )
                .onErrorResume(error -> failRun(runId, error));
    }

    private Mono<DraftGenerationRunResponse> executeWithRequirements(
            DraftGenerationRun run,
            List<Requirement> requirements,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        if (requirements.isEmpty()) {
            return Mono.error(new IllegalArgumentException("Не найдены требования для генерации черновиков"));
        }

        String compiledSource = buildGenerationContent(requirements);
        DraftGenerationRunRequest request = requestFromRun(run);
        GenerateDraftRequest generateRequest = new GenerateDraftRequest(
                null,
                null,
                request.testTypes(),
                request.maxCount(),
                request.priority(),
                request.additionalContext()
        );

        Mono<com.svedentsov.qa.tms.api.dto.GeneratedTestCasesResponse> generation = authorizationSnapshot == null
                ? requirementService.generateDraftsFromRequirements(
                        run.getProjectId(),
                        requirements.stream().map(Requirement::getId).toList(),
                        generateRequest,
                        run.getCreatedBy())
                : backgroundAuthorizationService.authorizeSideEffect(
                        authorizationSnapshot,
                        () -> requirementService.generateDraftsFromRequirements(
                                run.getProjectId(),
                                requirements.stream().map(Requirement::getId).toList(),
                                generateRequest,
                                run.getCreatedBy()));

        return updateCompiledSource(run, compiledSource)
                .flatMap(updated -> updateStage(updated, RunStatus.RUNNING, "COMPILE_CONTEXT", 15, "Собираем источник требований")
                        .then(updateStage(updated, RunStatus.RUNNING, "BUILD_PROMPT", 22, "Готовим настройки генерации"))
                        .then(updateStage(updated, RunStatus.RUNNING, "CALL_LLM", 35, "Генерируем черновики тест-кейсов"))
                        .then(generation)
                        .flatMap(response -> updateStage(updated, RunStatus.RUNNING, "PARSE_JSON", 58, "Извлекаем структурированный результат")
                                .then(loadGeneratedTestCases(response.testCaseIds()))
                                .flatMap(testCases -> updateStage(updated, RunStatus.RUNNING, "QUALITY_CHECKS", 70, "Выполняем проверки качества")
                                        .then(buildAndSaveResult(updated, requirements, testCases))))
                );
    }

    private Mono<DraftGenerationRunResponse> buildAndSaveResult(
            DraftGenerationRun run,
            List<Requirement> requirements,
            List<TestCase> testCases
    ) {
        List<UUID> testCaseIds = testCases.stream().map(TestCase::getId).filter(Objects::nonNull).toList();
        List<UUID> requirementIds = requirements.stream().map(Requirement::getId).toList();
        Map<UUID, Requirement> requirementsById = requirements.stream()
                .collect(Collectors.toMap(Requirement::getId, Function.identity()));
        Map<UUID, TestCase> testCasesById = testCases.stream()
                .collect(Collectors.toMap(TestCase::getId, Function.identity()));

        return updateStage(run, RunStatus.RUNNING, "SAVE_DRAFTS", 82, "Сохраняем сгенерированные черновики")
                .then(updateStage(run, RunStatus.RUNNING, "CREATE_TRACEABILITY", 92, "Создаем связи трассируемости"))
                .then(linkRepository.findByProjectId(run.getProjectId()).collectList())
                .flatMap(allLinks -> {
                    List<RequirementTestCaseLink> links = allLinks.stream()
                            .filter(link -> requirementIds.contains(link.getRequirementId()))
                            .filter(link -> testCaseIds.contains(link.getTestCaseId()))
                            .toList();
                    boolean traceabilityCreated = requirementIds.stream()
                            .allMatch(requirementId -> links.stream().anyMatch(link -> requirementId.equals(link.getRequirementId())));

                    DraftGenerationQualityService.QualityReport qualityReport = qualityService.evaluate(
                            testCases,
                            selectedTypesFromRun(run),
                            traceabilityCreated,
                            true
                    );

                    List<TraceabilityLinkResultDto> traceabilityLinks = buildTraceabilityLinks(links, requirementsById, testCasesById);
                    List<DraftItemResultDto> draftItems = buildDraftItems(testCases, links);
                    Map<String, Object> extractedJson = buildExtractedJson(draftItems, traceabilityLinks, requirements);
                    MetricsDto metrics = buildMetrics(testCases, run.getStartedAt(), OffsetDateTime.now());
                    Map<String, Object> summary = buildSummary(draftItems, requirements, qualityReport.checks());
                    String rawAuditSnapshot = buildRawAuditSnapshot(
                            run,
                            requirements,
                            extractedJson,
                            metrics,
                            qualityReport.verdict(),
                            summary
                    );

                    run.setStatus(RunStatus.COMPLETED);
                    run.setVerdict(RunVerdict.valueOf(qualityReport.verdict()));
                    run.setProgress(100);
                    run.setCurrentStage("FINALIZE");
                    run.setCompletedAt(OffsetDateTime.now());
                    run.setRawLlmResponse(rawAuditSnapshot);
                    run.setExtractedJson(toJson(extractedJson));
                    run.setQualityReportJson(toJson(qualityReport.checks()));
                    run.setMetricsJson(toJson(metrics));
                    run.setDraftItemsJson(toJson(draftItems));
                    run.setTestCaseIdsJson(toJson(testCaseIds));
                    run.setUpdatedAt(OffsetDateTime.now());

                    progressService.emit(run.getId(), run.getProjectId(), "COMPLETED", "FINALIZE", 100, "Генерация черновиков завершена");
                    return runRepository.save(run).map(this::toResponse);
                });
    }

    private Mono<DraftGenerationRunResponse> failRun(UUID runId, Throwable error) {
        return runRepository.findById(runId)
                .flatMap(run -> {
                    run.setStatus(RunStatus.FAILED);
                    run.setVerdict(RunVerdict.FAIL);
                    run.setProgress(100);
                    run.setCurrentStage("FAILED");
                    run.setErrorMessage(error.getMessage());
                    run.setCompletedAt(OffsetDateTime.now());
                    run.setUpdatedAt(OffsetDateTime.now());
                    run.setQualityReportJson(toJson(List.of(new QualityCheckDto(
                            "RUN_EXECUTION",
                            "Выполнение прогона",
                            "FAIL",
                            true,
                            error.getMessage()
                    ))));
                    progressService.emit(run.getId(), run.getProjectId(), "FAILED", "FAILED", 100, error.getMessage());
                    return runRepository.save(run).map(this::toResponse);
                });
    }

    private Mono<Void> updateStage(DraftGenerationRun run, RunStatus status, String stage, int progress, String message) {
        run.setStatus(status);
        run.setCurrentStage(stage);
        run.setProgress(progress);
        run.setUpdatedAt(OffsetDateTime.now());
        progressService.emit(run.getId(), run.getProjectId(), status.name(), stage, progress, message);
        return runRepository.save(run).then();
    }

    private Mono<DraftGenerationRun> updateCompiledSource(DraftGenerationRun run, String compiledSource) {
        run.setCompiledSource(compiledSource);
        run.setUpdatedAt(OffsetDateTime.now());
        return runRepository.save(run);
    }

    private Mono<List<Requirement>> loadRequirements(DraftGenerationRun run) {
        List<UUID> requirementIds = parseUuidList(run.getRequirementIdsJson());
        Flux<Requirement> requirements = requirementIds.isEmpty()
                ? requirementRepository.findByProjectIdOrderByCreatedAtDesc(run.getProjectId())
                : requirementRepository.findAllById(requirementIds);
        return requirements.collectList()
                .map(items -> items.stream()
                        .filter(requirement -> run.getProjectId().equals(requirement.getProjectId()))
                        .sorted(Comparator.comparing(Requirement::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                        .toList());
    }

    private Mono<List<TestCase>> loadGeneratedTestCases(List<UUID> testCaseIds) {
        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return Mono.just(List.of());
        }
        Set<UUID> ids = Set.copyOf(testCaseIds);
        return testCaseRepository.findAllById(testCaseIds)
                .filter(testCase -> ids.contains(testCase.getId()))
                .sort(Comparator.comparing(TestCase::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .collectList();
    }

    private List<DraftItemResultDto> buildDraftItems(List<TestCase> testCases, List<RequirementTestCaseLink> links) {
        Map<UUID, List<UUID>> requirementIdsByTestCase = links.stream()
                .collect(Collectors.groupingBy(
                        RequirementTestCaseLink::getTestCaseId,
                        Collectors.mapping(RequirementTestCaseLink::getRequirementId, Collectors.toList())
                ));

        return testCases.stream()
                .map(testCase -> new DraftItemResultDto(
                        "DRAFT-" + testCase.getId(),
                        testCase.getId(),
                        testCase.getTitle(),
                        testCase.getDescription(),
                        testCase.getType() != null ? testCase.getType().name() : "POSITIVE",
                        testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM",
                        requirementIdsByTestCase.getOrDefault(testCase.getId(), List.of()),
                        inferTags(testCase)
                ))
                .toList();
    }

    private List<TraceabilityLinkResultDto> buildTraceabilityLinks(
            List<RequirementTestCaseLink> links,
            Map<UUID, Requirement> requirementsById,
            Map<UUID, TestCase> testCasesById
    ) {
        return links.stream()
                .map(link -> {
                    Requirement requirement = requirementsById.get(link.getRequirementId());
                    TestCase testCase = testCasesById.get(link.getTestCaseId());
                    return new TraceabilityLinkResultDto(
                            link.getRequirementId(),
                            requirement != null ? requirement.getTitle() : null,
                            link.getTestCaseId(),
                            testCase != null ? testCase.getTitle() : null,
                            link.getLinkType() != null ? link.getLinkType().name() : "RELATED",
                            link.getConfidence()
                    );
                })
                .toList();
    }

    private Map<String, Object> buildExtractedJson(
            List<DraftItemResultDto> draftItems,
            List<TraceabilityLinkResultDto> traceabilityLinks,
            List<Requirement> requirements
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("draftItems", draftItems);
        result.put("traceabilityLinks", traceabilityLinks);
        result.put("summary", Map.of(
                "totalDrafts", draftItems.size(),
                "byType", countsBy(draftItems, DraftItemResultDto::type),
                "byPriority", countsBy(draftItems, DraftItemResultDto::priority),
                "requirements", requirements.stream().map(Requirement::getId).map(UUID::toString).toList()
        ));
        return result;
    }

    private Map<String, Object> buildSummary(
            List<DraftItemResultDto> draftItems,
            List<Requirement> requirements,
            List<QualityCheckDto> checks
    ) {
        long warnings = checks.stream().filter(check -> "WARNING".equals(check.status())).count();
        long failures = checks.stream().filter(check -> "FAIL".equals(check.status())).count();
        return Map.of(
                "totalDrafts", draftItems.size(),
                "requirementsCount", requirements.size(),
                "warnings", warnings,
                "failures", failures,
                "byType", countsBy(draftItems, DraftItemResultDto::type),
                "byPriority", countsBy(draftItems, DraftItemResultDto::priority)
        );
    }

    private String buildRawAuditSnapshot(
            DraftGenerationRun run,
            List<Requirement> requirements,
            Map<String, Object> extractedJson,
            MetricsDto metrics,
            String verdict,
            Map<String, Object> summary
    ) {
        StringBuilder snapshot = new StringBuilder();
        snapshot.append("Audit snapshot прогона генерации черновиков тест-кейсов\n");
        snapshot.append("Настоящий сырой ответ LLM текущим skill не сохраняется в доменной модели. ");
        snapshot.append("Ниже зафиксирован проверяемый снимок результата, построенный из сохраненных данных прогона.\n\n");
        snapshot.append("Run ID: ").append(run.getId()).append('\n');
        snapshot.append("Agent: ").append(run.getAgentName()).append('\n');
        snapshot.append("Project ID: ").append(run.getProjectId()).append('\n');
        snapshot.append("Started at: ").append(run.getStartedAt()).append('\n');
        snapshot.append("Created by: ").append(run.getCreatedBy()).append("\n\n");

        snapshot.append("Настройки генерации:\n");
        snapshot.append(prettyJson(parseMap(run.getSettingsJson()))).append("\n\n");

        if (hasText(run.getAdditionalContext())) {
            snapshot.append("Дополнительный контекст:\n");
            snapshot.append(run.getAdditionalContext()).append("\n\n");
        }

        snapshot.append("Скомпилированный источник:\n");
        snapshot.append(hasText(run.getCompiledSource()) ? run.getCompiledSource() : "Источник не сохранен.").append("\n\n");

        snapshot.append("Выбранные требования:\n");
        for (int i = 0; i < requirements.size(); i++) {
            Requirement requirement = requirements.get(i);
            snapshot.append(i + 1)
                    .append(". ")
                    .append(requirement.getId())
                    .append(" | ")
                    .append(safe(requirement.getTitle()))
                    .append(" | ")
                    .append(requirement.getPriority())
                    .append('\n');
            if (hasText(requirement.getDescription())) {
                snapshot.append("   ").append(requirement.getDescription()).append('\n');
            }
        }

        snapshot.append("\nИзвлеченный JSON:\n");
        snapshot.append(prettyJson(extractedJson)).append("\n\n");

        snapshot.append("Метрики:\n");
        snapshot.append(prettyJson(metrics)).append("\n\n");

        snapshot.append("Сводка:\n");
        snapshot.append(prettyJson(summary)).append("\n\n");

        snapshot.append("Итоговый вердикт: ").append(verdict);
        return snapshot.toString();
    }

    private MetricsDto buildMetrics(List<TestCase> testCases, OffsetDateTime startedAt, OffsetDateTime completedAt) {
        long inputTokens = testCases.stream().map(TestCase::getInputTokens).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        long outputTokens = testCases.stream().map(TestCase::getOutputTokens).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        long totalTokens = inputTokens + outputTokens;
        long durationMs = startedAt != null && completedAt != null
                ? Duration.between(startedAt, completedAt).toMillis()
                : testCases.stream().map(TestCase::getGenerationDurationMs).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        double estimatedCost = Math.round(totalTokens * 0.000002 * 10_000d) / 10_000d;
        return new MetricsDto(inputTokens, outputTokens, totalTokens, durationMs, estimatedCost, testCases.size(), 0);
    }

    private List<String> inferTags(TestCase testCase) {
        List<String> tags = new ArrayList<>();
        String text = (safe(testCase.getTitle()) + " " + safe(testCase.getDescription())).toLowerCase(Locale.ROOT);
        if (text.contains("auth") || text.contains("login") || text.contains("авториза") || text.contains("вход")) {
            tags.add("auth");
            tags.add("login");
        }
        if (text.contains("password") || text.contains("парол")) {
            tags.add("password");
        }
        if (text.contains("2fa") || text.contains("totp") || text.contains("код")) {
            tags.add("2fa");
        }
        if (tags.isEmpty()) {
            tags.add("draft");
        }
        return tags.stream().distinct().toList();
    }

    private Map<String, Long> countsBy(List<DraftItemResultDto> draftItems, Function<DraftItemResultDto, String> extractor) {
        return draftItems.stream()
                .map(extractor)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()));
    }

    private String buildGenerationContent(List<Requirement> requirements) {
        StringBuilder content = new StringBuilder("Требования проекта для генерации черновиков тест-кейсов.\n\n");
        for (int i = 0; i < requirements.size(); i++) {
            Requirement requirement = requirements.get(i);
            content.append(i + 1).append(". ").append(requirement.getTitle()).append('\n');
            if (hasText(requirement.getDescription())) {
                content.append("Описание: ").append(requirement.getDescription()).append('\n');
            }
            content.append("Тип: ").append(requirement.getType()).append('\n');
            content.append("Приоритет: ").append(requirement.getPriority()).append("\n\n");
        }
        return content.toString();
    }

    private DraftGenerationRunResponse toResponse(DraftGenerationRun run) {
        DraftGenerationResultDto result = new DraftGenerationResultDto(
                run.getRawLlmResponse(),
                parseMap(run.getExtractedJson()),
                parseListAs(run.getDraftItemsJson(), new TypeReference<>() {
                }),
                parseListAs(run.getQualityReportJson(), new TypeReference<>() {
                }),
                parseObject(run.getMetricsJson(), MetricsDto.class, new MetricsDto(0L, 0L, 0L, 0L, 0d, 0, 0)),
                traceabilityFromExtracted(run.getExtractedJson()),
                parseUuidList(run.getTestCaseIdsJson()),
                parseMap(run.getExtractedJson()).get("summary") instanceof Map<?, ?> summary
                        ? castMap(summary)
                        : Map.of()
        );

        Long durationMs = run.getStartedAt() != null && run.getCompletedAt() != null
                ? Duration.between(run.getStartedAt(), run.getCompletedAt()).toMillis()
                : null;

        return new DraftGenerationRunResponse(
                run.getId(),
                run.getAgentName(),
                run.getProjectId(),
                run.getStatus() != null ? run.getStatus().name() : null,
                run.getVerdict() != null ? run.getVerdict().name() : null,
                run.getProgress(),
                run.getCurrentStage(),
                run.getStartedAt(),
                run.getCompletedAt(),
                durationMs,
                result,
                run.getErrorMessage()
        );
    }

    private List<TraceabilityLinkResultDto> traceabilityFromExtracted(Json extractedJson) {
        Map<String, Object> extracted = parseMap(extractedJson);
        Object traceability = extracted.get("traceabilityLinks");
        if (traceability == null) {
            return List.of();
        }
        return objectMapper.convertValue(traceability, new TypeReference<>() {
        });
    }

    private DraftGenerationRunRequest requestFromRun(DraftGenerationRun run) {
        Map<String, Object> settings = parseMap(run.getSettingsJson());
        return new DraftGenerationRunRequest(
                run.getProjectId(),
                parseUuidList(run.getRequirementIdsJson()),
                run.getAdditionalContext(),
                toStringList(settings.get("testTypes")),
                toInteger(settings.get("maxCount")),
                settings.get("priority") != null ? settings.get("priority").toString() : "AUTO"
        );
    }

    private Map<String, Object> settingsMap(DraftGenerationRunRequest request) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("testTypes", request.testTypes() == null || request.testTypes().isEmpty()
                ? List.of("POSITIVE", "NEGATIVE", "EDGE_CASE")
                : request.testTypes());
        int maxCount = request.maxCount() == null || request.maxCount() <= 0 ? 20 : Math.min(request.maxCount(), 50);
        settings.put("maxCount", maxCount);
        settings.put("priority", hasText(request.priority()) ? request.priority() : "AUTO");
        return settings;
    }

    private List<String> selectedTypesFromRun(DraftGenerationRun run) {
        Object testTypes = parseMap(run.getSettingsJson()).get("testTypes");
        return toStringList(testTypes);
    }

    private List<UUID> safeRequirementIds(DraftGenerationRunRequest request) {
        return request.requirementIds() == null ? List.of() : request.requirementIds();
    }

    private Json toJson(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsBytes(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать значение JSON", e);
        }
    }

    private String prettyJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private Map<String, Object> parseMap(Json json) {
        if (json == null || !hasText(json.asString())) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<Object> parseList(Json json) {
        if (json == null || !hasText(json.asString())) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private <T> List<T> parseListAs(Json json, TypeReference<List<T>> typeReference) {
        if (json == null || !hasText(json.asString())) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json.asString(), typeReference);
        } catch (Exception e) {
            return List.of();
        }
    }

    private <T> T parseObject(Json json, Class<T> type, T fallback) {
        if (json == null || !hasText(json.asString())) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json.asString(), type);
        } catch (Exception e) {
            return fallback;
        }
    }

    private List<UUID> parseUuidList(Json json) {
        if (json == null || !hasText(json.asString())) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
            return values.stream().map(UUID::fromString).toList();
        } catch (Exception ignored) {
            try {
                List<UUID> values = objectMapper.readValue(json.asString(), new TypeReference<>() {
                });
                return values;
            } catch (Exception e) {
                return List.of();
            }
        }
    }

    private List<String> toStringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().filter(Objects::nonNull).map(Objects::toString).toList();
        }
        return List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
                return 20;
            }
        }
        return 20;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
