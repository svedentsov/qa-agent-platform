package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.*;
import com.example.ragollama.testcases.domain.entity.*;
import com.example.ragollama.testcases.domain.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для расширенного функционала тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseExtendedService {

    private final TestCaseFavoriteRepository favoriteRepository;
    private final TestCaseSavedFilterRepository filterRepository;
    private final TestCaseBulkOperationRepository bulkOperationRepository;
    private final TestCaseLabelRepository labelRepository;
    private final TestCaseExecutionMetricsRepository metricsRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseProjectRepository projectRepository;
    private final ObjectMapper objectMapper;

    // ==================== Favorites ====================

    /**
     * Добавить тест-кейс в избранное.
     */
    @Transactional
    public Mono<FavoriteResponse> addToFavorites(UUID testCaseId, String userId) {
        return favoriteRepository.existsByTestCaseIdAndUserId(testCaseId, userId)
                .flatMap(exists -> {
                    if (exists) {
                        return favoriteRepository.findByTestCaseIdAndUserId(testCaseId, userId);
                    }
                    TestCaseFavorite favorite = TestCaseFavorite.builder()
                            .testCaseId(testCaseId)
                            .userId(userId)
                            .build();
                    return favoriteRepository.save(favorite);
                })
                .flatMap(favorite -> getFavoriteResponse(favorite, testCaseId));
    }

    /**
     * Удалить тест-кейс из избранного.
     */
    @Transactional
    public Mono<Void> removeFromFavorites(UUID testCaseId, String userId) {
        return favoriteRepository.deleteByTestCaseIdAndUserId(testCaseId, userId).then();
    }

    /**
     * Получить избранные тест-кейсы пользователя.
     */
    public Flux<FavoriteResponse> getUserFavorites(String userId) {
        return favoriteRepository.findByUserId(userId)
                .flatMap(favorite -> getFavoriteResponse(favorite, favorite.getTestCaseId()));
    }

    /**
     * Получить избранные тест-кейсы пользователя в проекте.
     */
    public Flux<FavoriteResponse> getUserFavoritesInProject(UUID projectId, String userId) {
        return favoriteRepository.findByUserIdAndProjectId(userId, projectId)
                .flatMap(favorite -> getFavoriteResponse(favorite, favorite.getTestCaseId()));
    }

    /**
     * Проверить, добавлен ли тест-кейс в избранное.
     */
    public Mono<Boolean> isFavorite(UUID testCaseId, String userId) {
        return favoriteRepository.existsByTestCaseIdAndUserId(testCaseId, userId);
    }

    private Mono<FavoriteResponse> getFavoriteResponse(TestCaseFavorite favorite, UUID testCaseId) {
        return testCaseRepository.findById(testCaseId)
                .map(tc -> new FavoriteResponse(
                        favorite.getId(),
                        favorite.getTestCaseId(),
                        tc.getTitle(),
                        favorite.getUserId(),
                        favorite.getCreatedAt()
                ));
    }

    // ==================== Saved Filters ====================

    /**
     * Сохранить фильтр.
     */
    @Transactional
    public Mono<SavedFilterResponse> saveFilter(SavedFilterRequest request, String userId) {
        try {
            Json configJson = Json.of(objectMapper.writeValueAsString(request.filterConfig()));
            TestCaseSavedFilter filter = TestCaseSavedFilter.builder()
                    .projectId(request.projectId())
                    .userId(userId)
                    .name(request.name())
                    .description(request.description())
                    .filterConfig(configJson)
                    .isPublic(request.isPublic())
                    .build();
            return filterRepository.save(filter)
                    .map(this::toFilterResponse);
        } catch (Exception e) {
            return Mono.error(e);
        }
    }

    /**
     * Получить доступные фильтры.
     */
    public Flux<SavedFilterResponse> getAvailableFilters(UUID projectId, String userId) {
        return filterRepository.findByUserId(userId)
                .map(this::toFilterResponse);
    }

    /**
     * Удалить фильтр.
     */
    @Transactional
    public Mono<Void> deleteFilter(UUID filterId, String userId) {
        return filterRepository.deleteByIdAndUserId(filterId, userId).then();
    }

    private SavedFilterResponse toFilterResponse(TestCaseSavedFilter filter) {
        try {
            Map<String, Object> config = objectMapper.readValue(
                    filter.getFilterConfig().asString(),
                    new TypeReference<Map<String, Object>>() {}
            );
            return new SavedFilterResponse(
                    filter.getId(),
                    filter.getProjectId(),
                    filter.getUserId(),
                    filter.getName(),
                    filter.getDescription(),
                    config,
                    filter.isPublic(),
                    filter.getCreatedAt(),
                    filter.getUpdatedAt()
            );
        } catch (Exception e) {
            log.error("Error parsing filter config", e);
            return new SavedFilterResponse(
                    filter.getId(),
                    filter.getProjectId(),
                    filter.getUserId(),
                    filter.getName(),
                    filter.getDescription(),
                    Map.of(),
                    filter.isPublic(),
                    filter.getCreatedAt(),
                    filter.getUpdatedAt()
            );
        }
    }

    // ==================== Labels ====================

    /**
     * Создать лейбл.
     */
    @Transactional
    public Mono<LabelResponse> createLabel(UUID projectId, LabelRequest request, String userId) {
        return labelRepository.existsByProjectIdAndName(projectId, request.name())
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(new IllegalArgumentException("Label with name '" + request.name() + "' already exists"));
                    }
                    TestCaseLabel label = TestCaseLabel.builder()
                            .projectId(projectId)
                            .name(request.name())
                            .color(request.color() != null ? request.color() : "#6c757d")
                            .icon(request.icon())
                            .description(request.description())
                            .priority(request.priority())
                            .createdBy(userId)
                            .build();
                    return labelRepository.save(label);
                })
                .map(this::toLabelResponse);
    }

    /**
     * Получить лейблы проекта.
     */
    public Flux<LabelResponse> getProjectLabels(UUID projectId) {
        return labelRepository.findByProjectIdOrderByPriorityAscNameAsc(projectId)
                .map(this::toLabelResponse);
    }

    /**
     * Обновить лейбл.
     */
    @Transactional
    public Mono<LabelResponse> updateLabel(UUID labelId, LabelRequest request) {
        return labelRepository.findById(labelId)
                .flatMap(label -> {
                    label.setName(request.name());
                    label.setColor(request.color());
                    label.setIcon(request.icon());
                    label.setDescription(request.description());
                    label.setPriority(request.priority());
                    return labelRepository.save(label);
                })
                .map(this::toLabelResponse);
    }

    /**
     * Удалить лейбл.
     */
    @Transactional
    public Mono<Void> deleteLabel(UUID labelId, UUID projectId) {
        return labelRepository.deleteByIdAndProjectId(labelId, projectId).then();
    }

    private LabelResponse toLabelResponse(TestCaseLabel label) {
        return new LabelResponse(
                label.getId(),
                label.getProjectId(),
                label.getName(),
                label.getColor(),
                label.getIcon(),
                label.getDescription(),
                label.getPriority(),
                label.getCreatedBy(),
                label.getCreatedAt()
        );
    }

    // ==================== Bulk Operations ====================

    /**
     * Выполнить массовую операцию.
     */
    @Transactional
    public Mono<BulkOperationResponse> executeBulkOperation(
            UUID projectId,
            BulkOperationRequest request,
            String userId
    ) {
        // Создаём запись об операции
        try {
            Json configJson = Json.of(objectMapper.writeValueAsString(request.operationConfig()));
            TestCaseBulkOperation operation = TestCaseBulkOperation.builder()
                    .projectId(projectId)
                    .userId(userId)
                    .operationType(request.operationType())
                    .targetIds(request.targetIds().toArray(new UUID[0]))
                    .operationConfig(configJson)
                    .totalCount(request.targetIds().size())
                    .status(TestCaseBulkOperation.Status.PROCESSING)
                    .startedAt(OffsetDateTime.now())
                    .build();

            return bulkOperationRepository.save(operation)
                    .flatMap(op -> executeBulkOperationInternal(op, request.operationConfig()))
                    .map(this::toBulkOperationResponse);
        } catch (Exception e) {
            return Mono.error(e);
        }
    }

    private Mono<TestCaseBulkOperation> executeBulkOperationInternal(
            TestCaseBulkOperation operation,
            Map<String, Object> config
    ) {
        List<UUID> targetIds = Arrays.asList(operation.getTargetIds());
        
        return Flux.fromIterable(targetIds)
                .flatMap(testCaseId -> processSingleBulkItem(testCaseId, operation.getOperationType(), config))
                .collectList()
                .flatMap(results -> {
                    int successCount = (int) results.stream().filter(r -> r).count();
                    int errorCount = results.size() - successCount;
                    
                    operation.setProcessedCount(results.size());
                    operation.setSuccessCount(successCount);
                    operation.setErrorCount(errorCount);
                    operation.setStatus(errorCount == 0 ? TestCaseBulkOperation.Status.COMPLETED : TestCaseBulkOperation.Status.COMPLETED);
                    operation.setCompletedAt(OffsetDateTime.now());
                    
                    return bulkOperationRepository.save(operation);
                })
                .onErrorResume(e -> {
                    operation.setStatus(TestCaseBulkOperation.Status.FAILED);
                    operation.setCompletedAt(OffsetDateTime.now());
                    return bulkOperationRepository.save(operation);
                });
    }

    private Mono<Boolean> processSingleBulkItem(
            UUID testCaseId,
            TestCaseBulkOperation.OperationType operationType,
            Map<String, Object> config
    ) {
        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    try {
                        switch (operationType) {
                            case STATUS_CHANGE:
                                testCase.setStatus(TestCase.TestCaseStatus.valueOf((String) config.get("status")));
                                break;
                            case PRIORITY_CHANGE:
                                testCase.setPriority(TestCase.Priority.valueOf((String) config.get("priority")));
                                break;
                            case TYPE_CHANGE:
                                testCase.setType(TestCase.TestType.valueOf((String) config.get("type")));
                                break;
                            case OWNER_CHANGE:
                                // owner field would need to be added to TestCase
                                break;
                            case AUTOMATION_STATUS_CHANGE:
                                // automationStatus field handling
                                break;
                            case DELETE:
                                return testCaseRepository.delete(testCase).thenReturn(true);
                            case ARCHIVE:
                                testCase.setStatus(TestCase.TestCaseStatus.ARCHIVED);
                                break;
                            case RESTORE:
                                testCase.setStatus(TestCase.TestCaseStatus.ACTIVE);
                                break;
                            default:
                                return Mono.just(false);
                        }
                        return testCaseRepository.save(testCase).thenReturn(true);
                    } catch (Exception e) {
                        log.error("Error processing bulk operation for test case {}", testCaseId, e);
                        return Mono.just(false);
                    }
                })
                .defaultIfEmpty(false);
    }

    /**
     * Получить статус операции.
     */
    public Mono<BulkOperationResponse> getOperationStatus(UUID operationId) {
        return bulkOperationRepository.findById(operationId)
                .map(this::toBulkOperationResponse);
    }

    /**
     * Получить историю операций.
     */
    public Flux<BulkOperationResponse> getOperationHistory(UUID projectId) {
        return bulkOperationRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
                .map(this::toBulkOperationResponse);
    }

    private BulkOperationResponse toBulkOperationResponse(TestCaseBulkOperation operation) {
        return new BulkOperationResponse(
                operation.getId(),
                operation.getProjectId(),
                operation.getUserId(),
                operation.getOperationType(),
                operation.getTotalCount(),
                operation.getProcessedCount(),
                operation.getSuccessCount(),
                operation.getErrorCount(),
                operation.getStatus(),
                List.of(), // errors would be parsed from errorDetails
                operation.getCreatedAt(),
                operation.getCompletedAt()
        );
    }

    // ==================== Analytics ====================

    /**
     * Получить аналитику проекта.
     */
    public Mono<ProjectAnalyticsResponse> getProjectAnalytics(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCase.TestCaseStatus.ACTIVE),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCase.TestCaseStatus.DRAFT),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCase.TestCaseStatus.ARCHIVED),
                metricsRepository.getAveragePassRateByProjectId(projectId),
                metricsRepository.countFlakyTestCases(projectId, 0.3),
                projectRepository.findById(projectId)
        ).map(tuple -> {
            long total = tuple.getT1();
            long active = tuple.getT2();
            long draft = tuple.getT3();
            long archived = tuple.getT4();
            Double avgPassRate = tuple.getT5() != null ? tuple.getT5() * 100 : 0.0;
            long flakyCount = tuple.getT6();
            TestCaseProject project = tuple.getT7();

            return new ProjectAnalyticsResponse(
                    projectId,
                    project != null ? project.getName() : "Unknown",
                    (int) total,
                    (int) active,
                    (int) draft,
                    (int) archived,
                    0, // automatedCount
                    0, // totalRuns
                    0, // activeRuns
                    0, // totalSuites
                    0, // totalDefects
                    0, // openDefects
                    avgPassRate,
                    null, // avgExecutionTimeSeconds
                    0.0, // coveragePercentage
                    (int) flakyCount,
                    0, // staleTestsCount
                    null, // lastRunAt
                    List.of(new StatusDistribution("ACTIVE", (int) active),
                            new StatusDistribution("DRAFT", (int) draft),
                            new StatusDistribution("ARCHIVED", (int) archived)),
                    List.of(),
                    List.of()
            );
        });
    }

    /**
     * Получить дашборд.
     */
    public Mono<DashboardResponse> getDashboard(UUID projectId, String userId) {
        return Mono.zip(
                getSummaryStats(projectId),
                getRecentActivities(projectId, 10).collectList(),
                getPassRateTrend(projectId, 30).collectList(),
                getFlakyTestCases(projectId, 0.3, 5).collectList(),
                getStaleTestCases(projectId, 30, 5).collectList(),
                getUpcomingSchedules(projectId, 5).collectList()
        ).map(tuple -> new DashboardResponse(
                tuple.getT1(),
                tuple.getT2(),
                tuple.getT3(),
                tuple.getT4(),
                tuple.getT5(),
                tuple.getT6()
        ));
    }

    private Mono<SummaryStats> getSummaryStats(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                favoriteRepository.findByUserId("system").count(),
                metricsRepository.getAveragePassRateByProjectId(projectId)
        ).map(tuple -> new SummaryStats(
                tuple.getT1().intValue(),
                0, // activeRuns
                0, // pendingApprovals
                0, // activeDefects
                tuple.getT3() != null ? tuple.getT3() * 100 : 0.0,
                0, // automatedCount
                0.0 // automationPercentage
        ));
    }

    private Flux<RecentActivity> getRecentActivities(UUID projectId, int limit) {
        // Would need activity log table
        return Flux.empty();
    }

    private Flux<TrendPoint> getPassRateTrend(UUID projectId, int days) {
        // Would need historical data
        return Flux.empty();
    }

    private Flux<FlakyTestCase> getFlakyTestCases(UUID projectId, double threshold, int limit) {
        return metricsRepository.findFlakyTestCases(threshold, limit)
                .flatMap(metrics -> testCaseRepository.findById(metrics.getTestCaseId())
                        .map(tc -> new FlakyTestCase(
                                tc.getId(),
                                tc.getTitle(),
                                metrics.getFlakyScore(),
                                metrics.getTotalExecutions(),
                                metrics.getPassRate()
                        )));
    }

    private Flux<StaleTestCase> getStaleTestCases(UUID projectId, int daysSinceExecution, int limit) {
        // Would need custom query for stale tests
        return Flux.empty();
    }

    private Flux<UpcomingSchedule> getUpcomingSchedules(UUID projectId, int limit) {
        // Would need schedule repository
        return Flux.empty();
    }

    // ==================== Clone ====================

    /**
     * Клонировать тест-кейс.
     */
    @Transactional
    public Mono<CloneResponse> cloneTestCase(CloneRequest request, String userId) {
        return testCaseRepository.findById(request.sourceTestCaseId())
                .flatMap(source -> {
                    TestCase clone = TestCase.builder()
                            .projectId(source.getProjectId())
                            .sourceId(source.getSourceId())
                            .title(request.newTitle() != null ? request.newTitle() : source.getTitle() + " (Copy)")
                            .description(source.getDescription())
                            .type(source.getType())
                            .priority(source.getPriority())
                            .status(TestCase.TestCaseStatus.DRAFT)
                            .preconditions(source.getPreconditions())
                            .stepsJson(source.getStepsJson())
                            .expectedResult(source.getExpectedResult())
                            .testDataJson(source.getTestDataJson())
                            .createdBy(userId)
                            .build();
                    
                    return testCaseRepository.save(clone)
                            .map(saved -> new CloneResponse(
                                    request.sourceTestCaseId(),
                                    saved.getId(),
                                    saved.getTitle()
                            ));
                });
    }

    // ==================== Quick Edit ====================

    /**
     * Быстрое редактирование поля.
     */
    @Transactional
    public Mono<QuickEditResponse> quickEdit(QuickEditRequest request, String userId) {
        return testCaseRepository.findById(request.testCaseId())
                .flatMap(testCase -> {
                    Object oldValue = getFieldValue(testCase, request.field());
                    setFieldValue(testCase, request.field(), request.newValue());
                    testCase.setUpdatedBy(userId);
                    testCase.setUpdatedAt(OffsetDateTime.now());
                    
                    return testCaseRepository.save(testCase)
                            .map(saved -> new QuickEditResponse(
                                    request.testCaseId(),
                                    request.field(),
                                    oldValue,
                                    request.newValue(),
                                    saved.getUpdatedAt()
                            ));
                });
    }

    private Object getFieldValue(TestCase testCase, String field) {
        return switch (field) {
            case "title" -> testCase.getTitle();
            case "description" -> testCase.getDescription();
            case "priority" -> testCase.getPriority();
            case "status" -> testCase.getStatus();
            case "type" -> testCase.getType();
            case "preconditions" -> testCase.getPreconditions();
            case "expectedResult" -> testCase.getExpectedResult();
            default -> null;
        };
    }

    private void setFieldValue(TestCase testCase, String field, Object value) {
        switch (field) {
            case "title" -> testCase.setTitle((String) value);
            case "description" -> testCase.setDescription((String) value);
            case "priority" -> testCase.setPriority(TestCase.Priority.valueOf((String) value));
            case "status" -> testCase.setStatus(TestCase.TestCaseStatus.valueOf((String) value));
            case "type" -> testCase.setType(TestCase.TestType.valueOf((String) value));
            case "preconditions" -> testCase.setPreconditions((String) value);
            case "expectedResult" -> testCase.setExpectedResult((String) value);
        }
    }
}