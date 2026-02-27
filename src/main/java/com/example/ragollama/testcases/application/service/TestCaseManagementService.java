package com.example.ragollama.testcases.application.service;

import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.application.mapper.TestCaseMapper;
import com.example.ragollama.testcases.domain.entity.*;
import com.example.ragollama.testcases.domain.repository.*;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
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
    private final KnowledgePageRepository knowledgePageRepository;
    private final TestCaseVersionService versionService;
    private final TestCaseMapper mapper;

    // ==================== Project Operations ====================

    public Mono<ProjectResponse> createProject(CreateProjectRequest request, String createdBy) {
        return projectRepository.existsByName(request.name())
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "Проект с названием '" + request.name() + "' уже существует"));
                    }
                    // Получаем максимальный sortOrder и добавляем новый проект в конец списка
                    return projectRepository.findMaxSortOrder()
                            .defaultIfEmpty(-1)
                            .flatMap(maxSortOrder -> {
                                TestCaseProject project = mapper.toProjectEntity(request, createdBy);
                                project.setCreatedAt(OffsetDateTime.now());
                                project.setUpdatedAt(OffsetDateTime.now());
                                project.setSortOrder(maxSortOrder + 1);
                                return projectRepository.save(project);
                            });
                })
                .map(project -> {
                    log.info("Создан новый проект тест-кейсов: {} (id={})", project.getName(), project.getId());
                    return mapper.toProjectResponse(project, 0, 0, 0);
                });
    }

    public Flux<ProjectResponse> getAllProjects() {
        return projectRepository.findAllByOrderBySortOrderAscCreatedAtDesc()
                .flatMap(this::toProjectWithStats);
    }

    public Flux<ProjectResponse> getActiveProjects() {
        return projectRepository.findAllByStatusOrderBySortOrderAscCreatedAtDesc(TestCaseProject.ProjectStatus.ACTIVE)
                .flatMap(this::toProjectWithStats);
    }

    @Transactional
    public Mono<Void> reorderProjects(java.util.List<UUID> projectIds) {
        final int[] index = {0};
        return Flux.fromIterable(projectIds)
                .concatMap(id -> 
                    projectRepository.findById(id)
                        .flatMap(project -> {
                            project.setSortOrder(index[0]++);
                            project.setUpdatedAt(OffsetDateTime.now());
                            return projectRepository.save(project);
                        })
                )
                .then()
                .doOnSuccess(v -> log.info("Обновлен порядок проектов: {}", projectIds));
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

    @Transactional
    public Mono<Void> archiveProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ARCHIVED);
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект архивирован: {}", id))
                .then();
    }

    @Transactional
    public Mono<Void> unarchiveProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект разархивирован: {}", id))
                .then();
    }

    @Transactional
    public Mono<ProjectResponse> updateProject(UUID id, CreateProjectRequest request, String updatedBy) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setName(request.name());
                    project.setDescription(request.description());
                    project.setConfluenceUrl(request.confluenceUrl());
                    project.setJiraProjectKey(request.jiraProjectKey());
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .flatMap(this::toProjectWithStats)
                .doOnSuccess(p -> log.info("Проект обновлен: {} (by {})", id, updatedBy));
    }

    @Transactional
    public Mono<Void> deleteProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(projectRepository::delete)
                .doOnSuccess(v -> log.info("Проект удален: {}", id));
    }

    // ==================== Source Operations ====================

    @Transactional
    public Mono<SourceResponse> importFromConfluence(ImportFromConfluenceRequest request, String content,
                                                     String contentHash, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    TestCaseSource source = mapper.toSourceEntity(request, content, contentHash, createdBy);
                    source.setCreatedAt(OffsetDateTime.now());
                    source.setExtractedAt(OffsetDateTime.now());
                    return sourceRepository.save(source);
                })
                .map(source -> {
                    log.info("Импортирован источник из Confluence: {} (id={})", source.getTitle(), source.getId());
                    return mapper.toSourceResponse(source);
                });
    }

    @Transactional
    public Mono<SourceResponse> importFromFile(UUID projectId, String fileName, String content,
                                                 String contentHash, String createdBy) {
        return projectRepository.existsById(projectId)
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + projectId));
                    }
                    TestCaseSource source = TestCaseSource.builder()
                            .projectId(projectId)
                            .sourceType(TestCaseSource.SourceType.FILE)
                            .title(fileName)
                            .content(content)
                            .contentHash(contentHash)
                            .createdBy(createdBy)
                            .build();
                    source.setCreatedAt(OffsetDateTime.now());
                    source.setExtractedAt(OffsetDateTime.now());
                    return sourceRepository.save(source);
                })
                .map(source -> {
                    log.info("Импортирован источник из файла: {} (id={})", source.getTitle(), source.getId());
                    return mapper.toSourceResponse(source);
                });
    }

    @Transactional
    public Mono<SourceResponse> importFromKnowledge(ImportFromKnowledgeRequest request, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    
                    // Загружаем страницу из Knowledge по ID для получения content и title
                    UUID knowledgePageUuid;
                    try {
                        knowledgePageUuid = UUID.fromString(request.knowledgePageId());
                    } catch (IllegalArgumentException e) {
                        return Mono.error(new IllegalArgumentException(
                                "Неверный формат knowledgePageId: " + request.knowledgePageId()));
                    }
                    
                    Mono<KnowledgePage> knowledgePageMono = knowledgePageRepository.findById(knowledgePageUuid)
                            .switchIfEmpty(Mono.error(new NotFoundException(
                                    "Страница Knowledge не найдена: " + request.knowledgePageId())));

                    return knowledgePageMono.flatMap(knowledgePage -> {
                        // Используем переданный content или загружаем из страницы
                        String content = request.content() != null && !request.content().isBlank()
                                ? request.content()
                                : knowledgePage.getContent();
                        
                        // Используем переданный title или загружаем из страницы
                        String title = request.title() != null ? request.title() : knowledgePage.getTitle();
                        
                        // Вычисляем хеш контента для отслеживания изменений
                        String contentHash = String.valueOf(content.hashCode());

                        TestCaseSource source = TestCaseSource.builder()
                                .projectId(request.projectId())
                                .sourceType(TestCaseSource.SourceType.KNOWLEDGE_PAGE)
                                .knowledgePageId(request.knowledgePageId())
                                .title(title)
                                .content(content)
                                .contentHash(contentHash)
                                .createdBy(createdBy)
                                .build();
                        source.setCreatedAt(OffsetDateTime.now());
                        source.setExtractedAt(OffsetDateTime.now());
                        return sourceRepository.save(source);
                    });
                })
                .map(source -> {
                    log.info("Импортирован источник из Knowledge: {} (id={})", source.getTitle(), source.getId());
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

    @Transactional
    public Mono<Void> deleteSource(UUID id) {
        return sourceRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Источник не найден: " + id)))
                .flatMap(sourceRepository::delete)
                .doOnSuccess(v -> log.info("Источник удален: {}", id));
    }

    // ==================== Draft Operations ====================

    @Transactional
    public Mono<ChecklistDraftResponse> createDraft(ChecklistDraft draft) {
        if (draft.getCreatedAt() == null) draft.setCreatedAt(OffsetDateTime.now());
        if (draft.getUpdatedAt() == null) draft.setUpdatedAt(OffsetDateTime.now());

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

    @Transactional
    public Mono<ChecklistDraftResponse> updateDraft(UUID id, UpdateDraftRequest request, String updatedBy) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    mapper.updateDraftFromRequest(draft, request);
                    draft.setUpdatedAt(OffsetDateTime.now());
                    return draftRepository.save(draft);
                })
                .map(savedDraft -> {
                    log.info("Обновлен черновик: {} (by {})", id, updatedBy);
                    return mapper.toChecklistDraftResponse(savedDraft);
                });
    }

    @Transactional
    public Mono<ChecklistDraftResponse> reviewDraft(UUID id, ReviewDraftRequest request, String reviewer) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    draft.setStatus(request.decision());
                    draft.setReviewedBy(reviewer);
                    draft.setReviewedAt(OffsetDateTime.now());
                    draft.setReviewComments(request.comments());
                    draft.setHumanReviewed(true);
                    draft.setUpdatedAt(OffsetDateTime.now());
                    return draftRepository.save(draft);
                })
                .flatMap(draft -> {
                    TestCaseReview review = TestCaseReview.builder()
                            .draftId(id)
                            .reviewer(reviewer)
                            .decision(TestCaseReview.ReviewDecision.valueOf(request.decision().name()))
                            .comments(request.comments())
                            .createdAt(OffsetDateTime.now())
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

    @Transactional
    public Mono<TestCaseResponse> createTestCase(CreateTestCaseRequest request, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }
                    // Проверяем источник только если sourceId указан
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
                .map(mapper::toTestCaseResponse);
    }

    public Flux<TestCaseResponse> getTestCasesByDraft(UUID draftId) {
        return testCaseRepository.findAllByChecklistDraftIdOrderByCreatedAtAsc(draftId)
                .map(mapper::toTestCaseResponse);
    }

    @Transactional
    public Mono<TestCaseResponse> updateTestCase(UUID id, UpdateTestCaseRequest request, String updatedBy) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)))
                .flatMap(testCase -> {
                    // Создаём версию до обновления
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
                    TestCase.TestCaseStatus newStatus;
                    if (request.decision() == TestCaseReview.ReviewDecision.APPROVED) {
                        newStatus = TestCase.TestCaseStatus.ACTIVE;
                        testCase.setStatus(newStatus);
                        testCase.setApprovedBy(reviewer);
                        testCase.setApprovedAt(OffsetDateTime.now());
                    } else if (request.decision() == TestCaseReview.ReviewDecision.REJECTED) {
                        newStatus = TestCase.TestCaseStatus.DRAFT;
                        testCase.setStatus(newStatus);
                    } else {
                        newStatus = TestCase.TestCaseStatus.EDITING;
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

    /**
     * Сохранить сущность тест-кейса (для workflow операций).
     */
    @Transactional
    public Mono<TestCase> saveTestCaseEntity(TestCase testCase) {
        testCase.setUpdatedAt(OffsetDateTime.now());
        return testCaseRepository.save(testCase);
    }

    // ==================== Workflow Operations ====================

    @Transactional
    public Mono<TestCaseWorkflow> createWorkflow(TestCaseWorkflow workflow) {
        if (workflow.getCreatedAt() == null) workflow.setCreatedAt(OffsetDateTime.now());
        if (workflow.getUpdatedAt() == null) workflow.setUpdatedAt(OffsetDateTime.now());
        if (workflow.getStartedAt() == null) workflow.setStartedAt(OffsetDateTime.now());
        return workflowRepository.save(workflow);
    }

    public Mono<TestCaseWorkflow> getWorkflow(UUID id) {
        return workflowRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + id)));
    }

    public Flux<TestCaseWorkflow> getWorkflowsByAssignedTo(String assignedTo, TestCaseWorkflow.StageStatus status) {
        return workflowRepository.findAllByAssignedToAndStageStatusOrderByCreatedAtDesc(assignedTo, status);
    }

    @Transactional
    public Mono<TestCaseWorkflow> pauseWorkflow(UUID workflowId, String assignedTo, String contextData) {
        return workflowRepository.findById(workflowId)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + workflowId)))
                .flatMap(workflow -> {
                    workflow.setStageStatus(TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN);
                    workflow.setPausedAt(OffsetDateTime.now());
                    workflow.setAssignedTo(assignedTo);

                    if (contextData != null) {
                        workflow.setContextDataJson(Json.of(contextData));
                    }

                    workflow.setUpdatedAt(OffsetDateTime.now());
                    return workflowRepository.save(workflow);
                });
    }

    @Transactional
    public Mono<TestCaseWorkflow> completeWorkflow(UUID workflowId) {
        return workflowRepository.findById(workflowId)
                .switchIfEmpty(Mono.error(new NotFoundException("Workflow не найден: " + workflowId)))
                .flatMap(workflow -> {
                    workflow.setStageStatus(TestCaseWorkflow.StageStatus.COMPLETED);
                    workflow.setCompletedAt(OffsetDateTime.now());
                    workflow.setUpdatedAt(OffsetDateTime.now());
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
