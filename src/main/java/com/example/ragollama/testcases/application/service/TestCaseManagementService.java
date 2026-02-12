package com.example.ragollama.testcases.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.application.mapper.TestCaseMapper;
import com.example.ragollama.testcases.domain.entity.*;
import com.example.ragollama.testcases.domain.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseManagementService {

    private final TestCaseProjectRepository projectRepository;
    private final TestCaseSourceRepository sourceRepository;
    private final ChecklistDraftRepository draftRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseReviewRepository reviewRepository;
    private final TestCaseWorkflowRepository workflowRepository;
    private final TestCaseMapper mapper;

    public Mono<ProjectResponse> createProject(CreateProjectRequest request, String createdBy) {
        return projectRepository.existsByName(request.name())
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(new IllegalArgumentException(
                                "Проект с названием '" + request.name() + "' уже существует"));
                    }
                    TestCaseProject project = mapper.toProjectEntity(request, createdBy);
                    return projectRepository.save(project);
                })
                .map(project -> {
                    log.info("Создан новый проект тест-кейсов: {} (id={})", project.getName(), project.getId());
                    return mapper.toProjectResponse(project, 0, 0, 0);
                });
    }

    public Flux<ProjectResponse> getAllProjects() {
        return projectRepository.findAllByOrderByCreatedAtDesc()
                .flatMap(this::toProjectWithStats);
    }

    public Flux<ProjectResponse> getActiveProjects() {
        return projectRepository.findAllByStatusOrderByCreatedAtDesc(TestCaseProject.ProjectStatus.ACTIVE)
                .flatMap(this::toProjectWithStats);
    }

    public Mono<ProjectResponse> getProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(this::toProjectWithStats);
    }

    private Mono<ProjectResponse> toProjectWithStats(TestCaseProject project) {
        return Mono.zip(
                testCaseRepository.countByProjectId(project.getId()).defaultIfEmpty(0L),
                testCaseRepository.countByProjectIdAndStatus(project.getId(), TestCase.TestCaseStatus.ACTIVE).defaultIfEmpty(0L),
                testCaseRepository.countByProjectIdAndStatus(project.getId(), TestCase.TestCaseStatus.DRAFT).defaultIfEmpty(0L)
        ).map(tuple -> mapper.toProjectResponse(project, tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    public Mono<Void> archiveProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ARCHIVED);
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект архивирован: {}", id))
                .then();
    }

    public Mono<Void> unarchiveProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект разархивирован: {}", id))
                .then();
    }

    public Mono<ProjectResponse> updateProject(UUID id, CreateProjectRequest request, String updatedBy) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setName(request.name());
                    project.setDescription(request.description());
                    project.setConfluenceUrl(request.confluenceUrl());
                    project.setJiraProjectKey(request.jiraProjectKey());
                    project.setUpdatedAt(java.time.Instant.now());
                    return projectRepository.save(project);
                })
                .flatMap(this::toProjectWithStats)
                .doOnSuccess(p -> log.info("Проект обновлен: {} (by {})", id, updatedBy));
    }

    public Mono<Void> deleteProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> projectRepository.delete(project))
                .doOnSuccess(v -> log.info("Проект удален: {}", id));
    }

    // ==================== Source Operations ====================

    public Mono<SourceResponse> importFromConfluence(ImportFromConfluenceRequest request, String content,
                                                     String contentHash, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    TestCaseSource source = mapper.toSourceEntity(request, content, contentHash, createdBy);
                    return sourceRepository.save(source);
                })
                .map(source -> {
                    log.info("Импортирован источник из Confluence: {} (id={})", source.getTitle(), source.getId());
                    return mapper.toSourceResponse(source);
                });
    }

    public Flux<SourceResponse> getSourcesByProject(UUID projectId) {
        return sourceRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .map(mapper::toSourceResponse);
    }

    public Mono<TestCaseSource> getSourceEntity(UUID id) {
        return sourceRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Источник не найден: " + id)));
    }

    // ==================== Draft Operations ====================

    public Mono<ChecklistDraftResponse> createDraft(ChecklistDraft draft) {
        return draftRepository.save(draft)
                .map(savedDraft -> {
                    log.info("Создан черновик чек-листа: {} (source={})", savedDraft.getId(), savedDraft.getSourceId());
                    return mapper.toChecklistDraftResponse(savedDraft);
                });
    }

    public Mono<ChecklistDraftResponse> getDraft(UUID id) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .map(mapper::toChecklistDraftResponse);
    }

    public Flux<ChecklistDraftResponse> getDraftsByProject(UUID projectId) {
        return draftRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .map(mapper::toChecklistDraftResponse);
    }

    public Flux<ChecklistDraftResponse> getDraftsBySource(UUID sourceId) {
        return draftRepository.findAllBySourceIdOrderByCreatedAtDesc(sourceId)
                .map(mapper::toChecklistDraftResponse);
    }

    public Mono<ChecklistDraftResponse> updateDraft(UUID id, UpdateDraftRequest request, String updatedBy) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    mapper.updateDraftFromRequest(draft, request);
                    return draftRepository.save(draft);
                })
                .map(savedDraft -> {
                    log.info("Обновлен черновик: {} (by {})", id, updatedBy);
                    return mapper.toChecklistDraftResponse(savedDraft);
                });
    }

    public Mono<ChecklistDraftResponse> reviewDraft(UUID id, ReviewDraftRequest request, String reviewer) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    draft.setStatus(request.decision());
                    draft.setReviewedBy(reviewer);
                    draft.setReviewedAt(java.time.Instant.now());
                    draft.setReviewComments(request.comments());
                    draft.setHumanReviewed(true);
                    return draftRepository.save(draft);
                })
                .flatMap(draft -> {
                    TestCaseReview review = TestCaseReview.builder()
                            .draftId(id)
                            .reviewer(reviewer)
                            .decision(TestCaseReview.ReviewDecision.valueOf(request.decision().name()))
                            .comments(request.comments())
                            .build();
                    return reviewRepository.save(review)
                            .thenReturn(draft);
                })
                .map(draft -> {
                    log.info("Черновик {} ревьюирован: {} (by {})", id, request.decision(), reviewer);
                    return mapper.toChecklistDraftResponse(draft);
                });
    }

    public Mono<ChecklistDraft> getDraftEntity(UUID id) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)));
    }

    // ==================== Test Case Operations ====================

    public Mono<TestCaseResponse> createTestCase(CreateTestCaseRequest request, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    return sourceRepository.existsById(request.sourceId());
                })
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new NotFoundException("Источник не найден: " + request.sourceId()));
                    }
                    TestCase testCase = mapper.toTestCaseEntity(request, createdBy);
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
                .map(mapper::toTestCaseResponse);
    }

    public Flux<TestCaseResponse> getTestCasesByDraft(UUID draftId) {
        return testCaseRepository.findAllByChecklistDraftIdOrderByCreatedAtAsc(draftId)
                .map(mapper::toTestCaseResponse);
    }

    public Mono<TestCaseResponse> updateTestCase(UUID id, UpdateTestCaseRequest request, String updatedBy) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .flatMap(testCase -> {
                    mapper.updateTestCaseFromRequest(testCase, request);
                    return testCaseRepository.save(testCase);
                })
                .map(testCase -> {
                    log.info("Обновлен тест-кейс: {} (by {})", id, updatedBy);
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    public Mono<TestCaseResponse> reviewTestCase(UUID id, ReviewTestCaseRequest request, String reviewer) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .flatMap(testCase -> {
                    TestCase.TestCaseStatus newStatus;
                    if (request.decision() == TestCaseReview.ReviewDecision.APPROVED) {
                        newStatus = TestCase.TestCaseStatus.ACTIVE;
                        testCase.setStatus(newStatus);
                        testCase.setApprovedBy(reviewer);
                        testCase.setApprovedAt(java.time.Instant.now());
                    } else if (request.decision() == TestCaseReview.ReviewDecision.REJECTED) {
                        newStatus = TestCase.TestCaseStatus.DRAFT;
                        testCase.setStatus(newStatus);
                    } else {
                        newStatus = TestCase.TestCaseStatus.EDITING;
                        testCase.setStatus(newStatus);
                    }
                    return testCaseRepository.save(testCase);
                })
                .flatMap(testCase -> {
                    TestCaseReview review = TestCaseReview.builder()
                            .testCaseId(id)
                            .reviewer(reviewer)
                            .decision(request.decision())
                            .comments(request.comments())
                            .build();
                    return reviewRepository.save(review)
                            .thenReturn(testCase);
                })
                .map(testCase -> {
                    log.info("Тест-кейс {} ревьюирован: {} (by {})", id, request.decision(), reviewer);
                    return mapper.toTestCaseResponse(testCase);
                });
    }

    public Mono<Void> deleteTestCase(UUID id) {
        return testCaseRepository.deleteById(id)
                .doOnSuccess(v -> log.info("Удален тест-кейс: {}", id));
    }

    public Mono<TestCase> getTestCaseEntity(UUID id) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)));
    }

    // ==================== Workflow Operations ====================

    public Mono<TestCaseWorkflow> createWorkflow(TestCaseWorkflow workflow) {
        return workflowRepository.save(workflow);
    }

    public Mono<TestCaseWorkflow> getWorkflow(UUID id) {
        return workflowRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + id)));
    }

    public Flux<TestCaseWorkflow> getWorkflowsByAssignedTo(String assignedTo, TestCaseWorkflow.StageStatus status) {
        return workflowRepository.findAllByAssignedToAndStageStatusOrderByCreatedAtDesc(assignedTo, status);
    }

    public Mono<TestCaseWorkflow> pauseWorkflow(UUID workflowId, String assignedTo, String contextData) {
        return workflowRepository.findById(workflowId)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + workflowId)))
                .flatMap(workflow -> {
                    workflow.setStageStatus(TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN);
                    workflow.setPausedAt(java.time.Instant.now());
                    workflow.setAssignedTo(assignedTo);
                    workflow.setContextDataJson(contextData);
                    return workflowRepository.save(workflow);
                });
    }

    public Mono<TestCaseWorkflow> completeWorkflow(UUID workflowId) {
        return workflowRepository.findById(workflowId)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + workflowId)))
                .flatMap(workflow -> {
                    workflow.setStageStatus(TestCaseWorkflow.StageStatus.COMPLETED);
                    workflow.setCompletedAt(java.time.Instant.now());
                    return workflowRepository.save(workflow);
                });
    }

    // ==================== Statistics ====================

    public Mono<Long> countPendingReviews(String assignedTo) {
        return workflowRepository.countByAssignedToAndStageStatus(
                        assignedTo, TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN)
                .defaultIfEmpty(0L);
    }
}
