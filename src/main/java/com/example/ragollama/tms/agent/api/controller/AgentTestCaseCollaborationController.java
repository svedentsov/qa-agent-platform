package com.example.ragollama.tms.agent.api.controller;

import com.example.ragollama.tms.agent.application.service.AgentActivityService;
import com.example.ragollama.tms.agent.domain.entity.AgentActivityLog;
import com.example.ragollama.tms.agent.domain.entity.AgentApprovalWorkflow;
import com.example.ragollama.tms.agent.domain.entity.AgentDelegation;
import com.example.ragollama.tms.agent.domain.entity.AgentNotification;
import com.example.ragollama.tms.agent.domain.entity.AgentTestCaseMapping;
import com.example.ragollama.tms.agent.domain.repository.AgentApprovalWorkflowRepository;
import com.example.ragollama.tms.agent.domain.repository.AgentDelegationRepository;
import com.example.ragollama.tms.agent.domain.repository.AgentNotificationRepository;
import com.example.ragollama.tms.agent.domain.repository.AgentTestCaseMappingRepository;
import com.example.ragollama.tms.domain.integration.entity.CollaborationTimeline;
import com.example.ragollama.tms.domain.integration.repository.CollaborationTimelineRepository;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseObserver;
import com.example.ragollama.tms.domain.testcase.entity.TestCasePair;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseRecommendation;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseObserverRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCasePairRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRecommendationRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tms/collaboration")
@RequiredArgsConstructor
@Tag(name = "Agent-TestCase Collaboration", description = "API для управления совместной работой агентов и тест-кейсов")
public class AgentTestCaseCollaborationController {

    private final AgentActivityService activityService;
    private final AgentTestCaseMappingRepository mappingRepository;
    private final AgentDelegationRepository delegationRepository;
    private final CollaborationTimelineRepository timelineRepository;
    private final AgentApprovalWorkflowRepository workflowRepository;
    private final TestCasePairRepository pairRepository;
    private final TestCaseRecommendationRepository recommendationRepository;
    private final TestCaseObserverRepository observerRepository;
    private final AgentNotificationRepository notificationRepository;

    // ==================== Agent Mappings ====================

