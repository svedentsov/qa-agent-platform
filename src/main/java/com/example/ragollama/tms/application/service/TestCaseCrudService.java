package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.tms.api.dto.CreateTestCaseRequest;
import com.example.ragollama.tms.api.dto.ReviewTestCaseRequest;
import com.example.ragollama.tms.api.dto.TestCaseResponse;
import com.example.ragollama.tms.api.dto.UpdateTestCaseRequest;
import com.example.ragollama.tms.application.mapper.TestCaseMapper;
import com.example.ragollama.tms.domain.integration.repository.TestCaseProjectRepository;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseReview;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseVersion;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseReviewRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseSourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для CRUD операций с тест-кейсами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseCrudService {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseProjectRepository projectRepository;
    private final TestCaseSourceRepository sourceRepository;
    private final TestCaseReviewRepository reviewRepository;
    private final TestCaseVersionService versionService;
    private final TestCaseMapper mapper;

    @Transactional
    public Mono<TestCaseResponse> createTestCase(CreateTestCaseRequest request, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    if (request.sourceId() != null) {
                        return sourceRepository.existsById(request.sourceId())
                                .flatMap(sourceExists -> {
                                    if (Boolean.FALSE.equals(sourceExists)) {
                                        return Mono.error(new NotFoundException("Источник не найден: " + request.sourceId()));
                                    }
                                    return Mono.just(true);
                                });
                    }
                    return Mono.just(true);
                })
                .flatMap(exists -> {
                    TestCase testCase = mapper.toTestCaseEntity(request, createdBy);
                    testCase.setCreatedAt(OffsetDateTime.now());
                    testCase.setUpdatedAt(OffsetDateTime.now());
                    return testCaseRepository.save(testCase);
                })
                .map(testCase -> {
                    log.info("Создан тест-кейс: {} (id={})", testCase.getTitle(), testCase.getId());
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    public Mono<TestCaseResponse> getTestCase(UUID id) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .map(mapper::toTestCaseResponse);
    }

    public Flux<TestCaseResponse> getTestCasesByProject(UUID projectId) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(tc -> tc.getStatus() != TestCaseStatus.ARCHIVED)
                .map(mapper::toTestCaseResponse);
    }

    public Flux<TestCaseResponse> getTestCasesByDraft(UUID draftId) {
        return testCaseRepository.findAllByChecklistDraftIdOrderByCreatedAtAsc(draftId)
                .map(mapper::toTestCaseResponse);
    }

    public Flux<TestCaseResponse> getTestCasesBySource(UUID sourceId) {
        return testCaseRepository.findAllBySourceIdOrderByCreatedAtDesc(sourceId)
                .map(mapper::toTestCaseResponse);
    }

    @Transactional
    public Mono<TestCaseResponse> updateTestCase(UUID id, UpdateTestCaseRequest request, String updatedBy) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .flatMap(testCase -> {
                    return versionService.createVersion(id, TestCaseVersion.ChangeType.UPDATED, "Обновление тест-кейса", updatedBy)
                            .then(testCaseRepository.findById(id))
                            .flatMap(savedTestCase -> {
                                mapper.updateTestCaseFromRequest(savedTestCase, request);
                                savedTestCase.setUpdatedBy(updatedBy);
                                savedTestCase.setUpdatedAt(OffsetDateTime.now());
                                return testCaseRepository.save(savedTestCase);
                            });
                })
                .map(testCase -> {
                    log.info("Обновлен тест-кейс: {} (by {})", id, updatedBy);
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    @Transactional
    public Mono<TestCaseResponse> reviewTestCase(UUID id, ReviewTestCaseRequest request, String reviewer) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .flatMap(testCase -> {
                    TestCaseStatus newStatus;
                    if (request.decision() == TestCaseReview.ReviewDecision.APPROVED) {
                        newStatus = TestCaseStatus.ACTIVE;
                        testCase.setStatus(newStatus);
                        testCase.setApprovedBy(reviewer);
                        testCase.setApprovedAt(OffsetDateTime.now());
                    } else if (request.decision() == TestCaseReview.ReviewDecision.REJECTED) {
                        newStatus = TestCaseStatus.DRAFT;
                        testCase.setStatus(newStatus);
                    } else {
                        newStatus = TestCaseStatus.EDITING;
                        testCase.setStatus(newStatus);
                    }
                    testCase.setUpdatedAt(OffsetDateTime.now());
                    return testCaseRepository.save(testCase);
                })
                .flatMap(testCase -> {
                    TestCaseReview review = TestCaseReview.builder()
                            .testCaseId(id)
                            .reviewer(reviewer)
                            .decision(request.decision())
                            .comments(request.comments())
                            .createdAt(OffsetDateTime.now())
                            .build();
                    return reviewRepository.save(review)
                            .thenReturn(testCase);
                })
                .map(testCase -> {
                    log.info("Тест-кейс {} ревьюирован: {} (by {})", id, request.decision(), reviewer);
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    @Transactional
    public Mono<Void> deleteTestCase(UUID id) {
        return testCaseRepository.deleteById(id)
                .doOnSuccess(v -> log.info("Удален тест-кейс: {}", id));
    }

    public Mono<TestCase> getTestCaseEntity(UUID id) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)));
    }

    @Transactional
    public Mono<TestCase> saveTestCaseEntity(TestCase testCase) {
        testCase.setUpdatedAt(OffsetDateTime.now());
        return testCaseRepository.save(testCase);
    }
}