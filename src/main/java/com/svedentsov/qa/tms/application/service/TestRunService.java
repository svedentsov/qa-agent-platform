package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.tms.domain.testplan.repository.TestPlanItemRepository;
import com.svedentsov.qa.tms.domain.testrun.entity.TestRun;
import com.svedentsov.qa.tms.domain.testrun.entity.TestRunResult;
import com.svedentsov.qa.tms.domain.testrun.repository.TestRunRepository;
import com.svedentsov.qa.tms.domain.testrun.repository.TestRunResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Сервис для управления тестовыми прогонами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestRunService {

    private final TestRunRepository runRepository;
    private final TestRunResultRepository resultRepository;
    private final TestPlanItemRepository planItemRepository;

    // ==================== Run Operations ====================

    @Transactional
    public Mono<TestRun> createRun(TestRun run) {
        if (run.getCreatedAt() == null) {
            run.setCreatedAt(OffsetDateTime.now());
        }
        if (run.getUpdatedAt() == null) {
            run.setUpdatedAt(OffsetDateTime.now());
        }

        return runRepository.save(run)
                .flatMap(savedRun -> {
                    // Если указан план, создаём результаты для всех тест-кейсов из плана
                    if (savedRun.getPlanId() != null) {
                        return createResultsFromPlan(savedRun)
                                .then(Mono.just(savedRun));
                    }
                    return Mono.just(savedRun);
                })
                .doOnSuccess(r -> log.info("Создан тестовый прогон: {} (id={})", r.getName(), r.getId()));
    }

    private Mono<Void> createResultsFromPlan(TestRun run) {
        return planItemRepository.findAllByPlanIdAndIsEnabledTrueOrderBySortOrderAsc(run.getPlanId())
                .flatMap(item -> {
                    TestRunResult result = TestRunResult.builder()
                            .testRunId(run.getId())
                            .testCaseId(item.getTestCaseId())
                            .status(TestRunResult.ResultStatus.NOT_RUN)
                            .createdAt(OffsetDateTime.now())
                            .build();
                    return resultRepository.save(result);
                })
                .then()
                .doOnSuccess(v -> log.debug("Созданы результаты для прогона {} из плана {}", run.getId(), run.getPlanId()));
    }

    public Mono<TestRun> getRun(UUID id) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найдля: " + id)));
    }

    public Flux<TestRun> getRunsByProject(UUID projectId) {
        return runRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId);
    }

    public Flux<TestRun> getActiveRuns(UUID projectId) {
        return runRepository.findActiveByProjectId(projectId);
    }

    public Flux<TestRun> getRunsByPlan(UUID planId) {
        return runRepository.findAllByPlanIdOrderByCreatedAtDesc(planId);
    }

    @Transactional
    public Mono<TestRun> updateRun(UUID id, TestRun updates, String updatedBy) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найдля: " + id)))
                .flatMap(run -> {
                    if (updates.getName() != null) {
                        run.setName(updates.getName());
                    }
                    if (updates.getDescription() != null) {
                        run.setDescription(updates.getDescription());
                    }
                    if (updates.getPlannedStartDate() != null) {
                        run.setPlannedStartDate(updates.getPlannedStartDate());
                    }
                    if (updates.getPlannedEndDate() != null) {
                        run.setPlannedEndDate(updates.getPlannedEndDate());
                    }
                    if (updates.getEnvironment() != null) {
                        run.setEnvironment(updates.getEnvironment());
                    }
                    if (updates.getBrowser() != null) {
                        run.setBrowser(updates.getBrowser());
                    }
                    if (updates.getOs() != null) {
                        run.setOs(updates.getOs());
                    }
                    if (updates.getVersion() != null) {
                        run.setVersion(updates.getVersion());
                    }
                    if (updates.getConfiguration() != null) {
                        run.setConfiguration(updates.getConfiguration());
                    }
                    run.setUpdatedBy(updatedBy);
                    run.setUpdatedAt(OffsetDateTime.now());
                    return runRepository.save(run);
                });
    }

    @Transactional
    public Mono<TestRun> startRun(UUID id, String startedBy) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найдля: " + id)))
                .flatMap(run -> {
                    if (run.getStatus() != TestRun.RunStatus.PLANNED) {
                        return Mono.error(new IllegalStateException(
                                "Можно запустить только запланированный прогон"));
                    }
                    run.setStatus(TestRun.RunStatus.IN_PROGRESS);
                    run.setActualStartDate(OffsetDateTime.now());
                    run.setUpdatedBy(startedBy);
                    run.setUpdatedAt(OffsetDateTime.now());
                    return runRepository.save(run);
                })
                .doOnSuccess(r -> log.info("Р—апущен тестовый прогон: {} (by {})", id, startedBy));
    }

    @Transactional
    public Mono<TestRun> completeRun(UUID id, String completedBy, String notes) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найдля: " + id)))
                .flatMap(run -> {
                    run.setStatus(TestRun.RunStatus.COMPLETED);
                    run.setActualEndDate(OffsetDateTime.now());
                    run.setCompletedBy(completedBy);
                    run.setCompletedAt(OffsetDateTime.now());
                    run.setCompletionNotes(notes);
                    run.setUpdatedBy(completedBy);
                    run.setUpdatedAt(OffsetDateTime.now());
                    return runRepository.save(run);
                })
                .doOnSuccess(r -> log.info("Завершён тестовый прогон: {} (by {})", id, completedBy));
    }

    @Transactional
    public Mono<TestRun> cancelRun(UUID id, String cancelledBy) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найден: " + id)))
                .flatMap(run -> {
                    run.setStatus(TestRun.RunStatus.CANCELLED);
                    run.setActualEndDate(OffsetDateTime.now());
                    run.setCompletedBy(cancelledBy);
                    run.setCompletedAt(OffsetDateTime.now());
                    run.setUpdatedBy(cancelledBy);
                    run.setUpdatedAt(OffsetDateTime.now());
                    return runRepository.save(run);
                })
                .doOnSuccess(r -> log.info("Отменён тестовый прогон: {} (by {})", id, cancelledBy));
    }

    @Transactional
    public Mono<Void> deleteRun(UUID id) {
        return resultRepository.deleteAllByTestRunId(id)
                .then(runRepository.deleteById(id))
                .doOnSuccess(v -> log.info("Удалён тестовый прогон: {}", id));
    }

    @Transactional
    public Mono<TestRun> cloneRun(UUID id, String newName, String clonedBy) {
        return runRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тестовый прогон не найден: " + id)))
                .flatMap(originalRun -> {
                    // Создаём копию прогона
                    TestRun clonedRun = TestRun.builder()
                            .projectId(originalRun.getProjectId())
                            .planId(originalRun.getPlanId())
                            .name(newName != null ? newName : originalRun.getName() + " (копия)")
                            .description(originalRun.getDescription())
                            .type(originalRun.getType())
                            .status(TestRun.RunStatus.PLANNED)
                            .plannedStartDate(originalRun.getPlannedStartDate())
                            .plannedEndDate(originalRun.getPlannedEndDate())
                            .environment(originalRun.getEnvironment())
                            .browser(originalRun.getBrowser())
                            .os(originalRun.getOs())
                            .version(originalRun.getVersion())
                            .buildNumber(originalRun.getBuildNumber())
                            .branch(originalRun.getBranch())
                            .configuration(originalRun.getConfiguration())
                            .createdBy(clonedBy)
                            .createdAt(OffsetDateTime.now())
                            .updatedBy(clonedBy)
                            .updatedAt(OffsetDateTime.now())
                            .build();

                    return runRepository.save(clonedRun)
                            .flatMap(savedRun -> {
                                // Клонируем результаты оригинального прогона
                                return resultRepository.findAllByTestRunIdOrderByCreatedAtAsc(id)
                                        .flatMap(originalResult -> {
                                            TestRunResult clonedResult = TestRunResult.builder()
                                                    .testRunId(savedRun.getId())
                                                    .testCaseId(originalResult.getTestCaseId())
                                                    .status(TestRunResult.ResultStatus.NOT_RUN)
                                                    .createdAt(OffsetDateTime.now())
                                                    .build();
                                            return resultRepository.save(clonedResult);
                                        })
                                        .then(Mono.just(savedRun));
                            });
                })
                .doOnSuccess(r -> log.info("Клонирован тестовый прогон: {} -> {} (by {})", id, r.getId(), clonedBy));
    }

    // ==================== Result Operations ====================

    public Flux<TestRunResult> getRunResults(UUID runId) {
        return resultRepository.findAllByTestRunIdOrderByCreatedAtAsc(runId);
    }

    public Mono<TestRunResult> getResult(UUID resultId) {
        return resultRepository.findById(resultId)
                .switchIfEmpty(Mono.error(new NotFoundException("Результат не найден: " + resultId)));
    }

    @Transactional
    public Mono<TestRunResult> updateResult(UUID resultId, TestRunResult updates, String executedBy) {
        return resultRepository.findById(resultId)
                .switchIfEmpty(Mono.error(new NotFoundException("Результат не найден: " + resultId)))
                .flatMap(result -> {
                    boolean wasNotExecuted = result.getStatus() == TestRunResult.ResultStatus.NOT_RUN;

                    if (updates.getStatus() != null) {
                        result.setStatus(updates.getStatus());
                    }
                    if (updates.getActualResult() != null) {
                        result.setActualResult(updates.getActualResult());
                    }
                    if (updates.getComments() != null) {
                        result.setComments(updates.getComments());
                    }
                    if (updates.getDefects() != null) {
                        result.setDefects(updates.getDefects());
                    }
                    if (updates.getStepsResults() != null) {
                        result.setStepsResults(updates.getStepsResults());
                    }
                    if (updates.getAttachments() != null) {
                        result.setAttachments(updates.getAttachments());
                    }
                    if (updates.getTestDataUsed() != null) {
                        result.setTestDataUsed(updates.getTestDataUsed());
                    }
                    if (updates.getDurationSeconds() != null) {
                        result.setDurationSeconds(updates.getDurationSeconds());
                    }
                    if (updates.getAutomatedLog() != null) {
                        result.setAutomatedLog(updates.getAutomatedLog());
                    }
                    if (updates.getStackTrace() != null) {
                        result.setStackTrace(updates.getStackTrace());
                    }

                    // Если первый раз выполняется
                    if (wasNotExecuted && updates.getStatus() != null && updates.getStatus() != TestRunResult.ResultStatus.NOT_RUN) {
                        result.setStartedAt(OffsetDateTime.now());
                        result.setCompletedAt(OffsetDateTime.now());
                        result.setExecutedBy(executedBy);
                        result.setExecutedAt(OffsetDateTime.now());
                    }

                    result.setUpdatedAt(OffsetDateTime.now());
                    return resultRepository.save(result);
                })
                .doOnSuccess(r -> log.debug("Обновлён результат {} тест-кейса {}", resultId, r.getTestCaseId()));
    }

    @Transactional
    public Mono<TestRunResult> executeTest(
            UUID runId,
            UUID testCaseId,
            TestRunResult.ResultStatus status,
            String actualResult,
            String comments,
            String executedBy) {

        if (status == null) {
            return Mono.error(new IllegalArgumentException("Execution status is required"));
        }
        if (status == TestRunResult.ResultStatus.NOT_RUN) {
            return Mono.error(new IllegalArgumentException("Execution status NOT_RUN is not allowed"));
        }
        if ((status == TestRunResult.ResultStatus.FAILED || status == TestRunResult.ResultStatus.BLOCKED)
                && (actualResult == null || actualResult.isBlank())) {
            return Mono.error(new IllegalArgumentException(
                    "Execution actualResult is required for status " + status
            ));
        }

        return resultRepository.findByTestRunIdAndTestCaseId(runId, testCaseId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Результат для тест-кейса " + testCaseId + " в прогоне " + runId + " не найден")))
                .flatMap(result -> {
                    boolean isUnchanged = result.getStatus() == status
                            && Objects.equals(result.getActualResult(), actualResult)
                            && Objects.equals(result.getComments(), comments);

                    if (isUnchanged) {
                        return Mono.just(result);
                    }

                    result.setStatus(status);
                    result.setActualResult(actualResult);
                    result.setComments(comments);
                    if (result.getStartedAt() == null) {
                        result.setStartedAt(OffsetDateTime.now());
                    }
                    result.setCompletedAt(OffsetDateTime.now());
                    result.setExecutedBy(executedBy);
                    result.setExecutedAt(OffsetDateTime.now());
                    result.setUpdatedAt(OffsetDateTime.now());
                    return resultRepository.save(result);
                })
                .doOnSuccess(r -> log.info("Выполнен тест {} в прогоне {} со статусом {}",
                        testCaseId, runId, status));
    }

    public Mono<TestRunResult> getNextNotExecuted(UUID runId) {
        return resultRepository.findFirstNotExecuted(runId);
    }

    public Flux<TestRunResult> getExecutedResults(UUID runId) {
        return resultRepository.findExecutedByTestRunId(runId);
    }

    // ==================== Statistics ====================

    public Mono<RunStatistics> getRunStatistics(UUID runId) {
        return resultRepository.countByStatusForTestRun(runId)
                .collectMap(
                        TestRunResultRepository.StatusCount::getStatus,
                        TestRunResultRepository.StatusCount::getCount
                )
                .map(statusMap -> {
                    RunStatistics stats = new RunStatistics();
                    stats.setPassed(statusMap.getOrDefault("PASSED", 0L));
                    stats.setFailed(statusMap.getOrDefault("FAILED", 0L));
                    stats.setBlocked(statusMap.getOrDefault("BLOCKED", 0L));
                    stats.setSkipped(statusMap.getOrDefault("SKIPPED", 0L));
                    stats.setNotRun(statusMap.getOrDefault("NOT_RUN", 0L));
                    stats.setTotal(stats.getPassed() + stats.getFailed() + stats.getBlocked() +
                            stats.getSkipped() + stats.getNotRun());
                    stats.setExecuted(stats.getPassed() + stats.getFailed() + stats.getBlocked() + stats.getSkipped());
                    if (stats.getTotal() > 0) {
                        stats.setPassRate((stats.getPassed() * 100.0) / stats.getTotal());
                        stats.setProgressRate((stats.getExecuted() * 100.0) / stats.getTotal());
                    }
                    return stats;
                });
    }

    public Mono<Double> getAveragePassRate(UUID projectId) {
        return runRepository.calculateAveragePassRate(projectId);
    }

    /**
     * Статистика прогона.
     */
    @lombok.Data
    public static class RunStatistics {
        private long total;
        private long passed;
        private long failed;
        private long blocked;
        private long skipped;
        private long notRun;
        private long executed;
        private double passRate;
        private double progressRate;
    }
}

