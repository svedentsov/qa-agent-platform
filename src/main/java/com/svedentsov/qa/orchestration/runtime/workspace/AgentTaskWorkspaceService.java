package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.*;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.StartWorkspaceRunUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.AssessMergeReadinessCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessReasonCode;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.WorkspaceMergeReadinessService;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshotStore;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.DefectStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.RetestRun;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceCheck;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceFinding;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationCommands;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationException;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Описывает вложенный компонент Agent Task Workspace Service, используемый в контуре рабочих областей agent runtime.
 */
@Service
public class AgentTaskWorkspaceService {

    private static final String PROFILE_FROZEN = "FROZEN";
    static final int TASK_TITLE_MAX_LENGTH = 255;
    private final AgentTaskWorkspaceRepository workspaceRepository;
    private final AgentTaskWorkspaceEventRepository eventRepository;
    private final AgentTaskWorkspaceCheckRepository checkRepository;
    private final AgentTaskWorkspaceDefectRepository defectRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final AgentTaskWorkspaceGitService gitService;
    private final AgentTaskRuntimeProfileService profileService;
    private final AgentTaskWorkspaceRouteFactory routeFactory;
    private final AgentTaskWorkspaceRouteSnapshotMapper routeSnapshotMapper;
    private final AgentTaskWorkspaceRouteLifecycleService routeLifecycleService;
    private final AgentWorkflowProperties properties;
    private final ObjectMapper objectMapper;
    private final AgentTaskBoardRepository taskBoardRepository;
    private final StartWorkspaceRunUseCase startWorkspaceRun;
    private final WorkspaceExecutionPlanAdapter executionPlanAdapter;
    private final WorkspaceMergeReadinessService mergeReadinessService;
    private final OrchestrationIdSource idSource;
    private final WorkspaceScmSnapshotStore scmSnapshotStore;
    private final WorkspaceVerificationRepository verificationRepository;

    @Autowired
    public AgentTaskWorkspaceService(
        AgentTaskWorkspaceRepository workspaceRepository,
        AgentTaskWorkspaceEventRepository eventRepository,
        AgentTaskWorkspaceCheckRepository checkRepository,
        AgentTaskWorkspaceDefectRepository defectRepository,
        R2dbcEntityTemplate entityTemplate,
        AgentTaskWorkspaceGitService gitService,
        AgentTaskRuntimeProfileService profileService,
        AgentTaskWorkspaceRouteFactory routeFactory,
        AgentTaskWorkspaceRouteSnapshotMapper routeSnapshotMapper,
        AgentTaskWorkspaceRouteLifecycleService routeLifecycleService,
        AgentWorkflowProperties properties,
        ObjectMapper objectMapper,
        AgentTaskBoardRepository taskBoardRepository,
        StartWorkspaceRunUseCase startWorkspaceRun,
        WorkspaceExecutionPlanAdapter executionPlanAdapter,
        WorkspaceMergeReadinessService mergeReadinessService,
        OrchestrationIdSource idSource,
        WorkspaceScmSnapshotStore scmSnapshotStore,
        WorkspaceVerificationRepository verificationRepository
    ) {
        this.workspaceRepository = workspaceRepository;
        this.eventRepository = eventRepository;
        this.checkRepository = checkRepository;
        this.defectRepository = defectRepository;
        this.entityTemplate = entityTemplate;
        this.gitService = gitService;
        this.profileService = profileService;
        this.routeFactory = routeFactory;
        this.routeSnapshotMapper = routeSnapshotMapper;
        this.routeLifecycleService = routeLifecycleService;
        this.properties = properties == null ? new AgentWorkflowProperties() : properties;
        this.objectMapper = objectMapper;
        this.taskBoardRepository = taskBoardRepository;
        this.startWorkspaceRun = startWorkspaceRun;
        this.executionPlanAdapter = executionPlanAdapter;
        this.mergeReadinessService = mergeReadinessService;
        this.idSource = idSource;
        this.scmSnapshotStore = scmSnapshotStore;
        this.verificationRepository = verificationRepository;
    }