    @GetMapping("/mappings")
    @Operation(summary = "Получить все связи агентов с тест-кейсами")
    public Flux<AgentTestCaseMapping> getAllMappings(
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) UUID testCaseId,
            @RequestParam(required = false) UUID projectId) {
        if (agentName != null) {
            return mappingRepository.findAllByAgentName(agentName);
        } else if (testCaseId != null) {
            return mappingRepository.findAllByTestCaseId(testCaseId);
        } else if (projectId != null) {
            return mappingRepository.findAllByProjectId(projectId);
        }
        return mappingRepository.findAll();
    }

    @PostMapping("/mappings")
    @Operation(summary = "Создать связь агента с тест-кейсом")
    public Mono<ResponseEntity<AgentTestCaseMapping>> createMapping(@RequestBody AgentTestCaseMapping mapping) {
        mapping.setId(UUID.randomUUID());
        mapping.setCreatedAt(OffsetDateTime.now());
        mapping.setUpdatedAt(OffsetDateTime.now());
        mapping.setAssignedAt(OffsetDateTime.now());
        if (mapping.getRole() == null) {
            mapping.setRole(AgentTestCaseMapping.Role.CONTRIBUTOR.name());
        }
        if (mapping.getIsActive() == null) {
            mapping.setIsActive(true);
        }
        if (mapping.getAutoAssigned() == null) {
            mapping.setAutoAssigned(false);
        }
        return mappingRepository.save(mapping)
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    @GetMapping("/agents")
    @Operation(summary = "Получить всех активных агентов")
    public Flux<String> getAllActiveAgents() {
        return mappingRepository.findAllActiveAgentNames();
    }

    @DeleteMapping("/mappings/{id}")
    @Operation(summary = "Удалить связь агента с тест-кейсом")
    public Mono<ResponseEntity<Void>> deleteMapping(@PathVariable UUID id) {
        return mappingRepository.deleteById(id)
                .then(Mono.just(ResponseEntity.noContent().build()));
    }

    // ==================== Delegations ====================

    @GetMapping("/delegations")
    @Operation(summary = "Получить все делегации")
    public Flux<AgentDelegation> getAllDelegations(
            @RequestParam(required = false) String delegateAgent,
            @RequestParam(required = false) String status) {
        if (delegateAgent != null && status != null) {
            return delegationRepository.findAllByDelegateAgentAndStatus(delegateAgent, status);
        } else if (delegateAgent != null) {
            return delegationRepository.findAllByDelegateAgent(delegateAgent);
        } else if (status != null) {
            return delegationRepository.findAllByStatus(status);
        }
        return delegationRepository.findAll();
    }

    @PostMapping("/delegations")
    @Operation(summary = "Создать делегацию")
    public Mono<ResponseEntity<AgentDelegation>> createDelegation(@RequestBody AgentDelegation delegation) {
        delegation.setId(UUID.randomUUID());
        delegation.setCreatedAt(OffsetDateTime.now());
        delegation.setUpdatedAt(OffsetDateTime.now());
        delegation.setStatus(AgentDelegation.Status.PENDING.name());
        return delegationRepository.save(delegation)
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    @PutMapping("/delegations/{id}/accept")
    @Operation(summary = "Принять делегацию")
    public Mono<ResponseEntity<AgentDelegation>> acceptDelegation(@PathVariable UUID id) {
        return delegationRepository.findById(id)
                .flatMap(d -> {
                    d.setStatus(AgentDelegation.Status.ACCEPTED.name());
                    d.setUpdatedAt(OffsetDateTime.now());
                    return delegationRepository.save(d);
                })
                .map(ResponseEntity::ok);
    }

    @PutMapping("/delegations/{id}/reject")
    @Operation(summary = "Отклонить делегацию")
    public Mono<ResponseEntity<AgentDelegation>> rejectDelegation(
            @PathVariable UUID id,
            @RequestParam String reason) {
        return delegationRepository.findById(id)
                .flatMap(d -> {
                    d.setStatus(AgentDelegation.Status.REJECTED.name());
                    d.setRejectionReason(reason);
                    d.setUpdatedAt(OffsetDateTime.now());
                    return delegationRepository.save(d);
                })
                .map(ResponseEntity::ok);
    }

    // ==================== Timeline ====================

    @GetMapping("/timeline/testcase/{testCaseId}")
    @Operation(summary = "Получить timeline для тест-кейса")
    public Flux<CollaborationTimeline> getTestCaseTimeline(@PathVariable UUID testCaseId) {
        return timelineRepository.findAllByTestCaseIdOrderByCreatedAtDesc(testCaseId);
    }

    @GetMapping("/timeline/project/{projectId}")
    @Operation(summary = "Получить timeline для проекта")
    public Flux<CollaborationTimeline> getProjectTimeline(@PathVariable UUID projectId) {
        return timelineRepository.findTop10ByProjectIdOrderByCreatedAtDesc(projectId);
    }

    // ==================== Approval Workflows ====================

    @GetMapping("/workflows")
    @Operation(summary = "Получить все workflows")
    public Flux<AgentApprovalWorkflow> getAllWorkflows(@RequestParam(required = false) UUID projectId, @RequestParam(required = false) String status) {
        if (projectId != null && status != null) {
            return workflowRepository.findAllByStatusAndProjectId(status, projectId);
        } else if (status != null) {
            return workflowRepository.findAllByStatusOrderByCreatedAtDesc(status);
        } else if (projectId != null) {
            return workflowRepository.findAllByProjectId(projectId);
        }
        return workflowRepository.findAll();
    }

    @PostMapping("/workflows")
    @Operation(summary = "Создать workflow")
    public Mono<ResponseEntity<AgentApprovalWorkflow>> createWorkflow(@RequestBody AgentApprovalWorkflow workflow) {
        workflow.setId(UUID.randomUUID());
        workflow.setCreatedAt(OffsetDateTime.now());
        workflow.setUpdatedAt(OffsetDateTime.now());
        workflow.setStatus(AgentApprovalWorkflow.Status.PENDING.name());
        return workflowRepository.save(workflow)
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    @PutMapping("/workflows/{id}/approve")
    @Operation(summary = "Утвердить workflow")
    public Mono<ResponseEntity<AgentApprovalWorkflow>> approveWorkflow(
            @PathVariable UUID id,
            @RequestParam(required = false) String notes) {
        return workflowRepository.findById(id)
                .flatMap(w -> {
                    w.setStatus(AgentApprovalWorkflow.Status.APPROVED.name());
                    w.setApprovalNotes(notes);
                    w.setApprovedAt(OffsetDateTime.now());
                    w.setUpdatedAt(OffsetDateTime.now());
                    return workflowRepository.save(w);
                })
                .map(ResponseEntity::ok);
    }

    @PutMapping("/workflows/{id}/reject")
    @Operation(summary = "Отклонить workflow")
    public Mono<ResponseEntity<AgentApprovalWorkflow>> rejectWorkflow(
            @PathVariable UUID id,
            @RequestParam String reason) {
        return workflowRepository.findById(id)
                .flatMap(w -> {
                    w.setStatus(AgentApprovalWorkflow.Status.REJECTED.name());
                    w.setRejectionReason(reason);
                    w.setRejectedAt(OffsetDateTime.now());
                    w.setUpdatedAt(OffsetDateTime.now());
                    return workflowRepository.save(w);
                })
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Pairs ====================

    @GetMapping("/pairs")
    @Operation(summary = "Получить пары тест-кейсов")
    public Flux<TestCasePair> getAllPairs(
            @RequestParam(required = false) UUID testCaseId,
            @RequestParam(required = false) String pairType) {
        if (testCaseId != null) {
            return pairRepository.findAllByPrimaryTestCaseId(testCaseId);
        } else if (pairType != null) {
            return pairRepository.findAllByPairType(pairType);
        }
        return pairRepository.findAll();
    }

    @PostMapping("/pairs")
    @Operation(summary = "Создать пару тест-кейсов")
    public Mono<ResponseEntity<TestCasePair>> createPair(@RequestBody TestCasePair pair) {
        pair.setId(UUID.randomUUID());
        pair.setCreatedAt(OffsetDateTime.now());
        pair.setIsActive(true);
        return pairRepository.save(pair)
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    // ==================== Recommendations ====================

    @GetMapping("/recommendations")
    @Operation(summary = "Получить рекомендации")
    public Flux<TestCaseRecommendation> getRecommendations(
            @RequestParam(required = false) UUID testCaseId) {
        if (testCaseId != null) {
            return recommendationRepository.findAllBySourceTestCaseId(testCaseId);
        }
        return recommendationRepository.findAll();
    }

    @PutMapping("/recommendations/{id}/feedback")
    @Operation(summary = "Обновить feedback рекомендации")
    public Mono<ResponseEntity<TestCaseRecommendation>> updateRecommendationFeedback(
            @PathVariable UUID id,
            @RequestParam boolean isRelevant,
            @RequestParam(required = false) String note) {
        return recommendationRepository.findById(id)
                .flatMap(r -> {
                    r.setIsRelevant(isRelevant);
                    r.setFeedbackNote(note);
                    return recommendationRepository.save(r);
                })
                .map(ResponseEntity::ok);
    }

    // ==================== Observers ====================

    @GetMapping("/observers/testcase/{testCaseId}")
    @Operation(summary = "Получить наблюдателей тест-кейса")
    public Flux<TestCaseObserver> getTestCaseObservers(@PathVariable UUID testCaseId) {
        return observerRepository.findAllByTestCaseId(testCaseId);
    }

    @PostMapping("/observers")
    @Operation(summary = "Добавить наблюдателя")
    public Mono<ResponseEntity<TestCaseObserver>> createObserver(@RequestBody TestCaseObserver observer) {
        observer.setId(UUID.randomUUID());
        observer.setCreatedAt(OffsetDateTime.now());
        observer.setIsActive(true);
        return observerRepository.save(observer)
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    @DeleteMapping("/observers/{id}")
    @Operation(summary = "Удалить наблюдателя")
    public Mono<ResponseEntity<Void>> deleteObserver(@PathVariable UUID id) {
        return observerRepository.deleteById(id)
                .then(Mono.just(ResponseEntity.noContent().build()));
    }

    // ==================== Notifications ====================

    @GetMapping("/notifications")
    @Operation(summary = "Получить уведомления агента")
    public Flux<AgentNotification> getNotifications(
            @RequestParam String agentName,
            @RequestParam(required = false) String status) {
        if (status != null) {
            return notificationRepository.findAllByAgentNameAndStatusOrderByCreatedAtDesc(agentName, status);
        }
        return notificationRepository.findAllByAgentNameOrderByCreatedAtDesc(agentName);
    }

    @PutMapping("/notifications/{id}/read")
    @Operation(summary = "Отметить уведомление как прочитанное")
    public Mono<ResponseEntity<AgentNotification>> markNotificationAsRead(@PathVariable UUID id) {
        return notificationRepository.findById(id)
                .flatMap(n -> {
                    n.setStatus(AgentNotification.Status.READ.name());
                    n.setReadAt(OffsetDateTime.now());
                    return notificationRepository.save(n);
                })
                .map(ResponseEntity::ok);
    }

    @PutMapping("/notifications/{id}/acknowledge")
    @Operation(summary = "Подтвердить уведомление")
    public Mono<ResponseEntity<AgentNotification>> acknowledgeNotification(@PathVariable UUID id) {
        return notificationRepository.findById(id)
                .flatMap(n -> {
                    n.setStatus(AgentNotification.Status.ACKNOWLEDGED.name());
                    n.setAcknowledgedAt(OffsetDateTime.now());
                    return notificationRepository.save(n);
                })
                .map(ResponseEntity::ok);
    }

    // ==================== Agent Activity ====================

    @GetMapping("/activity")
    @Operation(summary = "Получить всю текущую активность агентов")
    public Flux<AgentActivityLog> getAllActivity() {
        return activityService.getActiveActivities();
    }

    @GetMapping("/activity/testcase/{testCaseId}")
    @Operation(summary = "Получить активность агентов для тест-кейса")
    public Flux<AgentActivityLog> getActivityForTestCase(@PathVariable UUID testCaseId) {
        return activityService.getActiveActivitiesForTestCase(testCaseId);
    }

    @GetMapping("/activity/project/{projectId}")
    @Operation(summary = "Получить активность агентов для проекта")
    public Flux<AgentActivityLog> getActivityForProject(@PathVariable UUID projectId) {
        return activityService.getActiveActivitiesForProject(projectId);
    }

    @GetMapping("/activity/agent/{agentName}")
    @Operation(summary = "Получить активность агента")
    public Flux<AgentActivityLog> getActivityForAgent(@PathVariable String agentName) {
        return activityService.getActiveActivitiesForAgent(agentName);
    }

    @GetMapping("/activity/testcase/{testCaseId}/count")
    @Operation(summary = "Подсчитать активные сессии для тест-кейса")
    public Mono<Long> countActiveForTestCase(@PathVariable UUID testCaseId) {
        return activityService.countActiveForTestCase(testCaseId);
    }

    @GetMapping("/activity/project/{projectId}/count")
    @Operation(summary = "Подсчитать активные сессии для проекта")
    public Mono<Long> countActiveForProject(@PathVariable UUID projectId) {
        return activityService.countActiveForProject(projectId);
    }

    @PostMapping("/activity/start")
    @Operation(summary = "Начать активность агента")
    public Mono<ResponseEntity<AgentActivityLog>> startActivity(
            @RequestParam String agentName,
            @RequestParam(required = false) UUID testCaseId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam String activityType) {
        return activityService.startActivity(
                        agentName,
                        testCaseId,
                        projectId,
                        AgentActivityLog.ActivityType.valueOf(activityType),
                        null
                )
                .map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved));
    }

    @PutMapping("/activity/{activityId}/heartbeat")
    @Operation(summary = "Обновить heartbeat активности")
    public Mono<ResponseEntity<AgentActivityLog>> updateHeartbeat(@PathVariable UUID activityId) {
        return activityService.updateHeartbeat(activityId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PutMapping("/activity/{activityId}/end")
    @Operation(summary = "Завершить активность")
    public Mono<ResponseEntity<AgentActivityLog>> endActivity(@PathVariable UUID activityId) {
        return activityService.endActivity(activityId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    // ==================== Dashboard ====================

    @GetMapping("/dashboard/{projectId}")
    @Operation(summary = "Получить dashboard совместной работы")
    public Mono<java.util.HashMap<String, Object>> getDashboard(@PathVariable UUID projectId) {
        return Mono.zip(
                mappingRepository.findAllByProjectId(projectId).count(),
                delegationRepository.findAllByProjectId(projectId)
                        .filter(d -> d.getStatus().equals(AgentDelegation.Status.PENDING.name())).count(),
                workflowRepository.findAllByStatusAndProjectId(
                        AgentApprovalWorkflow.Status.PENDING.name(), projectId).count(),
                timelineRepository.findTop10ByProjectIdOrderByCreatedAtDesc(projectId).collectList(),
                activityService.countActiveForProject(projectId),
                activityService.getActiveActivitiesForProject(projectId).collectList()
        ).map(tuple -> {
            java.util.HashMap<String, Object> stats = new java.util.HashMap<>();
            stats.put("activeMappings", tuple.getT1());
            stats.put("pendingDelegations", tuple.getT2());
            stats.put("pendingApprovals", tuple.getT3());
            stats.put("recentEvents", tuple.getT4());
            stats.put("activeAgentsCount", tuple.getT5());
            stats.put("activeAgents", tuple.getT6());
            return stats;
        });
    }
}
