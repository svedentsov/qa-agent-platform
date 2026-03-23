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
        return validateReferences(request.projectId(), request.sourceId())
                .then(Mono.defer(() -> {
                    TestCase testCase = mapper.toTestCaseEntity(request, createdBy);
                    return testCaseRepository.save(testCase);
                }))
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
                    // Создаём версию с текущим состоянием (до изменений)
                    return versionService.createVersion(id, TestCaseVersion.ChangeType.UPDATED, "Обновление тест-кейса", updatedBy)
                            .then(Mono.defer(() -> {
                                // Применяем изменения
                                mapper.updateTestCaseFromRequest(testCase, request);
                                testCase.updateBy(updatedBy);
                                return testCaseRepository.save(testCase);
                            }));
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
                    // Применяем решение ревью
                    applyReviewDecision(testCase, request.decision(), reviewer);
                    
                    return testCaseRepository.save(testCase)
                            .flatMap(saved -> createReviewRecord(id, request, reviewer)
                                    .thenReturn(saved));
                })
                .map(testCase -> {
                    log.info("Тест-кейс {} ревьюирован: {} (by {})", id, request.decision(), reviewer);
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    @Transactional
    public Mono<Void> deleteTestCase(UUID id, String deletedBy) {
        return testCaseRepository.findById(id)
                .flatMap(testCase -> testCaseRepository.deleteById(id))
                .doOnSuccess(v -> log.info("Удален тест-кейс: {} (by {})", id, deletedBy));
    }

    // ==================== Private Helper Methods ====================

    /**
     * Валидирует ссылки на проект и источник.
     */
    private Mono<Void> validateReferences(UUID projectId, UUID sourceId) {
        Mono<Boolean> projectCheck = projectRepository.existsById(projectId)
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + projectId));
                    }
                    return Mono.just(true);
                });

        Mono<Boolean> sourceCheck = sourceId != null
                ? sourceRepository.existsById(sourceId)
                        .flatMap(exists -> {
                            if (Boolean.FALSE.equals(exists)) {
                                return Mono.error(new NotFoundException("Источник не найден: " + sourceId));
                            }
                            return Mono.just(true);
                        })
                : Mono.just(true);

        return Mono.zip(projectCheck, sourceCheck).then();
    }

    /**
     * Применяет решение ревью к тест-кейсу.
     */
    private void applyReviewDecision(TestCase testCase, TestCaseReview.ReviewDecision decision, String reviewer) {
        switch (decision) {
            case APPROVED -> testCase.approveBy(reviewer);
            case REJECTED -> testCase.reject();
            case NEEDS_CHANGES -> testCase.sendForEditing();
        }
    }

    /**
     * Создаёт запись о ревью.
     */
    private Mono<TestCaseReview> createReviewRecord(UUID testCaseId, ReviewTestCaseRequest request, String reviewer) {
        TestCaseReview review = TestCaseReview.builder()
                .testCaseId(testCaseId)
                .reviewer(reviewer)
                .decision(request.decision())
                .comments(request.comments())
                .createdAt(java.time.OffsetDateTime.now())
                .build();
        return reviewRepository.save(review);
    }
}