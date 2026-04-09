package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.domain.workflow.entity.WorkflowState;
import com.svedentsov.rag.issues.domain.workflow.entity.WorkflowTransition;
import com.svedentsov.rag.issues.domain.workflow.repository.IssueWorkflowRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для управления Workflow состояний задач.
 * Реализует конечный автомат для переходов между статусами задач.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IssueWorkflowService {

    private final IssueWorkflowRepository workflowRepository;
    private final IssueCrudService IssueService;

    /**
     * Проверяет возможность перехода задачи в указанный статус.
     */
    public Mono<Boolean> canChangeStatus(UUID IssueId, String targetStatus) {
        return IssueService.getIssueEntity(IssueId)
                .flatMap(Issue -> workflowRepository.findActiveWorkflowForProject(Issue.getProjectId())
                        .flatMap(workflow -> {
                            String currentStatus = Issue.getStatus().name();
                            return Mono.just(workflow.getTransitions().stream()
                                    .anyMatch(transition -> transition.isValidTransition(currentStatus, targetStatus)));
                        }));
    }

    /**
     * Выполняет переход задачи в новый статус с проверкой разрешений Workflow.
     */
    @Transactional
    public Mono<Void> executeTransition(UUID IssueId, String targetStatus, String changedBy) {
        return canChangeStatus(IssueId, targetStatus)
                .filter(Boolean::booleanValue)
                .switchIfEmpty(Mono.error(new IllegalStateException("Недопустимый переход статуса по Workflow")))
                .flatMap(allowed -> IssueService.changeStatus(IssueId, targetStatus, changedBy))
                .doOnSuccess(v -> log.info("Выполнен переход задачи {} в статус {}", IssueId, targetStatus))
                .then();
    }

    /**
     * Получает доступные переходы для текущего статуса задачи.
     */
    public Mono<WorkflowState> getAvailableTransitions(UUID IssueId) {
        return IssueService.getIssueEntity(IssueId)
                .flatMap(Issue -> workflowRepository.findActiveWorkflowForProject(Issue.getProjectId())
                        .map(workflow -> workflow.getState(Issue.getStatus().name())));
    }

    /**
     * Проверяет является ли переход автоматическим.
     */
    public Mono<Boolean> isAutoTransition(UUID IssueId, String targetStatus) {
        return IssueService.getIssueEntity(IssueId)
                .flatMap(Issue -> workflowRepository.findActiveWorkflowForProject(Issue.getProjectId())
                        .map(workflow -> {
                            String currentStatus = Issue.getStatus().name();
                            return workflow.getTransitions().stream()
                                    .filter(t -> t.getFromStatus().equals(currentStatus) && t.getToStatus().equals(targetStatus))
                                    .findFirst()
                                    .map(WorkflowTransition::isAuto)
                                    .orElse(false);
                        }));
    }
}
