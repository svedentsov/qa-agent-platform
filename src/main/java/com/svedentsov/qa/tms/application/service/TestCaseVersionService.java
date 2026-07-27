package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseVersion;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseVersionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления версиями тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseVersionService {

    private final TestCaseVersionRepository versionRepository;
    private final TestCaseRepository testCaseRepository;

    // ==================== Version Operations ====================

    public Flux<TestCaseVersion> getVersionHistory(UUID testCaseId) {
        return versionRepository.findAllByTestCaseIdOrderByVersionNumberDesc(testCaseId);
    }

    public Mono<TestCaseVersion> getVersion(UUID testCaseId, Integer versionNumber) {
        return versionRepository.findByTestCaseIdAndVersionNumber(testCaseId, versionNumber)
                .switchIfEmpty(Mono.error(new NotFoundException("Версия " + versionNumber + " не найдена для тест-кейса " + testCaseId)));
    }

    public Mono<TestCaseVersion> getLatestVersion(UUID testCaseId) {
        return versionRepository.findFirstByTestCaseIdOrderByVersionNumberDesc(testCaseId);
    }

    public Mono<TestCaseVersion> getFirstVersion(UUID testCaseId) {
        return versionRepository.findFirstByTestCaseIdOrderByVersionNumberAsc(testCaseId);
    }

    public Mono<Long> getVersionCount(UUID testCaseId) {
        return versionRepository.countByTestCaseId(testCaseId);
    }

    public Mono<Integer> getLatestVersionNumber(UUID testCaseId) {
        return versionRepository.findMaxVersionNumber(testCaseId);
    }

    // ==================== Version Comparison ====================

    public Mono<VersionDiff> compareVersions(UUID testCaseId, Integer version1, Integer version2) {
        return Mono.zip(
                getVersion(testCaseId, version1),
                getVersion(testCaseId, version2)
        ).map(tuple -> {
            TestCaseVersion v1 = tuple.getT1();
            TestCaseVersion v2 = tuple.getT2();
            return buildDiff(v1, v2);
        });
    }

    private VersionDiff buildDiff(TestCaseVersion v1, TestCaseVersion v2) {
        VersionDiff diff = new VersionDiff();
        diff.setVersion1(v1.getVersionNumber());
        diff.setVersion2(v2.getVersionNumber());

        if (!equals(v1.getTitle(), v2.getTitle())) {
            diff.addChange("title", v1.getTitle(), v2.getTitle());
        }
        if (!equals(v1.getDescription(), v2.getDescription())) {
            diff.addChange("description", v1.getDescription(), v2.getDescription());
        }
        if (v1.getType() != v2.getType()) {
            diff.addChange("type",
                    v1.getType() != null ? v1.getType().name() : null,
                    v2.getType() != null ? v2.getType().name() : null);
        }
        if (v1.getPriority() != v2.getPriority()) {
            diff.addChange("priority",
                    v1.getPriority() != null ? v1.getPriority().name() : null,
                    v2.getPriority() != null ? v2.getPriority().name() : null);
        }
        if (v1.getStatus() != v2.getStatus()) {
            diff.addChange("status",
                    v1.getStatus() != null ? v1.getStatus().name() : null,
                    v2.getStatus() != null ? v2.getStatus().name() : null);
        }
        if (!equals(v1.getPreconditions(), v2.getPreconditions())) {
            diff.addChange("preconditions", v1.getPreconditions(), v2.getPreconditions());
        }
        if (!equals(jsonValue(v1.getSteps()), jsonValue(v2.getSteps()))) {
            diff.addChange("steps", jsonValue(v1.getSteps()), jsonValue(v2.getSteps()));
        }
        if (!equals(v1.getExpectedResult(), v2.getExpectedResult())) {
            diff.addChange("expectedResult", v1.getExpectedResult(), v2.getExpectedResult());
        }
        if (!equals(jsonValue(v1.getTestData()), jsonValue(v2.getTestData()))) {
            diff.addChange("testData", jsonValue(v1.getTestData()), jsonValue(v2.getTestData()));
        }
        if (v1.getAutomated() != v2.getAutomated()) {
            diff.addChange("automated",
                    String.valueOf(v1.getAutomated()),
                    String.valueOf(v2.getAutomated()));
        }

        return diff;
    }

    private boolean equals(String s1, String s2) {
        if (s1 == null && s2 == null) return true;
        if (s1 == null || s2 == null) return false;
        return s1.equals(s2);
    }

    private String jsonValue(io.r2dbc.postgresql.codec.Json value) {
        return value != null ? value.asString() : null;
    }

    // ==================== Restore ====================

    @Transactional
    public Mono<TestCase> restoreVersion(UUID testCaseId, Integer versionNumber, String restoredBy) {
        return Mono.zip(
                        testCaseRepository.findById(testCaseId)
                                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + testCaseId))),
                        getVersion(testCaseId, versionNumber)
                ).flatMap(tuple -> {
                    TestCase testCase = tuple.getT1();
                    TestCaseVersion version = tuple.getT2();

                    // Восстанавливаем данные из версии
                    testCase.setTitle(version.getTitle());
                    testCase.setDescription(version.getDescription());
                    testCase.setType(version.getType());
                    testCase.setPriority(version.getPriority());
                    testCase.setPreconditions(version.getPreconditions());
                    testCase.setStepsJson(version.getSteps());
                    testCase.setExpectedResult(version.getExpectedResult());
                    testCase.setTestDataJson(version.getTestData());
                    testCase.setAutomated(version.getAutomated());
                    testCase.setUpdatedBy(restoredBy);
                    testCase.setUpdatedAt(OffsetDateTime.now());

                    return testCaseRepository.save(testCase);
                })
                .doOnSuccess(tc -> log.info("Восстановлена версия {} тест-кейса {} (by {})",
                        versionNumber, testCaseId, restoredBy));
    }

    // ==================== Version Creation ====================

    @Transactional
    public Mono<TestCaseVersion> createVersion(UUID testCaseId, TestCaseVersion.ChangeType changeType,
                                               String changeSummary, String changedBy) {
        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + testCaseId)))
                .flatMap(testCase -> {
                    return versionRepository.findMaxVersionNumber(testCaseId)
                            .defaultIfEmpty(0)
                            .flatMap(maxVersion -> {
                                TestCaseVersion version = TestCaseVersion.builder()
                                        .testCaseId(testCaseId)
                                        .versionNumber(maxVersion + 1)
                                        .title(testCase.getTitle())
                                        .description(testCase.getDescription())
                                        .type(testCase.getType())
                                        .priority(testCase.getPriority())
                                        .status(testCase.getStatus())
                                        .preconditions(testCase.getPreconditions())
                                        .steps(testCase.getStepsJson())
                                        .expectedResult(testCase.getExpectedResult())
                                        .testData(testCase.getTestDataJson())
                                        .automated(testCase.isAutomated())
                                        .changeType(changeType)
                                        .changeSummary(changeSummary)
                                        .changedBy(changedBy)
                                        .changedAt(OffsetDateTime.now())
                                        .build();

                                return versionRepository.save(version);
                            });
                })
                .doOnSuccess(v -> log.info("Создана версия {} тест-кейса {}", v.getVersionNumber(), testCaseId));
    }

    // ==================== Navigation ====================

    public Mono<TestCaseVersion> getPreviousVersion(UUID testCaseId, Integer currentVersion) {
        return versionRepository.findPreviousVersion(testCaseId, currentVersion);
    }

    public Mono<TestCaseVersion> getNextVersion(UUID testCaseId, Integer currentVersion) {
        return versionRepository.findNextVersion(testCaseId, currentVersion);
    }

    // ==================== History by User ====================

    public Flux<TestCaseVersion> getVersionsByUser(String changedBy, int limit) {
        return versionRepository.findByChangedBy(changedBy, limit);
    }

    /**
     * Различия между версиями.
     */
    @lombok.Data
    public static class VersionDiff {
        private Integer version1;
        private Integer version2;
        private java.util.List<FieldChange> diff = new java.util.ArrayList<>();

        public void addChange(String field, String oldValue, String newValue) {
            diff.add(new FieldChange(field, oldValue, newValue));
        }
    }

    @lombok.AllArgsConstructor
    @lombok.Data
    public static class FieldChange {
        private String field;
        private String oldValue;
        private String newValue;
    }
}
