package com.example.ragollama.testcases.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.testcases.domain.entity.TestCaseWorkflow;
import com.example.ragollama.testcases.domain.repository.TestCaseWorkflowRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для запросов к workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowQueryService {

    private final TestCaseWorkflowRepository workflowRepository;

    public Mono<Long> countPendingReviews(String assignedTo) {
        return workflowRepository.countByAssignedToAndStageStatus(
                        assignedTo, TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN)
                .defaultIfEmpty(0L);
    }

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
}