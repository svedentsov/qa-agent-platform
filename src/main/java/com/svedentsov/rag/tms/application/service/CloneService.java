package com.svedentsov.rag.tms.application.service;

import com.svedentsov.rag.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.rag.tms.api.dto.CloneDto.CloneRequest;
import com.svedentsov.rag.tms.api.dto.CloneDto.CloneResponse;
import com.svedentsov.rag.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.rag.tms.api.dto.QuickEditDto.QuickEditResponse;
import com.svedentsov.rag.tms.domain.testcase.entity.TestCase;
import com.svedentsov.rag.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.rag.tms.domain.testcase.repository.TestCaseRepository;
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
                                    testCase.getUpdatedAt()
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
            case "priority" -> testCase.setPriority(TestCaseParsingUtil.parsePriority((String) value));
            case "status" -> testCase.setStatus(TestCaseStatus.valueOf((String) value));
            case "type" -> testCase.setType(TestCaseParsingUtil.parseTestType((String) value));
            case "preconditions" -> testCase.setPreconditions((String) value);
            case "expectedResult" -> testCase.setExpectedResult((String) value);
        }
    }
}