package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.api.dto.CloneDto.CloneRequest;
import com.svedentsov.qa.tms.api.dto.CloneDto.CloneResponse;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditResponse;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;

/**
 * Сервис для клонирования и быстрого редактирования тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CloneService {

    private final TestCaseRepository testCaseRepository;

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
                            .status(TestCaseStatus.DRAFT)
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

    @Transactional
    public Mono<QuickEditResponse> quickEdit(QuickEditRequest request, String userId) {
        return testCaseRepository.findById(request.testCaseId())
                .flatMap(testCase -> {
                    String normalizedField = normalizeQuickEditField(request.field());
                    validateQuickEditRequest(normalizedField, request.newValue());

                    Object oldValue = getFieldValue(testCase, normalizedField);
                    setFieldValue(testCase, normalizedField, request.newValue());
                    testCase.setUpdatedBy(userId);
                    testCase.setUpdatedAt(OffsetDateTime.now());

                    return testCaseRepository.save(testCase)
                            .map(saved -> new QuickEditResponse(
                                    request.testCaseId(),
                                    normalizedField,
                                    oldValue,
                                    request.newValue(),
                                    testCase.getUpdatedAt()
                            ));
                });
    }

    private String normalizeQuickEditField(String field) {
        if (field == null) {
            throw new IllegalArgumentException("Unsupported quick edit field: null");
        }

        String normalized = field.trim().toLowerCase();
        return switch (normalized) {
            case "expected_result", "expected-result" -> "expectedresult";
            case "preconditions" -> "preconditions";
            case "expectedresult" -> "expectedresult";
            case "title", "description", "status", "priority", "type" -> normalized;
            default -> normalized;
        };
    }

    private void validateQuickEditRequest(String field, Object newValue) {
        switch (field) {
            case "title", "description", "preconditions", "expectedresult" -> {
                // String-like fields intentionally allow null/blank.
            }
            case "priority" -> parsePriorityQuickEdit(newValue);
            case "status" -> parseStatusQuickEdit(newValue);
            case "type" -> parseTypeQuickEdit(newValue);
            default -> throw new IllegalArgumentException("Unsupported quick edit field: " + field);
        }
    }

    private String normalizeQuickEditStringValue(Object value) {
        if (value == null) {
            return null;
        }
        return value.toString().trim();
    }

    private String parseTextQuickEditValue(Object value) {
        return value == null ? null : value.toString();
    }

    private TestCaseStatus parseStatusQuickEdit(Object value) {
        String normalized = normalizeQuickEditStringValue(value);
        return TestCaseParsingUtil.parseTestStatus(normalized);
    }

    private TestType parseTypeQuickEdit(Object value) {
        String normalized = normalizeQuickEditStringValue(value);
        return TestCaseParsingUtil.parseTestTypeStrict(normalized);
    }

    private Priority parsePriorityQuickEdit(Object value) {
        String normalized = normalizeQuickEditStringValue(value);
        return TestCaseParsingUtil.parsePriorityStrict(normalized);
    }

    private Object getFieldValue(TestCase testCase, String field) {
        return switch (field) {
            case "title" -> testCase.getTitle();
            case "description" -> testCase.getDescription();
            case "priority" -> testCase.getPriority();
            case "status" -> testCase.getStatus();
            case "type" -> testCase.getType();
            case "preconditions" -> testCase.getPreconditions();
            case "expectedresult" -> testCase.getExpectedResult();
            default -> throw new IllegalArgumentException("Unsupported quick edit field: " + field);
        };
    }

    private void setFieldValue(TestCase testCase, String field, Object value) {
        switch (field) {
            case "title" -> testCase.setTitle(parseTextQuickEditValue(value));
            case "description" -> testCase.setDescription(parseTextQuickEditValue(value));
            case "preconditions" -> testCase.setPreconditions(parseTextQuickEditValue(value));
            case "expectedresult" -> testCase.setExpectedResult(parseTextQuickEditValue(value));
            case "priority" -> testCase.setPriority(parsePriorityQuickEdit(value));
            case "status" -> testCase.setStatus(parseStatusQuickEdit(value));
            case "type" -> testCase.setType(parseTypeQuickEdit(value));
            default -> throw new IllegalArgumentException("Unsupported quick edit field: " + field);
        }
    }
}
