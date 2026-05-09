package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.QualityCheckDto;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class DraftGenerationQualityService {

    public QualityReport evaluate(
            List<TestCase> testCases,
            List<String> selectedTypes,
            boolean traceabilityCreated,
            boolean hasExtractedJson
    ) {
        List<QualityCheckDto> checks = List.of(
                check("JSON_SCHEMA", "Схема JSON", hasExtractedJson, true, "Структурированный результат сформирован"),
                check("DRAFT_ITEMS_KEY", "Ключ draftItems", testCases != null && !testCases.isEmpty(), true, "Черновики не были сгенерированы"),
                check("RUSSIAN_LANGUAGE", "Русский язык", hasMostlyRussianText(testCases), false, "Часть названий или описаний может быть не на русском языке"),
                check("TYPE_FILTER_MATCH", "Типы соответствуют фильтрам", typesMatch(testCases, selectedTypes), true, "Сгенерированный тип выходит за выбранные фильтры"),
                check("NO_DUPLICATES", "Нет дублей", hasNoDuplicates(testCases), true, "Найдены дубли названий черновиков"),
                check("NO_EMPTY_DESCRIPTIONS", "Нет пустых описаний", hasNoEmptyDescriptions(testCases), true, "В части черновиков пустые описания"),
                check("SAVED_AS_DRAFT", "Сохранено как черновик", savedAsDraft(testCases), true, "Часть тест-кейсов сохранена не в статусе черновика"),
                check("EMPTY_STEPS", "Пустые шаги", !hasEmptySteps(testCases), false, "Черновики пока не содержат шаги выполнения"),
                check("TRACEABILITY_CREATED", "Связи трассируемости созданы", traceabilityCreated, true, "Связи трассируемости не были созданы")
        );

        boolean hasBlockingFail = checks.stream()
                .anyMatch(check -> check.blocking() && "FAIL".equals(check.status()));
        boolean hasWarning = checks.stream().anyMatch(check -> "WARNING".equals(check.status()));

        String verdict = hasBlockingFail ? "FAIL" : hasWarning ? "WARNING" : "PASS";
        return new QualityReport(verdict, checks);
    }

    private QualityCheckDto check(String code, String title, boolean pass, boolean blocking, String failDetails) {
        String status;
        if (pass) {
            status = "PASS";
        } else {
            status = blocking ? "FAIL" : "WARNING";
        }
        return new QualityCheckDto(code, title, status, blocking, pass ? null : failDetails);
    }

    private boolean hasMostlyRussianText(List<TestCase> testCases) {
        if (testCases == null || testCases.isEmpty()) {
            return false;
        }
        long withCyrillic = testCases.stream()
                .filter(testCase -> containsCyrillic(safe(testCase.getTitle()) + " " + safe(testCase.getDescription())))
                .count();
        return withCyrillic >= Math.max(1, Math.ceil(testCases.size() * 0.6));
    }

    private boolean containsCyrillic(String value) {
        return value != null && value.codePoints().anyMatch(codePoint ->
                (codePoint >= 0x0400 && codePoint <= 0x04FF)
                        || (codePoint >= 0x0500 && codePoint <= 0x052F));
    }

    private boolean typesMatch(List<TestCase> testCases, List<String> selectedTypes) {
        if (testCases == null || testCases.isEmpty()) {
            return false;
        }
        if (selectedTypes == null || selectedTypes.isEmpty()) {
            return true;
        }
        Set<String> allowed = new HashSet<>(selectedTypes.stream()
                .map(type -> type.toUpperCase(Locale.ROOT))
                .toList());
        return testCases.stream()
                .allMatch(testCase -> testCase.getType() != null
                        && allowed.contains(testCase.getType().name().toUpperCase(Locale.ROOT)));
    }

    private boolean hasNoDuplicates(List<TestCase> testCases) {
        if (testCases == null) {
            return false;
        }
        Set<String> titles = new HashSet<>();
        for (TestCase testCase : testCases) {
            String normalized = safe(testCase.getTitle()).trim().toLowerCase(Locale.ROOT);
            if (!normalized.isBlank() && !titles.add(normalized)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasNoEmptyDescriptions(List<TestCase> testCases) {
        return testCases != null
                && !testCases.isEmpty()
                && testCases.stream().allMatch(testCase -> !safe(testCase.getDescription()).isBlank());
    }

    private boolean savedAsDraft(List<TestCase> testCases) {
        return testCases != null
                && !testCases.isEmpty()
                && testCases.stream().allMatch(testCase -> testCase.getStatus() == TestCaseStatus.DRAFT);
    }

    private boolean hasEmptySteps(List<TestCase> testCases) {
        if (testCases == null || testCases.isEmpty()) {
            return true;
        }
        return testCases.stream().anyMatch(testCase ->
                isEmptyJsonArray(testCase.getStepsJson()) || safe(testCase.getExpectedResult()).isBlank());
    }

    private boolean isEmptyJsonArray(Json json) {
        if (json == null) {
            return true;
        }
        String value = json.asString();
        return value == null || value.isBlank() || "[]".equals(value.trim()) || "null".equalsIgnoreCase(value.trim());
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    public record QualityReport(String verdict, List<QualityCheckDto> checks) {
    }
}