    public Flux<AgentTaskWorkspace> list(AgentTaskWorkspaceQuery query) {
        int limit = query == null ? 50 : Math.max(1, Math.min(query.limit() <= 0 ? 50 : query.limit(), 200));
        Flux<AgentTaskWorkspace> source;
        if (query != null && query.status() != null) {
            source = workspaceRepository.findByStatusOrderByUpdatedAtDesc(query.status());
        } else if (query != null && hasText(query.runtimeModeId())) {
            source = workspaceRepository.findByRuntimeModeIdOrderByUpdatedAtDesc(query.runtimeModeId().trim().toUpperCase(Locale.ROOT));
        } else if (query != null && query.taskBoardId() != null) {
            source = workspaceRepository.findByTaskBoardIdOrderByCreatedAtDesc(query.taskBoardId());
        } else {
            source = workspaceRepository.findAll()
                .sort(Comparator.comparing(
                    AgentTaskWorkspace::getUpdatedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())
                ));
        }
        return source
            .filter(workspace -> matches(workspace, query))
            .filterWhen(workspace -> matchesOpenDefects(workspace, query))
            .take(limit);
    }

    public Mono<AgentTaskWorkspace> get(UUID workspaceId) {
        if (workspaceId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно указать ID рабочего окружения."));
        }
        return workspaceRepository.findById(workspaceId)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Рабочее окружение задачи не найдено: " + workspaceId)));
    }

    public Flux<AgentTaskWorkspaceEvent> events(UUID workspaceId) {
        return get(workspaceId).thenMany(eventRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId));
    }

    public Flux<AgentTaskWorkspaceCheck> checks(UUID workspaceId) {
        return get(workspaceId).thenMany(checkRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId));
    }

    public Flux<AgentTaskWorkspaceDefect> defects(UUID workspaceId) {
        return get(workspaceId).thenMany(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId));
    }

    public Mono<AgentTaskWorkspace> create(CreateWorkspace request) {
        if (!properties.isTaskWorkspacesEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Рабочие окружения задач отключены feature flag."));
        }
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать параметры окружения."));
        }
        String actor = actor(request.actor());
        String reason = requiredReason(request.reason(), "Укажите причину создания окружения.");
        UUID workspaceId = UUID.randomUUID();
        Instant now = Instant.now();
        AgentTaskRuntimeProfileSnapshot profile = profileService.freeze(request.runtimeModeId());

        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setTaskBoardId(request.taskBoardId());
        workspace.setTaskId(request.taskId());
        workspace.setTaskTitle(taskTitle(request.taskTitle(), "Агентская задача " + workspaceId.toString().substring(0, 8)));
        workspace.setStatus(AgentTaskWorkspaceStatus.REQUESTED);
        workspace.setRepoRoot("");
        workspace.setWorktreePath("");
        workspace.setBaseRef(clean(request.baseRef(), "HEAD"));
        workspace.setBranchName("");
        workspace.setRuntimeModeId(profile.runtimeModeId());
        workspace.setRuntimeModeFingerprint(profile.fingerprint());
        workspace.setRuntimeProfileStatus(PROFILE_FROZEN);
        workspace.setRuntimeProfileJson(profileService.toJson(profile));
        workspace.setCreatedBy(actor);
        workspace.setCleanupRequired(false);
        workspace.setWarningsJson(toJson(List.of()));
        workspace.setCreatedAt(now);
        workspace.setUpdatedAt(now);

        return entityTemplate.insert(AgentTaskWorkspace.class).using(workspace)
            .flatMap(saved -> recordEvent(saved, "WORKSPACE_REQUESTED", actor, reason, null, saved.getStatus(), Map.of(), List.of())
                .then(transition(saved, AgentTaskWorkspaceStatus.PREPARING, "WORKSPACE_PREPARING", actor, reason, Map.of())))
            .flatMap(preparing -> gitService.createWorkspaceAsync(
                    workspaceId, request.repoRoot(), request.baseRef(), request.taskTitle())
                .flatMap(git -> {
                    preparing.setRepoRoot(git.repoRoot().toString());
                    preparing.setWorktreePath(git.worktreePath().toString());
                    preparing.setBranchName(git.branchName());
                    preparing.setBaseRef(git.baseRef());
                    preparing.setWarningsJson(toJson(git.warnings()));
                    preparing.setWorktreeLifecycleJson(toJson(git.lifecycle()));
                    AgentTaskWorkspaceRoute route = routeFactory.recommend(preparing, profile, git.lifecycle(), Instant.now());
                    preparing.setAgentRouteId(route.routeId());
                    preparing.setRouteStatus(route.status().name());
                    preparing.setAgentRouteJson(routeSnapshotMapper.toJson(route));
                    return transition(preparing, AgentTaskWorkspaceStatus.READY, "WORKSPACE_CREATED", actor, reason, Map.of(
                        "repoRoot", git.repoRoot().toString(),
                        "worktreePath", git.worktreePath().toString(),
                        "branchName", git.branchName(),
                        "worktreeLifecycle", git.lifecycle(),
                        "runtimeModeId", profile.runtimeModeId(),
                        "runtimeModeFingerprint", profile.fingerprint()
                    )).delayUntil(saved -> recordEvent(saved,
                        com.svedentsov.qa.assistant.contract.generated.AssistantContractSchema.ROUTE_RECOMMENDED,
                        "development-operator", route.recommendationReason(),
                        AgentTaskWorkspaceStatus.READY,
                        AgentTaskWorkspaceStatus.READY,
                        routeSnapshotMapper.toMap(route),
                        List.of()));
                })
                .onErrorResume(error -> {
                    String failure = com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer.errorSummary(error);
                    preparing.setFailureType("GIT_OPERATION_FAILED");
                    preparing.setFailureMessage(failure);
                    return transition(preparing, AgentTaskWorkspaceStatus.FAILED, "WORKSPACE_FAILED", actor, reason, Map.of(
                        "failureType", "GIT_OPERATION_FAILED",
                        "message", failure
                    )).then(Mono.error(new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Workspace preparation failed", error
                    )));
                }));
    }

    public Mono<AgentTaskWorkspace> startRun(UUID workspaceId, WorkspaceCommand command) {
        String actor = actor(command == null ? null : command.actor());
        String reason = requiredReason(command == null ? null : command.reason(), "Укажите причину запуска.");
        if (taskBoardRepository == null || startWorkspaceRun == null || executionPlanAdapter == null) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Исполнитель рабочего маршрута не настроен."));
        }
        return get(workspaceId)
            .flatMap(workspace -> {
                requireState(workspace, List.of(
                        AgentTaskWorkspaceStatus.READY,
                        AgentTaskWorkspaceStatus.RUNNING));
                AgentTaskWorkspaceRoute route = routeSnapshotMapper.fromJson(workspace.getAgentRouteJson());
                if (route == null) {
                    return Mono.error(new ResponseStatusException(
                            HttpStatus.CONFLICT, "Проверенный маршрут рабочей области не найден."));
                }
                if (workspace.getTaskBoardId() == null) {
                    return Mono.error(new ResponseStatusException(
                            HttpStatus.CONFLICT, "Рабочая область не привязана к доске задач."));
                }
                return taskBoardRepository.findById(workspace.getTaskBoardId())
                    .switchIfEmpty(Mono.error(new ResponseStatusException(
                            HttpStatus.CONFLICT, "Привязанная доска задач не найдена.")))
                    .map(board -> command == null || command.journeyAuthority() == null
                            ? executionPlanAdapter.command(workspace, board, route, actor)
                            : executionPlanAdapter.command(
                                    workspace, board, route, actor, command.journeyAuthority()))
                    .flatMap(startWorkspaceRun::start)
                    .flatMap(started -> workspaceRepository.findById(workspace.getId())
                        .switchIfEmpty(Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT, "Рабочая область исчезла после запуска.")))
                        .flatMap(reloaded -> !started.createdNew()
                                ? Mono.just(reloaded)
                                : recordEvent(
                                reloaded,
                                "WORKSPACE_RUN_STARTED",
                                actor,
                                reason,
                                workspace.getStatus(),
                                reloaded.getStatus(),
                                Map.of(
                                        "executionStarted", true,
                                        "verifiedExecution", false,
                                        "runId", started.runId().toString(),
                                        "createdNew", started.createdNew(),
                                        "queuedTaskIds", started.queuedTaskIds(),
                                        "routeId", route.routeId().toString(),
                                        "routeStatus", nullToEmpty(reloaded.getRouteStatus())
                                ),
                                List.of()
                        ).thenReturn(reloaded)));
            })
            .onErrorMap(IllegalArgumentException.class, error -> new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Маршрут нельзя запустить: входные данные или состояние маршрута недопустимы.",
                    error));
    }

    public Mono<AgentTaskWorkspaceCheck> recordCheck(UUID workspaceId, RecordCheck request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать результат проверки."));
        }
        if (request.status() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Статус проверки обязателен; отсутствие статуса не означает PASSED."));
        }
        if (verificationRepository == null || idSource == null) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Надёжное хранилище проверок не настроено. Результат не сохранён."
            ));
        }
        return get(workspaceId)
            .flatMap(workspace -> validateWorkerOwnership(
                workspace,
                request.routeStepId(),
                request.assignedAgentId(),
                request.runId(),
                "CHECK",
                "development-operator",
                clean(request.summary(), "Запись проверки")
            ).flatMap(scope -> {
                UUID checkId = idSource.next("workspace-verification-check");
                UUID evidenceReceiptId = evidenceUuid(request.evidence(), "evidenceReceiptId", false);
                String checkType = clean(request.checkType(), "GENERAL");
                String summary = redact(clean(request.summary(), "Проверка зафиксирована."));
                String idempotencyKey = "workspace-check:" + checkId;
                Mono<WorkspaceCheck> save = evidenceReceiptId == null
                    ? verificationRepository.recordManualCheck(new WorkspaceVerificationCommands.RecordManualCheck(
                        checkId, workspaceId, checkType, summary, "development-operator", idempotencyKey))
                    : verificationRepository.recordVerifiedCheck(new WorkspaceVerificationCommands.RecordVerifiedCheck(
                        checkId, evidenceReceiptId, checkType, summary, idempotencyKey));
                return save.flatMap(strictCheck -> {
                    if (!workspaceId.equals(strictCheck.workspaceId())) {
                        return Mono.error(new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Квитанция проверки относится к другой рабочей области."
                        ));
                    }
                    return checkRepository.findById(strictCheck.id())
                        .switchIfEmpty(Mono.error(new IllegalStateException("Сохранённая проверка не найдена")))
                        .flatMap(saved -> {
                            AgentTaskWorkspaceStatus next = strictCheck.status() == VerificationStatus.FAILED
                                ? AgentTaskWorkspaceStatus.DEFECT_FOUND
                                : AgentTaskWorkspaceStatus.CHECKING;
                            Map<String, Object> details = new LinkedHashMap<>();
                            details.put("checkId", saved.getId().toString());
                            details.put("checkType", saved.getCheckType());
                            details.put("status", strictCheck.status().name());
                            details.put("evidenceOrigin", strictCheck.origin().name());
                            details.put("evidenceIntegrity", strictCheck.integrity().name());
                            details.put("requestedStatus", request.status().name());
                            details.put("routeStepId", nullToEmpty(saved.getRouteStepId()));
                            details.put("assignedAgentId", nullToEmpty(saved.getAssignedAgentId()));
                            return transition(
                                workspace, next, "CHECK_FINISHED", "development-operator", summary, details
                            ).thenReturn(saved);
                        });
                });
            }))
            .onErrorMap(WorkspaceVerificationException.class, this::verificationConflict);
    }

    public Mono<AgentTaskWorkspaceDefect> recordDefect(UUID workspaceId, RecordDefect request) {
        return Mono.defer(() -> recordDefectNow(workspaceId, request));
    }

    private Mono<AgentTaskWorkspaceDefect> recordDefectNow(UUID workspaceId, RecordDefect request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать дефект."));
        }
        if (verificationRepository == null) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Надёжное хранилище дефектов не настроено. Дефект не создан."
            ));
        }
        String observed = redact(requiredText(request.observed(), "Укажите фактическое поведение."));
        requiredText(request.expected(), "Укажите ожидаемое поведение.");
        UUID confirmedFindingId = evidenceUuid(request.evidence(), "confirmedFindingId", true);
        return get(workspaceId)
            .flatMap(workspace -> validateWorkerOwnership(
                workspace,
                request.routeStepId(),
                request.assignedAgentId(),
                request.runId(),
                "DEFECT",
                "development-operator",
                clean(request.observed(), "Запись дефекта")
            ).flatMap(scope -> {
                return verificationRepository.findFinding(confirmedFindingId)
                    .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Подтверждённая находка не найдена."
                    )))
                    .flatMap(finding -> validateConfirmedFinding(workspaceId, request.runId(), finding))
                    .flatMap(finding -> {
                        UUID defectId = deterministicUuid("workspace-defect:" + finding.id());
                        return verificationRepository.openDefect(new WorkspaceVerificationCommands.OpenDefect(
                            defectId,
                            finding.id(),
                            clean(request.severity(), "S2"),
                            "workspace-defect:" + finding.id()
                        ));
                    })
                    .flatMap(strictDefect -> defectRepository.findById(strictDefect.id())
                        .switchIfEmpty(Mono.error(new IllegalStateException("Сохранённый дефект не найден")))
                        .flatMap(saved -> {
                            Map<String, Object> details = new LinkedHashMap<>();
                            details.put("defectId", saved.getId().toString());
                            details.put("confirmedFindingId", confirmedFindingId.toString());
                            details.put("scenarioId", nullToEmpty(saved.getScenarioId()));
                            details.put("severity", saved.getSeverity());
                            details.put("evidenceIntegrity", strictDefect.integrity().name());
                            details.put("routeStepId", nullToEmpty(scope.routeStepId()));
                            details.put("assignedAgentId", nullToEmpty(scope.assignedAgentId()));
                            return transition(
                                workspace,
                                AgentTaskWorkspaceStatus.DEFECT_FOUND,
                                "DEFECT_RECORDED",
                                "development-operator",
                                observed,
                                details
                            ).thenReturn(saved);
                        }));
            }))
            .onErrorMap(WorkspaceVerificationException.class, this::verificationConflict);
    }

    public Mono<AgentTaskWorkspaceEvent> recordRouteArtifact(UUID workspaceId, RecordRouteArtifact request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать артефакт маршрута."));
        }
        return get(workspaceId)
            .flatMap(workspace -> validateWorkerOwnership(
                workspace,
                request.routeStepId(),
                request.assignedAgentId(),
                request.runId(),
                "ARTIFACT",
                request.assignedAgentId(),
                clean(request.summary(), "Запись route artifact")
            ).flatMap(scope -> recordEvent(workspace, "ROUTE_STEP_ARTIFACT_RECORDED",
                scope.assignedAgentId(),
                clean(request.summary(), "Route artifact recorded"),
                workspace.getStatus(),
                workspace.getStatus(),
                Map.of(
                    "routeId", nullToEmpty(scope.routeId()),
                    "runId", nullToEmpty(scope.runId()),
                    "routeStepId", nullToEmpty(scope.routeStepId()),
                    "assignedAgentId", nullToEmpty(scope.assignedAgentId()),
                    "artifactType", clean(request.artifactType(), "GENERAL"),
                    "evidence", withWorkerScope(request.evidence(), scope)
                ),
                List.of())));
    }

    public Mono<AgentTaskWorkspaceDefect> retestDefect(UUID workspaceId, UUID defectId, RetestDefect request) {
        return Mono.defer(() -> retestDefectNow(workspaceId, defectId, request));
    }

    private Mono<AgentTaskWorkspaceDefect> retestDefectNow(UUID workspaceId, UUID defectId, RetestDefect request) {
        String fixSummary = requiredText(request == null ? null : request.fixSummary(), "Укажите что было исправлено.");
        if (verificationRepository == null) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Надёжный контур повторной проверки не настроен."
            ));
        }
        if (request.runId() == null || !hasText(request.executionReceiptId())) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Повторная проверка требует идентификаторы отдельного запуска и его квитанции."
            ));
        }
        UUID executionReceiptId = parseUuid(request.executionReceiptId(), "executionReceiptId");
        UUID retestRunId = deterministicUuid("workspace-retest:" + defectId + ":" + request.runId());
        UUID evidenceReceiptId = deterministicUuid("workspace-retest-evidence:" + executionReceiptId);
        return get(workspaceId)
            .flatMap(workspace -> {
                if (workspace.getLastRunId() == null || !workspace.getLastRunId().equals(request.runId())) {
                    return Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Квитанция повторной проверки не относится к последнему запуску рабочей области."
                    ));
                }
                Mono<com.svedentsov.qa.orchestration.runtime.workspace.verification.EvidenceReceipt> evidence =
                    verificationRepository.acceptEvidence(new WorkspaceVerificationCommands.AcceptExecutionEvidence(
                        evidenceReceiptId,
                        executionReceiptId,
                        EvidenceKind.RETEST_RUN,
                        "workspace-retest-evidence:" + executionReceiptId
                    ));
                return verificationRepository.findDefect(defectId)
                    .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Дефект не найден: " + defectId)))
                    .flatMap(defect -> validateRetestDefect(workspaceId, request.runId(), defect))
                    .flatMap(defect -> evidence.then(Mono.defer(() -> prepareRetest(
                        defect,
                        retestRunId,
                        request.runId(),
                        evidenceReceiptId,
                        redact(fixSummary)
                    ))))
                    .flatMap(outcome -> defectRepository.findById(defectId)
                        .switchIfEmpty(Mono.error(new IllegalStateException("Сохранённый дефект не найден")))
                        .flatMap(saved -> {
                            boolean passed = outcome.retest().status() == VerificationStatus.PASSED
                                && outcome.defect().status() == DefectStatus.CLOSED;
                            AgentTaskWorkspaceStatus next = passed
                                ? AgentTaskWorkspaceStatus.CHECKING
                                : AgentTaskWorkspaceStatus.DEFECT_FOUND;
                            Map<String, Object> details = new LinkedHashMap<>();
                            details.put("defectId", defectId.toString());
                            details.put("retestRunId", retestRunId.toString());
                            details.put("runId", request.runId().toString());
                            details.put("executionReceiptId", executionReceiptId.toString());
                            details.put("evidenceReceiptId", evidenceReceiptId.toString());
                            details.put("retestStatus", outcome.retest().status().name());
                            details.put("defectStatus", outcome.defect().status().name());
                            return transition(
                                workspace,
                                next,
                                passed ? "RETEST_PASSED" : "RETEST_NOT_PASSED",
                                "development-operator",
                                redact(fixSummary),
                                details
                            ).thenReturn(saved);
                        }));
            })
            .onErrorMap(WorkspaceVerificationException.class, this::verificationConflict);
    }

    private Mono<WorkspaceFinding> validateConfirmedFinding(
        UUID workspaceId,
        UUID requestedRunId,
        WorkspaceFinding finding
    ) {
        if (!workspaceId.equals(finding.workspaceId())) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Подтверждённая находка относится к другой рабочей области."
            ));
        }
        if (!finding.confirmed()) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Наблюдение ещё не подтверждено проверяемой квитанцией."
            ));
        }
        if (requestedRunId != null && !requestedRunId.equals(finding.runId())) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Находка относится к другому запуску."
            ));
        }
        return Mono.just(finding);
    }

    private Mono<WorkspaceDefect> validateRetestDefect(
        UUID workspaceId,
        UUID executionRunId,
        WorkspaceDefect defect
    ) {
        if (!workspaceId.equals(defect.workspaceId())) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Дефект не относится к этой рабочей области."
            ));
        }
        if (executionRunId.equals(defect.sourceRunId())) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Повторная проверка должна быть отдельным запуском после исправления."
            ));
        }
        return Mono.just(defect);
    }

    private Mono<RetestOutcome> prepareRetest(
        WorkspaceDefect defect,
        UUID retestRunId,
        UUID executionRunId,
        UUID evidenceReceiptId,
        String fixReference
    ) {
        if (defect.currentRetestRunId() != null) {
            if (defect.currentRetestRunId().equals(retestRunId)) {
                return verificationRepository.findRetest(retestRunId)
                    .switchIfEmpty(Mono.error(new IllegalStateException("Связанный повторный прогон не найден")))
                    .flatMap(retest -> finishRetest(retest, evidenceReceiptId));
            }
            if (defect.status() != DefectStatus.RETEST_FAILED
                && defect.status() != DefectStatus.RETEST_UNKNOWN) {
                return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "У дефекта уже есть другой незавершённый повторный прогон."
                ));
            }
        }

        Mono<WorkspaceDefect> fixed = switch (defect.status()) {
            case OPEN, RETEST_FAILED, RETEST_UNKNOWN -> verificationRepository.linkFix(
                new WorkspaceVerificationCommands.LinkFix(
                    defect.id(),
                    defect.version(),
                    fixReference,
                    "workspace-retest-fix:" + defect.id() + ":" + executionRunId
                )
            );
            case FIXED -> Mono.just(defect);
            case CLOSED -> Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Закрытый дефект нельзя отправить на новый повторный прогон."
            ));
            default -> Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Текущее состояние дефекта не допускает повторный прогон: " + defect.status()
            ));
        };

        return fixed.flatMap(value -> verificationRepository.startRetest(
                new WorkspaceVerificationCommands.StartRetest(
                    retestRunId,
                    value.id(),
                    executionRunId,
                    value.version(),
                    "workspace-retest-start:" + value.id() + ":" + executionRunId
                )
            ))
            .flatMap(retest -> finishRetest(retest, evidenceReceiptId));
    }

    private Mono<RetestOutcome> finishRetest(
        RetestRun retest,
        UUID evidenceReceiptId
    ) {
        Mono<RetestRun> completed = switch (retest.status()) {
            case READY, RUNNING -> verificationRepository.completeRetest(
                new WorkspaceVerificationCommands.CompleteRetest(
                    retest.id(),
                    retest.version(),
                    evidenceReceiptId,
                    "workspace-retest-complete:" + retest.id()
                )
            );
            default -> Mono.just(retest);
        };
        return completed.flatMap(result -> verificationRepository.findDefect(result.defectId())
            .switchIfEmpty(Mono.error(new IllegalStateException("Дефект после повторного прогона не найден")))
            .flatMap(current -> {
                if (result.status() != VerificationStatus.PASSED) {
                    return Mono.just(new RetestOutcome(current, result));
                }
                if (current.status() == DefectStatus.CLOSED) {
                    return Mono.just(new RetestOutcome(current, result));
                }
                if (current.status() != DefectStatus.RETEST_PASSED) {
                    return Mono.error(new IllegalStateException(
                        "Успешная квитанция повторного прогона не перевела дефект в ожидаемое состояние"
                    ));
                }
                return verificationRepository.closeDefect(new WorkspaceVerificationCommands.CloseDefect(
                        current.id(),
                        current.version(),
                        result.id(),
                        "workspace-defect-close:" + current.id() + ":" + result.id()
                    ))
                    .map(closed -> new RetestOutcome(closed, result));
            }));
    }

    public Mono<AgentTaskWorkspaceDiff> diff(UUID workspaceId) {
        return get(workspaceId)
            .flatMap(gitService::diffAsync);
    }

    public Mono<AgentTaskWorkspaceMergeGateResult> mergeGate(UUID workspaceId, WorkspaceCommand command) {
        String actor = abbreviate(actor(command == null ? null : command.actor()), 160);
        String reason = clean(command == null ? null : command.reason(), "Проверка merge gate.");
        if (mergeReadinessService == null || idSource == null || scmSnapshotStore == null) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Проверка готовности рабочей области не настроена. Объединение запрещено."
            ));
        }
        return get(workspaceId)
            .flatMap(workspace -> {
                UUID runId = workspace.getLastRunId();
                if (runId == null) {
                    return Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Готовность нельзя проверить до настоящего запуска маршрута."
                    ));
                }
                AssessMergeReadinessCommand readinessCommand = new AssessMergeReadinessCommand(
                    idSource.next("workspace-merge-readiness"),
                    workspaceId,
                    runId,
                    "workspace-readiness:" + workspaceId + ":" + runId,
                    actor
                );
                return gitService.snapshotAsync(workspace)
                    .flatMap(scmSnapshotStore::append)
                    .then(mergeReadinessService.assess(readinessCommand))
                    .flatMap(decision -> {
                        AgentTaskWorkspaceMergeGateResult result = mergeGateResult(workspace, decision);
                        return transition(
                            workspace,
                            result.nextStatus(),
                            result.allowed() ? "MERGE_GATE_PASSED" : "MERGE_GATE_BLOCKED",
                            actor,
                            reason,
                            result.evidence()
                        ).thenReturn(result);
                    });
            });
    }

    public Mono<AgentTaskWorkspace> abandon(UUID workspaceId, WorkspaceCommand command) {
        String actor = actor(command == null ? null : command.actor());
        String reason = requiredReason(command == null ? null : command.reason(), "Укажите причину отказа от окружения.");
        return get(workspaceId)
            .flatMap(workspace -> {
                if (workspace.getStatus() == AgentTaskWorkspaceStatus.CLEANED) {
                    return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Очищенное окружение нельзя закрыть повторно."));
                }
                workspace.setCleanupRequired(true);
                return transition(workspace, AgentTaskWorkspaceStatus.ABANDONED, "WORKSPACE_ABANDONED", actor, reason, evidence(command));
            });
    }

    public Mono<AgentTaskWorkspace> cleanup(UUID workspaceId, WorkspaceCommand command) {
        String actor = actor(command == null ? null : command.actor());
        String reason = requiredReason(command == null ? null : command.reason(), "Укажите причину очистки окружения.");
        return get(workspaceId)
            .flatMap(workspace -> {
                if (workspace.getStatus() != AgentTaskWorkspaceStatus.MERGED && workspace.getStatus() != AgentTaskWorkspaceStatus.ABANDONED) {
                    return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Очистка разрешена только после merge или отказа от задачи."));
                }
                if ("RUNNING".equalsIgnoreCase(workspace.getRouteStatus()) && workspace.getStatus() != AgentTaskWorkspaceStatus.ABANDONED) {
                    return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Нельзя очистить worktree, пока route run не завершён."));
                }
                Mono<Void> safety = workspace.getStatus() == AgentTaskWorkspaceStatus.ABANDONED
                    ? Mono.empty()
                    : Mono.zip(
                            gitService.uncommittedChangesFactAsync(workspace),
                            gitService.unpushedCommitsFactAsync(workspace)
                    ).flatMap(facts -> {
                        final boolean uncommitted;
                        final boolean unpushed;
                        try {
                            uncommitted = facts.getT1().requireKnown();
                            unpushed = facts.getT2().requireKnown();
                        } catch (IllegalStateException unknown) {
                            return Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "Git не смог достоверно проверить безопасность очистки.",
                                    unknown
                            ));
                        }
                        if (uncommitted) {
                            return Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "Нельзя очистить окружение с незакрытыми изменениями без отказа от задачи."));
                        }
                        if (unpushed) {
                            return Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "Нельзя очистить рабочую ветку с неперенесёнными коммитами."));
                        }
                        return Mono.empty();
                    });
                return safety.then(gitService.cleanupAsync(workspace))
                    .then(Mono.defer(() -> {
                        workspace.setCleanupRequired(false);
                        return transition(workspace, AgentTaskWorkspaceStatus.CLEANED, "WORKSPACE_CLEANED", actor, reason, evidence(command));
                    }));
            });
    }

    private AgentTaskWorkspaceMergeGateResult mergeGateResult(
        AgentTaskWorkspace workspace,
        MergeReadinessDecision decision
    ) {
        boolean allowed = decision.readyForManualMerge();
        List<String> passed = allowed
            ? List.of("Все обязательные результаты запуска подтверждены; рабочая область готова к ручному объединению.")
            : List.of();
        List<String> blocked = decision.reasons().stream()
            .map(this::describeReadinessReason)
            .toList();

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("decisionId", decision.decisionId().toString());
        evidence.put("runId", decision.runId().toString());
        evidence.put("evaluationStatus", decision.status().name());
        evidence.put("reasonCodes", decision.reasons().stream().map(Enum::name).toList());
        evidence.put("inputFingerprint", decision.inputFingerprint());
        evidence.put("decisionHash", decision.decisionHash());
        evidence.put("executionVersion", decision.executionVersion());
        evidence.put("scmVersionPresent", decision.scmVersion().isPresent());
        decision.scmVersion().ifPresent(value -> evidence.put("scmVersion", value));
        evidence.put("snapshotJson", decision.snapshotJson());
        evidence.put("automaticMergeEnabled", decision.automaticMergeEnabled());
        evidence.put("automaticMergePolicy", decision.automaticMergePolicy());
        evidence.put("evaluatedAt", decision.evaluatedAt().toString());

        return new AgentTaskWorkspaceMergeGateResult(
            workspace.getId(),
            allowed,
            allowed ? AgentTaskWorkspaceStatus.READY_FOR_REVIEW : AgentTaskWorkspaceStatus.MERGE_BLOCKED,
            passed,
            blocked,
            evidence
        );
    }

    private String describeReadinessReason(MergeReadinessReasonCode reason) {
        return switch (reason) {
            case SOURCE_HASH_MISMATCH -> "Сохранённые исходные данные изменились или повреждены.";
            case ROUTE_GATE_UNKNOWN, STEP_REQUIREMENT_UNKNOWN, CHECK_REQUIREMENT_UNKNOWN ->
                "Для маршрута не удалось однозначно определить обязательные условия.";
            case RUN_STATUS_UNKNOWN, STEP_STATUS_UNKNOWN, CHECK_UNKNOWN, FINDING_UNKNOWN, DEFECT_UNKNOWN, RETEST_UNKNOWN ->
                "Часть состояния неизвестна; при неопределённости объединение запрещено.";
            case RUN_INCOMPLETE, STEPS_MISSING, STEP_INCOMPLETE, RECEIPT_MISSING, CHECK_INCOMPLETE,
                 FINDING_INCOMPLETE, RETEST_INCOMPLETE ->
                "Запуск или одна из обязательных проверок ещё не завершены.";
            case RUN_FAILED, STEP_FAILED -> "Запуск или один из его шагов завершился с ошибкой.";
            case RECEIPT_INVALID, CHECK_EVIDENCE_INVALID, DEFECT_EVIDENCE_INVALID, SCM_SNAPSHOT_HASH_INVALID ->
                "Одно из доказательств не прошло проверку целостности.";
            case REQUIRED_EVIDENCE_UNKNOWN, REQUIRED_EVIDENCE_MISSING ->
                "Не хватает обязательного результата, указанного маршрутом.";
            case REQUIRED_CHECK_MISSING -> "Не выполнена обязательная проверка.";
            case CONFIRMED_FINDING_WITHOUT_DEFECT ->
                "Подтверждённая проблема ещё не оформлена как дефект.";
            case DEFECT_OPEN -> "Есть открытый дефект или незавершённый повторный прогон.";
            case SCM_SNAPSHOT_MISSING, SCM_CONTEXT_INCOMPLETE ->
                "Не хватает точного снимка состояния исходного кода.";
            case SCM_FACT_UNKNOWN, SCM_SNAPSHOT_STALE ->
                "Состояние исходного кода неизвестно или снимок устарел.";
            case SCM_UPSTREAM_MISSING -> "Для ветки не настроена удалённая ветка сравнения.";
            case SCM_UNCOMMITTED_CHANGES -> "В рабочей области есть несохранённые изменения.";
            case SCM_UNPUSHED_COMMITS -> "В рабочей ветке есть неотправленные изменения.";
            case UI_EVIDENCE_MISSING ->
                "Изменения интерфейса не подтверждены снимками и проверкой доступности.";
        };
    }

    private Mono<WorkerScope> validateWorkerOwnership(
        AgentTaskWorkspace workspace,
        String routeStepId,
        String assignedAgentId,
        UUID runId,
        String action,
        String actor,
        String reason
    ) {
        boolean scoped = hasText(routeStepId) || hasText(assignedAgentId) || runId != null;
        if (!scoped) {
            return Mono.just(WorkerScope.unscoped());
        }
        AgentTaskWorkspaceRoute route = routeSnapshotMapper.fromJson(workspace.getAgentRouteJson());
        if (route == null) {
            return blockWorkerOwnership(workspace, action, actor, reason, routeStepId, assignedAgentId, runId, "ROUTE_NOT_FOUND");
        }
        if (!hasText(routeStepId)) {
            return blockWorkerOwnership(workspace, action, actor, reason, routeStepId, assignedAgentId, runId, "ROUTE_STEP_REQUIRED");
        }
        AgentTaskWorkspaceRouteStep step = routeLifecycleService.findStep(route, routeStepId)
            .orElse(null);
        if (step == null) {
            return blockWorkerOwnership(workspace, action, actor, reason, routeStepId, assignedAgentId, runId, "ROUTE_STEP_NOT_ASSIGNED");
        }
        if (runId != null && !runId.equals(workspace.getLastRunId())) {
            return blockWorkerOwnership(workspace, action, actor, reason, routeStepId, assignedAgentId, runId, "RUN_ID_MISMATCH");
        }
        if (hasText(assignedAgentId) && !assignedAgentId.trim().equals(step.agentId())) {
            return blockWorkerOwnership(workspace, action, actor, reason, routeStepId, assignedAgentId, runId, "AGENT_MISMATCH");
        }
        String effectiveRunId = runId == null
            ? workspace.getLastRunId() == null ? "" : workspace.getLastRunId().toString()
            : runId.toString();
        return Mono.just(new WorkerScope(
            route.routeId() == null ? "" : route.routeId().toString(),
            effectiveRunId,
            step.stepId(),
            step.agentId()
        ));
    }

    private Mono<WorkerScope> blockWorkerOwnership(
        AgentTaskWorkspace workspace,
        String action,
        String actor,
        String reason,
        String routeStepId,
        String assignedAgentId,
        UUID runId,
        String failureType
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("action", nullToEmpty(action));
        details.put("failureType", failureType);
        details.put("attemptedRouteStepId", nullToEmpty(routeStepId));
        details.put("attemptedAssignedAgentId", nullToEmpty(assignedAgentId));
        details.put("attemptedRunId", runId == null ? "" : runId.toString());
        details.put("workspaceId", workspace == null || workspace.getId() == null ? "" : workspace.getId().toString());
        details.put("currentRunId", workspace == null || workspace.getLastRunId() == null ? "" : workspace.getLastRunId().toString());
        return recordEvent(workspace, "ROUTE_STEP_BLOCKED", actor, reason,
            workspace.getStatus(),
            workspace.getStatus(),
            details,
            List.of())
            .then(Mono.<WorkerScope>error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Worker ownership gate заблокировал запись в чужой route step."
            )));
    }

    private Map<String, Object> withWorkerScope(Map<String, Object> evidence, WorkerScope scope) {
        Map<String, Object> result = new LinkedHashMap<>(AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence));
        if (scope != null && scope.scoped()) {
            result.put("routeId", scope.routeId());
            result.put("runId", scope.runId());
            result.put("routeStepId", scope.routeStepId());
            result.put("assignedAgentId", scope.assignedAgentId());
            result.put("ownershipGate", "WORKSPACE_RUN_STEP_AGENT");
        }
        return result;
    }

    private Mono<AgentTaskWorkspace> transition(
        AgentTaskWorkspace workspace,
        AgentTaskWorkspaceStatus next,
        String eventType,
        String actor,
        String reason,
        Map<String, Object> details
    ) {
        return transition(workspace, next, eventType, actor, reason, details, List.of());
    }

    private Mono<AgentTaskWorkspace> transition(
        AgentTaskWorkspace workspace,
        AgentTaskWorkspaceStatus next,
        String eventType,
        String actor,
        String reason,
        Map<String, Object> details,
        List<String> evidenceRefs
    ) {
        AgentTaskWorkspaceStatus before = workspace.getStatus();
        workspace.setStatus(next);
        workspace.setUpdatedAt(Instant.now());
        return workspaceRepository.save(workspace)
            .delayUntil(saved -> recordEvent(saved, eventType, actor, reason, before, next, details, evidenceRefs));
    }

    private Mono<AgentTaskWorkspaceEvent> recordEvent(
        AgentTaskWorkspace workspace,
        String eventType,
        String actor,
        String reason,
        AgentTaskWorkspaceStatus before,
        AgentTaskWorkspaceStatus after,
        Map<String, Object> details,
        List<String> evidenceRefs
    ) {
        AgentTaskWorkspaceEvent event = new AgentTaskWorkspaceEvent();
        event.setId(UUID.randomUUID());
        event.setWorkspaceId(workspace.getId());
        event.setEventType(eventType);
        event.setActor(actor(actor));
        event.setReason(redact(reason));
        event.setStatusBefore(before == null ? null : before.name());
        event.setStatusAfter(after == null ? null : after.name());
        event.setDetailsJson(toJson(details == null ? Map.of() : details));
        event.setEvidenceRefsJson(toJson(evidenceRefs == null ? List.of() : evidenceRefs));
        event.setCreatedAt(Instant.now());
        return entityTemplate.insert(AgentTaskWorkspaceEvent.class).using(event);
    }

    private boolean matches(AgentTaskWorkspace workspace, AgentTaskWorkspaceQuery query) {
        if (query == null || workspace == null) {
            return true;
        }
        if (query.taskId() != null && !query.taskId().equals(workspace.getTaskId())) {
            return false;
        }
        if (query.cleanupRequired() != null && query.cleanupRequired() != Boolean.TRUE.equals(workspace.getCleanupRequired())) {
            return false;
        }
        if (hasText(query.q())) {
            String text = String.join(" ",
                nullToEmpty(workspace.getTaskTitle()),
                nullToEmpty(workspace.getBranchName()),
                nullToEmpty(workspace.getWorktreePath()),
                nullToEmpty(workspace.getRuntimeModeId())
            ).toLowerCase(Locale.ROOT);
            return text.contains(query.q().trim().toLowerCase(Locale.ROOT));
        }
        return true;
    }

    private Mono<Boolean> matchesOpenDefects(AgentTaskWorkspace workspace, AgentTaskWorkspaceQuery query) {
        if (query == null || query.hasOpenDefects() == null || workspace == null || workspace.getId() == null) {
            return Mono.just(true);
        }
        return defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId())
            .any(defect -> defect.getStatus() == AgentTaskWorkspaceDefectStatus.OPEN
                || defect.getStatus() == AgentTaskWorkspaceDefectStatus.RETEST_FAILED
                || "PENDING".equalsIgnoreCase(defect.getRetestStatus()))
            .map(hasOpen -> query.hasOpenDefects().equals(hasOpen));
    }

    private void requireState(AgentTaskWorkspace workspace, List<AgentTaskWorkspaceStatus> allowed) {
        if (!allowed.contains(workspace.getStatus())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Недопустимый статус окружения: " + workspace.getStatus()
            );
        }
    }

    private Map<String, Object> evidence(WorkspaceCommand command) {
        return command == null || command.evidence() == null ? Map.of() : command.evidence();
    }

    private UUID evidenceUuid(Map<String, Object> evidence, String field, boolean required) {
        Object value = evidence == null ? null : evidence.get(field);
        if (value == null || String.valueOf(value).isBlank()) {
            if (required) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "В доказательствах отсутствует обязательный идентификатор " + field + "."
                );
            }
            return null;
        }
        return value instanceof UUID uuid ? uuid : parseUuid(String.valueOf(value), field);
    }

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value == null ? "" : value.trim());
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Поле " + field + " должно содержать корректный UUID.",
                error
            );
        }
    }

    private UUID deterministicUuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseStatusException verificationConflict(WorkspaceVerificationException error) {
        return new ResponseStatusException(
            HttpStatus.CONFLICT,
            "Проверяемое состояние отклонено (" + error.reasonCode() + ").",
            error
        );
    }

    private String requiredReason(String value, String message) {
        return requiredText(value, message);
    }

    private String requiredText(String value, String message) {
        if (!hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value.trim();
    }

    private String actor(String value) {
        return clean(value, "development-operator");
    }

    static String taskTitle(String value, String fallback) {
        String cleanTitle = hasTextStatic(value) ? AgentRuntimeRedactor.redactText(value.trim()) : fallback;
        return abbreviate(cleanTitle, TASK_TITLE_MAX_LENGTH);
    }

    private static String abbreviate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 3) {
            return value.substring(0, maxLength);
        }
        return value.substring(0, maxLength - 3).trim() + "...";
    }

    private String clean(String value, String fallback) {
        return hasText(value) ? redact(value.trim()) : fallback;
    }

    private String redact(String value) {
        return AgentRuntimeRedactor.redactText(value);
    }

    private String toJson(Object value) {
        try {
            if (value instanceof Map<?, ?> map) {
                return objectMapper.writeValueAsString(AgentRuntimeImmutableMaps.copyNestedStringKeys(map));
            }
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать данные рабочего окружения", error);
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean hasTextStatic(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Worker Scope, передаваемый внутри контура рабочих областей agent runtime.
     */
    private record WorkerScope(
        String routeId,
        String runId,
        String routeStepId,
        String assignedAgentId
    ) {
        static WorkerScope unscoped() {
            return new WorkerScope("", "", "", "");
        }

        boolean scoped() {
            return routeStepId != null && !routeStepId.isBlank();
        }
    }

    private record RetestOutcome(WorkspaceDefect defect, RetestRun retest) {
    }
}
