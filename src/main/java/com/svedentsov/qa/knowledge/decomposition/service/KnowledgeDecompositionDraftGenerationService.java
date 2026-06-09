package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import com.svedentsov.qa.knowledge.decomposition.dto.GenerateKnowledgeDecompositionDraftsRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionDraftGenerationResponse;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunEventRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.tms.api.dto.ChecklistDraftResponse;
import com.svedentsov.qa.tms.api.dto.CreateTestCaseRequest;
import com.svedentsov.qa.tms.api.dto.DraftItemDto;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.DraftService;
import com.svedentsov.qa.tms.application.service.TestCaseManagementService;
import com.svedentsov.qa.tms.domain.testcase.entity.ChecklistDraft;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionDraftGenerationService {

    private final KnowledgeDecompositionRunRepository runRepository;
    private final KnowledgeDecompositionRunEventRepository eventRepository;
    private final KnowledgeAnalysisFragmentRepository fragmentRepository;
    private final DraftService draftService;
    private final TestCaseManagementService testCaseManagementService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<KnowledgeDecompositionDraftGenerationResponse> generateDrafts(
            UUID runId,
            GenerateKnowledgeDecompositionDraftsRequest request) {

        GenerateKnowledgeDecompositionDraftsRequest safeRequest = request == null
                ? new GenerateKnowledgeDecompositionDraftsRequest(null, null, null, null, null, null)
                : request;

        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new com.svedentsov.qa.shared.exception.ResourceNotFoundException(
                        "Запуск декомпозиции не найден: " + runId)))
                .flatMap(run -> recordEvent(run, "DRAFT_GENERATION_STARTED", "RUNNING",
                        "Генерация черновиков тест-кейсов из фрагментов начата", Map.of("runId", runId.toString()))
                        .then(fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)
                                .filter(fragment -> shouldUseFragment(fragment, safeRequest))
                                .collectList()
                                .flatMap(fragments -> buildResponse(run, fragments, safeRequest))
                                .flatMap(response -> recordEvent(run, "DRAFT_GENERATION_COMPLETED", "COMPLETED",
                                        "Черновики тест-кейсов из фрагментов подготовлены",
                                        Map.of(
                                                "draftId", response.draftId() == null ? "" : response.draftId().toString(),
                                                "draftItemCount", response.draftItemCount(),
                                                "sourceFragmentCount", response.sourceFragmentCount()
                                        ))
                                        .thenReturn(response))));
    }

    private Mono<KnowledgeDecompositionDraftGenerationResponse> buildResponse(
            KnowledgeDecompositionRun run,
            List<KnowledgeAnalysisFragment> fragments,
            GenerateKnowledgeDecompositionDraftsRequest request) {

        List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> draftItems = fragments.stream()
                .flatMap(fragment -> generateItems(fragment, request.safeMaxDraftsPerFragment()).stream())
                .toList();
        List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases = draftItems.stream()
                .map(item -> toFullTestCase(item, findFragment(fragments, item.sourceFragmentId())))
                .toList();
        List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> duplicateGroups = findDuplicateGroups(testCases);
        List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> reviewedTestCases = applyDuplicateGroups(testCases, duplicateGroups);
        KnowledgeDecompositionDraftGenerationResponse.CoverageMatrix coverageMatrix = buildCoverageMatrix(fragments, reviewedTestCases);

        Map<String, Long> countsByType = fragments.stream()
                .collect(Collectors.groupingBy(
                        fragment -> fragment.getFragmentType() == null ? "UNKNOWN" : fragment.getFragmentType(),
                        LinkedHashMap::new,
                        Collectors.counting()
                ));

        List<String> warnings = new ArrayList<>();
        if (fragments.isEmpty()) {
            warnings.add("Нет фрагментов, пригодных для генерации черновиков.");
        }
        if (request.projectId() == null) {
            warnings.add("projectId не передан: TMS checklist draft не создан, возвращен только отчет генерации.");
            return Mono.just(response(run.getId(), null, null, fragments, draftItems, reviewedTestCases,
                    duplicateGroups, coverageMatrix, List.of(), countsByType, warnings));
        }

        ChecklistDraft draft = ChecklistDraft.builder()
                .sourceId(run.getSourceId() == null ? run.getFileId() : run.getSourceId())
                .projectId(request.projectId())
                .status(ChecklistDraft.DraftStatus.DRAFT)
                .draftItemsJson(Json.of(toJson(toTmsDraftItems(draftItems))))
                .generatedByAgent("knowledge-decomposition-draft-generator")
                .build();

        return draftService.createDraft(draft)
                .flatMap(created -> maybeCreateTestCases(request, created, reviewedTestCases)
                        .map(createdTestCaseIds -> response(run.getId(), created, fragments, draftItems, reviewedTestCases,
                                duplicateGroups, coverageMatrix, createdTestCaseIds, countsByType, warnings)));
    }

    private List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> generateItems(
            KnowledgeAnalysisFragment fragment,
            int maxItems) {

        List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> items = new ArrayList<>();
        addItem(items, fragment, "positive", "Проверить основной сценарий: " + fragment.getTitle(),
                buildDescription(fragment, "Позитивный сценарий должен подтвердить, что требование выполняется согласно аналитике."));

        String type = type(fragment);
        if ("API_CONTRACT".equals(type)) {
            addItem(items, fragment, "api-contract", "Проверить API-контракт: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить endpoint, обязательные поля запроса, структуру ответа, статусы и ошибки контракта."));
        } else if ("BUSINESS_RULE".equals(type)) {
            addItem(items, fragment, "business-rule", "Проверить бизнес-правило: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить выполнение правила, исключения и граничные условия."));
        } else if ("WORKFLOW".equals(type) || "INTEGRATION_FLOW".equals(type)) {
            addItem(items, fragment, "workflow", "Проверить процессный поток: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить последовательность шагов, переходы состояний и обработку альтернативных веток."));
        } else if ("INTEGRATION_EVENT".equals(type)) {
            addItem(items, fragment, "event", "Проверить интеграционное событие: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить публикацию или потребление события, payload, идемпотентность и повторную обработку."));
        } else if ("CONFIGURATION".equals(type)) {
            addItem(items, fragment, "configuration", "Проверить конфигурацию: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить влияние настройки, feature flag или параметра на поведение системы."));
        } else if ("DATA_CONTRACT".equals(type) || "TEST_DATA".equals(type)) {
            addItem(items, fragment, "data", "Проверить данные: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить схему, обязательность, допустимые значения и подготовку тестовых данных."));
        }

        if (score(fragment.getRiskScore()) >= 0.70) {
            addItem(items, fragment, "negative-risk", "Проверить рискованный негативный сценарий: " + fragment.getTitle(),
                    buildDescription(fragment, "Проверить отказоустойчивость, ошибочные входные данные, регрессионный риск и влияние на пользователя."));
        }
        if (score(fragment.getTestabilityScore()) < 0.70) {
            addItem(items, fragment, "clarification", "Уточнить тестируемость: " + fragment.getTitle(),
                    buildDescription(fragment, "Фрагмент требует уточнения ожидаемого результата, входных данных или наблюдаемого поведения."));
        }

        return items.stream().limit(maxItems).toList();
    }

    private KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft toFullTestCase(
            KnowledgeDecompositionDraftGenerationResponse.DraftItem item,
            KnowledgeAnalysisFragment fragment) {

        String scenarioType = scenarioType(item.id(), fragment);
        String priority = item.priority();
        List<KnowledgeDecompositionDraftGenerationResponse.TestStep> steps = buildSteps(fragment, scenarioType);
        String expectedResult = expectedResult(fragment, scenarioType);
        KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft draft =
                new KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft(
                        item.id(),
                        item.sourceFragmentId(),
                        item.sourceFragmentKey(),
                        item.fragmentType(),
                        item.sourcePath(),
                        item.title(),
                        item.description(),
                        scenarioType,
                        priority,
                        preconditions(fragment, scenarioType),
                        steps,
                        expectedResult,
                        testData(fragment, scenarioType),
                        null,
                        null
                );
        return draftWithReview(draft, review(draft, fragment), null);
    }

    private List<KnowledgeDecompositionDraftGenerationResponse.TestStep> buildSteps(
            KnowledgeAnalysisFragment fragment,
            String scenarioType) {

        String title = fragment == null || !hasText(fragment.getTitle()) ? "фрагмент аналитики" : fragment.getTitle().trim();
        String source = fragment == null || !hasText(fragment.getSourcePath()) ? "исходный фрагмент" : fragment.getSourcePath().trim();
        List<KnowledgeDecompositionDraftGenerationResponse.TestStep> steps = new ArrayList<>();
        steps.add(new KnowledgeDecompositionDraftGenerationResponse.TestStep(
                1,
                "Подготовить состояние и тестовые данные для проверки: " + title,
                testDataHint(fragment),
                "Система находится в состоянии, достаточном для воспроизведения условия из аналитики."
        ));
        steps.add(new KnowledgeDecompositionDraftGenerationResponse.TestStep(
                2,
                actionForType(fragment, scenarioType),
                "Источник аналитики: " + source,
                "Система выполняет действие согласно описанному фрагменту."
        ));
        steps.add(new KnowledgeDecompositionDraftGenerationResponse.TestStep(
                3,
                "Проверить наблюдаемый результат, состояние данных, событие или ответ API.",
                null,
                expectedResult(fragment, scenarioType)
        ));
        if ("NEGATIVE".equals(scenarioType) || "EDGE_CASE".equals(scenarioType)) {
            steps.add(new KnowledgeDecompositionDraftGenerationResponse.TestStep(
                    4,
                    "Повторить сценарий с ошибочными или граничными входными данными.",
                    "invalid/boundary dataset",
                    "Система возвращает корректную ошибку или безопасно обрабатывает граничное условие."
            ));
        }
        return steps;
    }

    private String actionForType(KnowledgeAnalysisFragment fragment, String scenarioType) {
        String type = type(fragment);
        if ("API_CONTRACT".equals(type)) {
            return "Выполнить API-запрос по контракту фрагмента и зафиксировать статус, payload и ошибки.";
        }
        if ("INTEGRATION_EVENT".equals(type)) {
            return "Инициировать событие или обработку сообщения и проверить payload, идемпотентность и повторную доставку.";
        }
        if ("CONFIGURATION".equals(type)) {
            return "Изменить или проверить конфигурационный параметр и выполнить зависящий от него сценарий.";
        }
        if ("WORKFLOW".equals(type) || "INTEGRATION_FLOW".equals(type)) {
            return "Пройти процессный поток по шагам из аналитики, включая альтернативные ветки.";
        }
        if ("NEGATIVE".equals(scenarioType)) {
            return "Выполнить сценарий с нарушением условия из аналитики.";
        }
        return "Выполнить пользовательское или системное действие, описанное во фрагменте аналитики.";
    }

    private String expectedResult(KnowledgeAnalysisFragment fragment, String scenarioType) {
        String type = type(fragment);
        if ("API".equals(scenarioType) || "API_CONTRACT".equals(type)) {
            return "API возвращает ожидаемый статус, обязательные поля ответа заполнены, контракт не нарушен.";
        }
        if ("NEGATIVE".equals(scenarioType)) {
            return "Ошибочный сценарий обработан контролируемо: нет неконсистентных данных, лишних событий и скрытых ошибок.";
        }
        if ("EDGE_CASE".equals(scenarioType)) {
            return "Граничное условие обработано согласно аналитике, результат воспроизводим и наблюдаем.";
        }
        if ("INTEGRATION".equals(scenarioType) || "INTEGRATION_EVENT".equals(type)) {
            return "Интеграционный обмен завершен корректно, событие/сообщение соответствует контракту.";
        }
        return "Фактический результат соответствует ожидаемому поведению из аналитического фрагмента.";
    }

    private String preconditions(KnowledgeAnalysisFragment fragment, String scenarioType) {
        StringBuilder result = new StringBuilder("Доступна тестовая среда и данные для проверки фрагмента.");
        if (fragment != null && hasText(fragment.getSourcePath())) {
            result.append(" Источник: ").append(fragment.getSourcePath().trim()).append('.');
        }
        if ("SECURITY".equals(scenarioType)) {
            result.append(" Подготовлены роли/права доступа для позитивной и негативной проверки.");
        }
        return result.toString();
    }

    private Map<String, Object> testData(KnowledgeAnalysisFragment fragment, String scenarioType) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scenarioType", scenarioType);
        data.put("fragmentType", fragment == null ? "UNKNOWN" : type(fragment));
        data.put("sourceFragmentId", fragment == null ? null : fragment.getFragmentId());
        data.put("sourcePath", fragment == null ? null : fragment.getSourcePath());
        data.put("riskScore", fragment == null ? 0.0 : score(fragment.getRiskScore()));
        data.put("testabilityScore", fragment == null ? 0.0 : score(fragment.getTestabilityScore()));
        return data;
    }

    private String testDataHint(KnowledgeAnalysisFragment fragment) {
        String type = type(fragment);
        if ("TEST_DATA".equals(type) || "DATA_CONTRACT".equals(type)) {
            return "dataset из фрагмента аналитики";
        }
        if ("API_CONTRACT".equals(type)) {
            return "валидный request payload и набор негативных payload";
        }
        return "минимальный валидный набор данных";
    }

    private KnowledgeDecompositionDraftGenerationResponse.ReviewSummary review(
            KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft draft,
            KnowledgeAnalysisFragment fragment) {

        List<String> issues = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();
        double score = 1.0;
        if (draft.steps() == null || draft.steps().size() < 3) {
            issues.add("Недостаточно шагов для воспроизводимого тест-кейса.");
            score -= 0.25;
        }
        if (!hasText(draft.expectedResult())) {
            issues.add("Не указан ожидаемый результат.");
            score -= 0.25;
        }
        if (fragment == null || !hasText(fragment.getSourceSnippet())) {
            issues.add("Нет цитаты источника для проверки трассировки.");
            recommendations.add("Добавить source snippet перед утверждением тест-кейса.");
            score -= 0.15;
        }
        if (fragment != null && score(fragment.getTestabilityScore()) < 0.55) {
            issues.add("Фрагмент имеет низкую тестируемость.");
            recommendations.add("Уточнить входные данные, наблюдаемый результат и критерии приемки.");
            score -= 0.20;
        }
        if (fragment != null && score(fragment.getRiskScore()) >= 0.70 && !"HIGH".equals(draft.priority()) && !"CRITICAL".equals(draft.priority())) {
            issues.add("Высокий риск требует повышенного приоритета.");
            recommendations.add("Проверить приоритет и регрессионное покрытие.");
            score -= 0.10;
        }
        score = Math.max(0.0, Math.round(score * 100.0) / 100.0);
        String verdict = issues.isEmpty() ? "PASS" : (score >= 0.70 ? "WARN" : "NEEDS_REVIEW");
        return new KnowledgeDecompositionDraftGenerationResponse.ReviewSummary(verdict, score, issues, recommendations);
    }

    private List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> findDuplicateGroups(
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases) {

        List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> groups = new ArrayList<>();
        Set<String> grouped = new HashSet<>();
        for (int i = 0; i < testCases.size(); i++) {
            KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft left = testCases.get(i);
            if (grouped.contains(left.id())) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            ids.add(left.id());
            double maxSimilarity = 0.0;
            for (int j = i + 1; j < testCases.size(); j++) {
                KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft right = testCases.get(j);
                double similarity = textSimilarity(left.title() + " " + left.expectedResult(), right.title() + " " + right.expectedResult());
                if (similarity >= 0.72) {
                    ids.add(right.id());
                    grouped.add(right.id());
                    maxSimilarity = Math.max(maxSimilarity, similarity);
                }
            }
            if (ids.size() > 1) {
                String groupId = "dup-" + (groups.size() + 1);
                grouped.add(left.id());
                groups.add(new KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup(
                        groupId,
                        "Похожие название и ожидаемый результат тест-кейса.",
                        Math.round(maxSimilarity * 100.0) / 100.0,
                        ids
                ));
            }
        }
        return groups;
    }

    private List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> applyDuplicateGroups(
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases,
            List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> duplicateGroups) {

        Map<String, String> groupByTestCaseId = new LinkedHashMap<>();
        for (KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup group : duplicateGroups) {
            group.testCaseIds().forEach(id -> groupByTestCaseId.put(id, group.id()));
        }
        return testCases.stream()
                .map(testCase -> groupByTestCaseId.containsKey(testCase.id())
                        ? draftWithReview(testCase, testCase.review(), groupByTestCaseId.get(testCase.id()))
                        : testCase)
                .toList();
    }

    private KnowledgeDecompositionDraftGenerationResponse.CoverageMatrix buildCoverageMatrix(
            List<KnowledgeAnalysisFragment> fragments,
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases) {

        Map<UUID, List<String>> testCaseIdsByFragment = testCases.stream()
                .filter(testCase -> testCase.sourceFragmentId() != null)
                .collect(Collectors.groupingBy(
                        KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft::sourceFragmentId,
                        LinkedHashMap::new,
                        Collectors.mapping(KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft::id, Collectors.toList())
                ));
        List<KnowledgeDecompositionDraftGenerationResponse.CoverageRow> rows = fragments.stream()
                .map(fragment -> {
                    List<String> testCaseIds = testCaseIdsByFragment.getOrDefault(fragment.getId(), List.of());
                    List<String> gaps = new ArrayList<>();
                    if (testCaseIds.isEmpty()) {
                        gaps.add("Для фрагмента не сгенерирован тест-кейс.");
                    }
                    if (score(fragment.getRiskScore()) >= 0.70 && testCaseIds.stream().noneMatch(id -> id.contains("negative"))) {
                        gaps.add("Высокорисковый фрагмент не имеет негативного сценария.");
                    }
                    if (score(fragment.getTestabilityScore()) < 0.55) {
                        gaps.add("Низкая тестируемость требует уточнения аналитики.");
                    }
                    return new KnowledgeDecompositionDraftGenerationResponse.CoverageRow(
                            fragment.getId(),
                            fragment.getFragmentId(),
                            fragment.getFragmentType(),
                            fragment.getSourcePath(),
                            fragment.getReviewStatus(),
                            score(fragment.getRiskScore()) >= 0.70,
                            !testCaseIds.isEmpty(),
                            testCaseIds,
                            gaps
                    );
                })
                .toList();
        int covered = (int) rows.stream().filter(KnowledgeDecompositionDraftGenerationResponse.CoverageRow::covered).count();
        double percentage = rows.isEmpty() ? 0.0 : Math.round((covered * 10000.0 / rows.size())) / 100.0;
        return new KnowledgeDecompositionDraftGenerationResponse.CoverageMatrix(
                rows.size(),
                covered,
                rows.size() - covered,
                percentage,
                rows
        );
    }

    private Mono<List<UUID>> maybeCreateTestCases(
            GenerateKnowledgeDecompositionDraftsRequest request,
            ChecklistDraftResponse draft,
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases) {

        if (!request.shouldCreateTestCases()) {
            return Mono.just(List.of());
        }
        if (request.projectId() == null) {
            return Mono.just(List.of());
        }
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> Flux.fromIterable(testCases)
                        .concatMap(testCase -> testCaseManagementService.createTestCase(
                                new CreateTestCaseRequest(
                                        request.projectId(),
                                        null,
                                        draft == null ? null : draft.id(),
                                        testCase.title(),
                                        testCase.description(),
                                        mapTestType(testCase.type()),
                                        mapTmsPriority(testCase.priority()),
                                        TestCaseStatus.DRAFT,
                                        testCase.preconditions(),
                                        toTmsSteps(testCase.steps()),
                                        testCase.expectedResult(),
                                        testCase.testData()
                                ),
                                userName
                        )))
                .map(created -> created.id())
                .collectList();
    }

    private List<TestCaseStep> toTmsSteps(List<KnowledgeDecompositionDraftGenerationResponse.TestStep> steps) {
        return steps == null ? List.of() : steps.stream()
                .map(step -> new TestCaseStep(step.order(), step.action(), step.testData(), step.expectedResult()))
                .toList();
    }

    private void addItem(
            List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> items,
            KnowledgeAnalysisFragment fragment,
            String suffix,
            String title,
            String description) {

        items.add(new KnowledgeDecompositionDraftGenerationResponse.DraftItem(
                fragment.getFragmentId() + "-" + suffix,
                fragment.getId(),
                fragment.getFragmentId(),
                fragment.getFragmentType(),
                fragment.getSourcePath(),
                title,
                description,
                mapPriority(fragment.getPriority())
        ));
    }

    private String buildDescription(KnowledgeAnalysisFragment fragment, String focus) {
        StringBuilder description = new StringBuilder(focus);
        description.append("\n\nИсточник: ").append(hasText(fragment.getSourcePath()) ? fragment.getSourcePath() : "не указан");
        description.append("\nТип фрагмента: ").append(fragment.getFragmentType());
        description.append("\nРиск: ").append(score(fragment.getRiskScore()));
        description.append("\nТестируемость: ").append(score(fragment.getTestabilityScore()));
        description.append("\n\nАналитика:\n").append(trim(fragment.getContent(), 1200));
        if (hasText(fragment.getSourceSnippet())) {
            description.append("\n\nЦитата источника:\n").append(trim(fragment.getSourceSnippet(), 600));
        }
        return description.toString();
    }

    private boolean shouldUseFragment(
            KnowledgeAnalysisFragment fragment,
            GenerateKnowledgeDecompositionDraftsRequest request) {

        if (request.fragmentIds() != null && !request.fragmentIds().isEmpty()
                && !request.fragmentIds().contains(fragment.getId())) {
            return false;
        }
        if (!Boolean.TRUE.equals(fragment.getTestModelSource())) {
            return false;
        }
        String reviewStatus = fragment.getReviewStatus();
        if (KnowledgeAnalysisFragment.REVIEW_REJECTED.equals(reviewStatus)) {
            return request.shouldIncludeRejected();
        }
        if (KnowledgeAnalysisFragment.REVIEW_PENDING.equals(reviewStatus)
                || KnowledgeAnalysisFragment.REVIEW_NEEDS_CHANGES.equals(reviewStatus)) {
            return request.shouldIncludePending();
        }
        return true;
    }

    private List<DraftItemDto> toTmsDraftItems(
            List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> draftItems) {

        return draftItems.stream()
                .map(item -> new DraftItemDto(item.id(), item.title(), item.description(), item.priority()))
                .toList();
    }

    private KnowledgeDecompositionDraftGenerationResponse response(
            UUID runId,
            ChecklistDraftResponse draft,
            List<KnowledgeAnalysisFragment> fragments,
            List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> draftItems,
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases,
            List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> duplicateGroups,
            KnowledgeDecompositionDraftGenerationResponse.CoverageMatrix coverageMatrix,
            List<UUID> createdTestCaseIds,
            Map<String, Long> countsByType,
            List<String> warnings) {

        return response(runId, draft == null ? null : draft.id(), draft == null ? null : draft.projectId(),
                fragments, draftItems, testCases, duplicateGroups, coverageMatrix, createdTestCaseIds, countsByType, warnings);
    }

    private KnowledgeDecompositionDraftGenerationResponse response(
            UUID runId,
            UUID draftId,
            UUID projectId,
            List<KnowledgeAnalysisFragment> fragments,
            List<KnowledgeDecompositionDraftGenerationResponse.DraftItem> draftItems,
            List<KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft> testCases,
            List<KnowledgeDecompositionDraftGenerationResponse.DuplicateGroup> duplicateGroups,
            KnowledgeDecompositionDraftGenerationResponse.CoverageMatrix coverageMatrix,
            List<UUID> createdTestCaseIds,
            Map<String, Long> countsByType,
            List<String> warnings) {

        return new KnowledgeDecompositionDraftGenerationResponse(
                runId,
                draftId,
                projectId,
                fragments.size(),
                draftItems.size(),
                testCases.size(),
                countsByType,
                draftItems,
                testCases,
                duplicateGroups,
                coverageMatrix,
                createdTestCaseIds,
                warnings
        );
    }

    private KnowledgeAnalysisFragment findFragment(List<KnowledgeAnalysisFragment> fragments, UUID fragmentId) {
        return fragments.stream()
                .filter(fragment -> Objects.equals(fragment.getId(), fragmentId))
                .findFirst()
                .orElse(null);
    }

    private KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft draftWithReview(
            KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft draft,
            KnowledgeDecompositionDraftGenerationResponse.ReviewSummary review,
            String duplicateGroupId) {

        return new KnowledgeDecompositionDraftGenerationResponse.FullTestCaseDraft(
                draft.id(),
                draft.sourceFragmentId(),
                draft.sourceFragmentKey(),
                draft.fragmentType(),
                draft.sourcePath(),
                draft.title(),
                draft.description(),
                draft.type(),
                draft.priority(),
                draft.preconditions(),
                draft.steps(),
                draft.expectedResult(),
                draft.testData(),
                review,
                duplicateGroupId
        );
    }

    private String scenarioType(String id, KnowledgeAnalysisFragment fragment) {
        String lowerId = id == null ? "" : id.toLowerCase(Locale.ROOT);
        String fragmentType = type(fragment);
        if (lowerId.contains("negative")) {
            return "NEGATIVE";
        }
        if (lowerId.contains("api") || "API_CONTRACT".equals(fragmentType)) {
            return "API";
        }
        if (lowerId.contains("workflow") || "WORKFLOW".equals(fragmentType)) {
            return "E2E";
        }
        if (lowerId.contains("event") || lowerId.contains("integration") || "INTEGRATION_EVENT".equals(fragmentType)) {
            return "INTEGRATION";
        }
        if (lowerId.contains("configuration")) {
            return "REGRESSION";
        }
        if (lowerId.contains("clarification")) {
            return "EDGE_CASE";
        }
        return "POSITIVE";
    }

    private TestType mapTestType(String type) {
        return switch (type == null ? "" : type.toUpperCase(Locale.ROOT)) {
            case "NEGATIVE" -> TestType.NEGATIVE;
            case "API" -> TestType.API;
            case "E2E" -> TestType.E2E;
            case "INTEGRATION" -> TestType.INTEGRATION;
            case "REGRESSION" -> TestType.REGRESSION;
            case "EDGE_CASE" -> TestType.EDGE_CASE;
            default -> TestType.POSITIVE;
        };
    }

    private Priority mapTmsPriority(String priority) {
        return switch (priority == null ? "" : priority.toUpperCase(Locale.ROOT)) {
            case "CRITICAL" -> Priority.CRITICAL;
            case "HIGH" -> Priority.HIGH;
            case "LOW" -> Priority.LOW;
            default -> Priority.MEDIUM;
        };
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

    private String type(KnowledgeAnalysisFragment fragment) {
        return fragment.getFragmentType() == null
                ? ""
                : fragment.getFragmentType().trim().toUpperCase(Locale.ROOT);
    }

    private String mapPriority(String priority) {
        return switch (priority == null ? "" : priority.trim().toUpperCase(Locale.ROOT)) {
            case "P0", "CRITICAL" -> "CRITICAL";
            case "P1", "HIGH" -> "HIGH";
            case "P2", "MEDIUM" -> "MEDIUM";
            case "P3", "LOW" -> "LOW";
            default -> "MEDIUM";
        };
    }

    private double score(Double value) {
        return value == null ? 0.0 : Math.max(0.0, Math.min(1.0, value));
    }

    private String trim(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength).trim() + "...";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private double textSimilarity(String left, String right) {
        Set<String> leftTokens = tokens(left);
        Set<String> rightTokens = tokens(right);
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new HashSet<>(leftTokens);
        intersection.retainAll(rightTokens);
        Set<String> union = new HashSet<>(leftTokens);
        union.addAll(rightTokens);
        return (double) intersection.size() / union.size();
    }

    private Set<String> tokens(String value) {
        if (!hasText(value)) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (String token : value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_-]+")) {
            if (token.length() >= 4) {
                result.add(token);
            }
        }
        return result;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать черновики тест-кейсов из декомпозиции", e);
        }
    }
}
