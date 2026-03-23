package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.tms.api.dto.ChecklistDraftResponse;
import com.example.ragollama.tms.api.dto.CreateTestCaseRequest;
import com.example.ragollama.tms.api.dto.SourceResponse;
import com.example.ragollama.tms.api.dto.TestCaseResponse;
import com.example.ragollama.tms.domain.testcase.entity.ChecklistDraft;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseSource;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseWorkflow;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Фасадный сервис для управления тест-кейсами.
 * Делегирует вызовы специализированным сервисам.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseManagementService {

    private final TestCaseCrudService crudService;
    private final DraftService draftService;
    private final SourceService sourceService;
    private final WorkflowQueryService workflowQueryService;
    private final TestCaseRepository testCaseRepository;

    // ==================== TestCase operations ====================

    public Mono<TestCaseResponse> createTestCase(CreateTestCaseRequest request, String createdBy) {
        return crudService.createTestCase(request, createdBy);
    }

    public Mono<TestCaseResponse> getTestCase(UUID id) {
        return crudService.getTestCase(id);
    }

    /**
     * Получает сущность тест-кейса по ID (для внутреннего использования).
     */
    public Mono<TestCase> getTestCaseEntity(UUID id) {
        return testCaseRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Тест-кейс не найден: " + id)));
    }

    /**
     * Сохраняет сущность тест-кейса (для внутреннего использования).
     */
    public Mono<TestCase> saveTestCaseEntity(TestCase testCase) {
        return testCaseRepository.save(testCase);
    }

    // ==================== Draft operations ====================

    public Mono<ChecklistDraftResponse> getDraft(UUID id) {
        return draftService.getDraft(id);
    }

    public Mono<ChecklistDraft> getDraftEntity(UUID id) {
        return draftService.getDraftEntity(id);
    }

    // ==================== Source operations ====================

    public Mono<TestCaseSource> getSourceEntity(UUID id) {
        return sourceService.getSourceEntity(id);
    }

    // ==================== Workflow operations ====================

    public Mono<TestCaseWorkflow> createWorkflow(TestCaseWorkflow workflow) {
        return workflowQueryService.createWorkflow(workflow);
    }

    public Mono<TestCaseWorkflow> getWorkflow(UUID id) {
        return workflowQueryService.getWorkflow(id);
    }

    public Mono<TestCaseWorkflow> pauseWorkflow(UUID workflowId, String assignedTo, String contextData) {
        return workflowQueryService.pauseWorkflow(workflowId, assignedTo, contextData);
    }

    public Mono<TestCaseWorkflow> completeWorkflow(UUID workflowId) {
        return workflowQueryService.completeWorkflow(workflowId);
    }

    public Mono<Long> countPendingReviews(String assignedTo) {
        return workflowQueryService.countPendingReviews(assignedTo);
    }

    // ==================== Import operations ====================

    /**
     * Импортирует тест-кейс из файла.
     *
     * @param projectId   ID проекта
     * @param title       заголовок
     * @param content     содержимое
     * @param contentHash хеш содержимого
     * @param importedBy  кем импортировано
     * @return созданный источник тест-кейса
     */
    public Mono<SourceResponse> importFromFile(
            UUID projectId,
            String title,
            String content,
            String contentHash,
            String importedBy) {
        return sourceService.importFromFile(projectId, title, content, contentHash, importedBy);
    }
}
