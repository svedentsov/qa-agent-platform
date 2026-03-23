package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.api.dto.UpdateTestCaseRequest;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * Детектор изменений в тест-кейсах.
 * Выделен для переиспользования логики детектирования изменений
 * между TestCaseCrudService и TestCaseVersionService.
 */
@Component
public class TestCaseChangeDetector {

    /**
     * Определяет изменённые поля между существующим тест-кейсом и запросом на обновление.
     *
     * @param testCase существующий тест-кейс
     * @param request  запрос на обновление
     * @return множество имён изменённых полей
     */
    public Set<String> detectChanges(TestCase testCase, UpdateTestCaseRequest request) {
        Set<String> changedFields = new HashSet<>();

        if (request.title() != null && !request.title().equals(testCase.getTitle())) {
            changedFields.add("title");
        }
        if (request.description() != null && !request.description().equals(testCase.getDescription())) {
            changedFields.add("description");
        }
        if (request.priority() != null && !request.priority().equals(testCase.getPriority())) {
            changedFields.add("priority");
        }
        if (request.type() != null && !request.type().equals(testCase.getType())) {
            changedFields.add("type");
        }
        if (request.status() != null && !request.status().equals(testCase.getStatus())) {
            changedFields.add("status");
        }
        if (request.preconditions() != null && !request.preconditions().equals(testCase.getPreconditions())) {
            changedFields.add("preconditions");
        }
        if (request.expectedResult() != null && !request.expectedResult().equals(testCase.getExpectedResult())) {
            changedFields.add("expectedResult");
        }
        if (request.testData() != null && !equalsJson(testCase.getTestDataJson(), request.testData())) {
            changedFields.add("testData");
        }
        if (request.steps() != null && !equalsJson(testCase.getStepsJson(), request.steps())) {
            changedFields.add("steps");
        }

        return changedFields;
    }

    /**
     * Проверяет, есть ли изменения между тест-кейсом и запросом.
     *
     * @param testCase существующий тест-кейс
     * @param request  запрос на обновление
     * @return true, если есть хотя бы одно изменение
     */
    public boolean hasChanges(TestCase testCase, UpdateTestCaseRequest request) {
        return !detectChanges(testCase, request).isEmpty();
    }

    /**
     * Сравнивает JSON-поле с объектом.
     * Учитывает, что JSON может быть null или пустым.
     */
    private boolean equalsJson(Object jsonValue, Object requestValue) {
        if (jsonValue == null && requestValue == null) return true;
        if (jsonValue == null || requestValue == null) return false;
        
        String jsonStr = jsonValue.toString();
        String requestStr = requestValue.toString();
        
        // Нормализуем пустые значения
        if (isEmptyJson(jsonStr) && isEmptyJson(requestStr)) return true;
        
        return jsonStr.equals(requestStr);
    }

    private boolean isEmptyJson(String json) {
        return json == null || json.isBlank() || "null".equals(json) || "{}".equals(json) || "[]".equals(json);
    }
}