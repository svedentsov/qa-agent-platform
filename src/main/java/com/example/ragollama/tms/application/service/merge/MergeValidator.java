package com.example.ragollama.tms.application.service.merge;

import com.example.ragollama.tms.api.dto.MergeDtos.MergeOptions;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Валидатор для операций объединения тест-кейсов.
 * <p>
 * Проверяет:
 * - Минимальное количество тест-кейсов
 * - Принадлежность одному проекту
 * - Статус тест-кейсов
 * - Отсутствие дубликатов
 */
@Slf4j
@Component
public class MergeValidator {

    private static final int MIN_TEST_CASES = 2;
    private static final int MAX_TEST_CASES = 50;

    /**
     * Результат валидации.
     */
    public record ValidationResult(
            boolean valid,
            String errorCode,
            String errorMessage,
            Map<String, Object> details
    ) {
        public static ValidationResult success() {
            return new ValidationResult(true, null, null, Map.of());
        }

        public static ValidationResult error(String code, String message) {
            return new ValidationResult(false, code, message, Map.of());
        }

        public static ValidationResult error(String code, String message, Map<String, Object> details) {
            return new ValidationResult(false, code, message, details);
        }
    }

    /**
     * Валидирует список ID тест-кейсов для объединения.
     *
     * @param testCaseIds список ID тест-кейсов
     * @return результат валидации
     */
    public ValidationResult validateIds(List<UUID> testCaseIds) {
        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return ValidationResult.error("EMPTY_LIST", "Список тест-кейсов не может быть пустым");
        }

        if (testCaseIds.size() < MIN_TEST_CASES) {
            return ValidationResult.error("INSUFFICIENT_TEST_CASES",
                    String.format("Минимум %d тест-кейса для объединения, получено: %d",
                            MIN_TEST_CASES, testCaseIds.size()));
        }

        if (testCaseIds.size() > MAX_TEST_CASES) {
            return ValidationResult.error("TOO_MANY_TEST_CASES",
                    String.format("Максимум %d тест-кейсов для объединения, получено: %d",
                            MAX_TEST_CASES, testCaseIds.size()));
        }

        // Проверка дубликатов
        Set<UUID> uniqueIds = new HashSet<>(testCaseIds);
        if (uniqueIds.size() < testCaseIds.size()) {
            List<UUID> duplicates = findDuplicates(testCaseIds);
            return ValidationResult.error("DUPLICATE_IDS",
                    "Обнаружены дубликаты ID тест-кейсов",
                    Map.of("duplicates", duplicates));
        }

        return ValidationResult.success();
    }

    /**
     * Валидирует загруженные тест-кейсы.
     *
     * @param testCases    загруженные тест-кейсы
     * @param requestedIds запрошенные ID
     * @param projectId    ID проекта
     * @return результат валидации
     */
    public ValidationResult validateTestCases(
            List<TestCase> testCases,
            List<UUID> requestedIds,
            UUID projectId) {

        // Проверяем, что все тест-кейсы найдены
        if (testCases.isEmpty()) {
            return ValidationResult.error("NO_TEST_CASES_FOUND", "Не найдены тест-кейсы для объединения");
        }

        Set<UUID> foundIds = testCases.stream()
                .map(TestCase::getId)
                .collect(Collectors.toSet());

        List<UUID> missingIds = requestedIds.stream()
                .filter(id -> !foundIds.contains(id))
                .toList();

        if (!missingIds.isEmpty()) {
            return ValidationResult.error("TEST_CASES_NOT_FOUND",
                    "Некоторые тест-кейсы не найдены",
                    Map.of("missingIds", missingIds));
        }

        // Проверяем принадлежность проекту
        if (projectId != null) {
            List<TestCase> wrongProject = testCases.stream()
                    .filter(tc -> !projectId.equals(tc.getProjectId()))
                    .toList();

            if (!wrongProject.isEmpty()) {
                return ValidationResult.error("PROJECT_MISMATCH",
                        "Некоторые тест-кейсы принадлежат другому проекту",
                        Map.of("wrongProjectTestCases", wrongProject.stream()
                                .map(tc -> Map.of("id", tc.getId(), "title", tc.getTitle()))
                                .toList()));
            }
        }

        // Проверяем статусы
        List<TestCase> archived = testCases.stream()
                .filter(tc -> tc.getStatus() == TestCaseStatus.ARCHIVED)
                .toList();

        if (!archived.isEmpty()) {
            return ValidationResult.error("ARCHIVED_TEST_CASES",
                    "Нельзя объединить архивированные тест-кейсы",
                    Map.of("archivedTestCases", archived.stream()
                            .map(tc -> Map.of("id", tc.getId(), "title", tc.getTitle()))
                            .toList()));
        }

        return ValidationResult.success();
    }

    /**
     * Валидирует опции объединения.
     *
     * @param options опции объединения
     * @return результат валидации
     */
    public ValidationResult validateOptions(MergeOptions options) {
        if (options == null) {
            return ValidationResult.success(); // Используются значения по умолчанию
        }

        if (options.mergeReason() != null && options.mergeReason().length() > 1000) {
            return ValidationResult.error("REASON_TOO_LONG",
                    "Причина объединения не может превышать 1000 символов");
        }

        if (options.customTitle() != null && options.customTitle().length() > 500) {
            return ValidationResult.error("TITLE_TOO_LONG",
                    "Заголовок не может превышать 500 символов");
        }

        return ValidationResult.success();
    }

    /**
     * Проверяет возможность отката объединения.
     *
     * @param mergedTestCaseId  ID объединённого тест-кейса
     * @param sourceTestCaseIds ID исходных тест-кейсов
     * @return результат валидации
     */
    public ValidationResult validateRollbackPossible(
            UUID mergedTestCaseId,
            List<UUID> sourceTestCaseIds) {

        if (mergedTestCaseId == null) {
            return ValidationResult.error("NO_MERGED_TEST_CASE",
                    "ID объединённого тест-кейса не указан");
        }

        if (sourceTestCaseIds == null || sourceTestCaseIds.isEmpty()) {
            return ValidationResult.error("NO_SOURCE_TEST_CASES",
                    "Список исходных тест-кейсов пуст");
        }

        return ValidationResult.success();
    }

    // ==================== Private Methods ====================

    private List<UUID> findDuplicates(List<UUID> ids) {
        Map<UUID, Long> counts = ids.stream()
                .collect(Collectors.groupingBy(id -> id, Collectors.counting()));

        return counts.entrySet().stream()
                .filter(e -> e.getValue() > 1)
                .map(Map.Entry::getKey)
                .toList();
    }
}