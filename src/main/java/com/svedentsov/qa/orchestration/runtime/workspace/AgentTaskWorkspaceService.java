package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.CreateWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.RecordCheck;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.RecordDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.RecordRouteArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.RetestDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.WorkspaceCommand;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Service, используемый в контуре рабочих областей agent runtime.
 */
@Service
public class AgentTaskWorkspaceService {

    private static final String PROFILE_FROZEN = "FROZEN";
    static final int TASK_TITLE_MAX_LENGTH = 255;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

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
            ObjectMapper objectMapper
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
                .flatMap(preparing -> Mono.fromCallable(() -> gitService.createWorkspace(workspaceId, request.repoRoot(), request.baseRef(), request.taskTitle()))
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
                            )).delayUntil(saved -> recordEvent(saved, "ROUTE_RECOMMENDED", "Codex", route.recommendationReason(),
                                    AgentTaskWorkspaceStatus.READY,
                                    AgentTaskWorkspaceStatus.READY,
                                    routeSnapshotMapper.toMap(route),
                                    List.of()));
                        })
                        .onErrorResume(error -> {
                            preparing.setFailureType("GIT_OPERATION_FAILED");
                            preparing.setFailureMessage(redact(error.getMessage()));
                            return transition(preparing, AgentTaskWorkspaceStatus.FAILED, "WORKSPACE_FAILED", actor, reason, Map.of(
                                    "failureType", "GIT_OPERATION_FAILED",
                                    "message", redact(error.getMessage())
                            )).then(Mono.error(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, redact(error.getMessage()), error)));
                        }));
    }

    public Mono<AgentTaskWorkspace> startRun(UUID workspaceId, WorkspaceCommand command) {
        String actor = actor(command == null ? null : command.actor());
        String reason = requiredReason(command == null ? null : command.reason(), "Укажите причину запуска.");
        return get(workspaceId)
                .flatMap(workspace -> {
                    requireState(workspace, List.of(AgentTaskWorkspaceStatus.READY, AgentTaskWorkspaceStatus.DEFECT_FOUND, AgentTaskWorkspaceStatus.READY_FOR_REVIEW));
                    UUID runId = UUID.randomUUID();
                    AgentTaskRuntimeProfileSnapshot profile = profileService.fromJson(workspace.getRuntimeProfileJson());
                    AgentTaskWorkspaceRoute currentRoute = routeSnapshotMapper.fromJson(workspace.getAgentRouteJson());
                    if (currentRoute == null) {
                        currentRoute = routeFactory.recommend(workspace, profile, jsonMap(workspace.getWorktreeLifecycleJson()), Instant.now());
                    }
                    AgentTaskWorkspaceRoute runningRoute = routeLifecycleService.start(currentRoute, workspace, runId, Instant.now());
                    workspace.setLastRunId(runId);
                    workspace.setAgentRouteId(runningRoute.routeId());
                    workspace.setRouteStatus(runningRoute.status().name());
                    workspace.setAgentRouteJson(routeSnapshotMapper.toJson(runningRoute));
                    return transition(workspace, AgentTaskWorkspaceStatus.RUNNING, "RUN_STARTED", actor, reason, Map.of(
                                    "runId", runId.toString(),
                                    "routeId", runningRoute.routeId().toString(),
                                    "primaryAgentId", runningRoute.primaryAgentId(),
                                    "taskWorkspaceId", workspace.getId().toString(),
                                    "workingDirectory", workspace.getWorktreePath(),
                                    "runtimeModeId", workspace.getRuntimeModeId(),
                                    "runtimeModeFingerprint", workspace.getRuntimeModeFingerprint(),
                                    "agentRoute", routeSnapshotMapper.toMap(runningRoute)
                            ))
                            .flatMap(started -> recordEvent(started, "ROUTE_FROZEN", actor, reason,
                                    AgentTaskWorkspaceStatus.RUNNING,
                                    AgentTaskWorkspaceStatus.RUNNING,
                                    Map.of(
                                            "routeId", runningRoute.routeId().toString(),
                                            "runId", runId.toString(),
                                            "runtimeModeId", workspace.getRuntimeModeId(),
                                            "runtimeModeFingerprint", workspace.getRuntimeModeFingerprint()
                                    ),
                                    List.of())
                                    .then(recordEvent(started, "ROUTE_STARTED", actor, reason,
                                            AgentTaskWorkspaceStatus.RUNNING,
                                            AgentTaskWorkspaceStatus.RUNNING,
                                            routeSnapshotMapper.toMap(runningRoute),
                                            List.of()))
                                    .then(emitRouteRunEvents(started, runningRoute, actor))
                                    .then(Mono.defer(() -> {
                                        AgentTaskWorkspaceRoute completedRoute = routeLifecycleService.complete(runningRoute, started, runId, Instant.now());
                                        started.setRouteStatus(completedRoute.status().name());
                                        started.setAgentRouteJson(routeSnapshotMapper.toJson(completedRoute));
                                        return workspaceRepository.save(started)
                                                .delayUntil(saved -> recordEvent(saved, "ROUTE_GATE_PASSED", "test-quality-gate",
                                                        "Маршрут завершён; merge gate всё ещё требует checks, UI proof и retest при дефектах.",
                                                        AgentTaskWorkspaceStatus.RUNNING,
                                                        AgentTaskWorkspaceStatus.RUNNING,
                                                        Map.of(
                                                                "routeId", completedRoute.routeId().toString(),
                                                                "runId", runId.toString(),
                                                                "routeStatus", completedRoute.status().name(),
                                                                "steps", completedRoute.steps().size(),
                                                                "completionGate", completedRoute.completionGate()
                                                        ),
                                                        List.of()))
                                                .thenReturn(started);
                                    })));
                });
    }

    public Mono<AgentTaskWorkspaceCheck> recordCheck(UUID workspaceId, RecordCheck request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать результат проверки."));
        }
        return get(workspaceId)
                .flatMap(workspace -> validateWorkerOwnership(
                        workspace,
                        request.routeStepId(),
                        request.assignedAgentId(),
                        request.runId(),
                        "CHECK",
                        "Codex",
                        clean(request.summary(), "Запись проверки")
                ).flatMap(scope -> {
                    Instant now = Instant.now();
                    AgentTaskWorkspaceCheck check = new AgentTaskWorkspaceCheck();
                    check.setId(UUID.randomUUID());
                    check.setWorkspaceId(workspaceId);
                    check.setCheckType(clean(request.checkType(), "GENERAL"));
                    check.setCommand(redact(request.command()));
                    check.setStatus(request.status() == null ? AgentTaskWorkspaceCheckStatus.PASSED : request.status());
                    check.setExitCode(request.exitCode());
                    check.setStartedAt(now);
                    check.setFinishedAt(now);
                    check.setSummary(redact(clean(request.summary(), check.getStatus() == AgentTaskWorkspaceCheckStatus.PASSED
                            ? "Проверка пройдена."
                            : "Проверка зафиксирована.")));
                    check.setLogRef(redact(request.logRef()));
                    check.setRouteStepId(scope.routeStepId());
                    check.setAssignedAgentId(scope.assignedAgentId());
                    check.setEvidenceJson(toJson(withWorkerScope(request.evidence(), scope)));
                    check.setCreatedAt(now);
                    check.setUpdatedAt(now);
                    AgentTaskWorkspaceStatus next = check.getStatus() == AgentTaskWorkspaceCheckStatus.FAILED
                            ? AgentTaskWorkspaceStatus.DEFECT_FOUND
                            : AgentTaskWorkspaceStatus.CHECKING;
                    return entityTemplate.insert(AgentTaskWorkspaceCheck.class).using(check)
                            .delayUntil(saved -> transition(workspace, next, "CHECK_FINISHED", "Codex", saved.getSummary(), Map.of(
                                    "checkId", saved.getId().toString(),
                                    "checkType", saved.getCheckType(),
                                    "status", saved.getStatus().name(),
                                    "routeStepId", nullToEmpty(saved.getRouteStepId()),
                                    "assignedAgentId", nullToEmpty(saved.getAssignedAgentId())
                            )))
                            .thenReturn(check);
                }));
    }

    public Mono<AgentTaskWorkspaceDefect> recordDefect(UUID workspaceId, RecordDefect request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно передать дефект."));
        }
        return get(workspaceId)
                .flatMap(workspace -> validateWorkerOwnership(
                        workspace,
                        request.routeStepId(),
                        request.assignedAgentId(),
                        request.runId(),
                        "DEFECT",
                        "Codex",
                        clean(request.observed(), "Запись дефекта")
                ).flatMap(scope -> {
                    Instant now = Instant.now();
                    AgentTaskWorkspaceDefect defect = new AgentTaskWorkspaceDefect();
                    defect.setId(UUID.randomUUID());
                    defect.setWorkspaceId(workspaceId);
                    defect.setScenarioId(clean(request.scenarioId(), "UI-WT"));
                    defect.setSeverity(clean(request.severity(), "S2"));
                    defect.setStatus(AgentTaskWorkspaceDefectStatus.OPEN);
                    defect.setObserved(redact(requiredText(request.observed(), "Укажите фактическое поведение.")));
                    defect.setExpected(redact(requiredText(request.expected(), "Укажите ожидаемое поведение.")));
                    defect.setRetestStatus("PENDING");
                    defect.setRouteStepId(scope.routeStepId());
                    defect.setAssignedAgentId(scope.assignedAgentId());
                    defect.setEvidenceJson(toJson(withWorkerScope(request.evidence(), scope)));
                    defect.setCreatedAt(now);
                    defect.setUpdatedAt(now);
                    return entityTemplate.insert(AgentTaskWorkspaceDefect.class).using(defect)
                            .delayUntil(saved -> transition(workspace, AgentTaskWorkspaceStatus.DEFECT_FOUND, "DEFECT_RECORDED", "Codex", saved.getObserved(), Map.of(
                                    "defectId", saved.getId().toString(),
                                    "scenarioId", saved.getScenarioId(),
                                    "severity", saved.getSeverity(),
                                    "routeStepId", nullToEmpty(saved.getRouteStepId()),
                                    "assignedAgentId", nullToEmpty(saved.getAssignedAgentId())
                            )))
                            .thenReturn(defect);
                }));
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
        String fixSummary = requiredText(request == null ? null : request.fixSummary(), "Укажите что было исправлено.");
        return get(workspaceId)
                .then(defectRepository.findById(defectId)
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Дефект не найден: " + defectId))))
                .flatMap(defect -> {
                    if (!workspaceId.equals(defect.getWorkspaceId())) {
                        return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Дефект не относится к этому окружению."));
                    }
                    Instant now = Instant.now();
                    defect.setFixSummary(redact(fixSummary));
                    defect.setStatus(AgentTaskWorkspaceDefectStatus.RETEST_PASSED);
                    defect.setRetestStatus("RETEST_PASSED");
                    defect.setEvidenceJson(toJson(request == null ? Map.of() : request.evidence()));
                    defect.setClosedAt(now);
                    defect.setUpdatedAt(now);
                    return defectRepository.save(defect)
                            .delayUntil(saved -> get(workspaceId)
                                    .flatMap(workspace -> transition(workspace, AgentTaskWorkspaceStatus.CHECKING, "RETEST_PASSED", "Codex", saved.getFixSummary(), Map.of(
                                            "defectId", saved.getId().toString(),
                                            "scenarioId", saved.getScenarioId()
                                    ))))
                            .thenReturn(defect);
                });
    }

    public Mono<AgentTaskWorkspaceDiff> diff(UUID workspaceId) {
        return get(workspaceId)
                .flatMap(workspace -> Mono.fromCallable(() -> gitService.diff(workspace)));
    }

    public Mono<AgentTaskWorkspaceMergeGateResult> mergeGate(UUID workspaceId, WorkspaceCommand command) {
        String actor = actor(command == null ? null : command.actor());
        String reason = clean(command == null ? null : command.reason(), "Проверка merge gate.");
        return get(workspaceId)
                .flatMap(workspace -> Mono.zip(
                                checks(workspaceId).collectList(),
                                defects(workspaceId).collectList(),
                                diff(workspaceId).onErrorReturn(new AgentTaskWorkspaceDiff("", "", List.of(), List.of("Diff недоступен.")))
                        )
                        .flatMap(tuple -> {
                            AgentTaskWorkspaceMergeGateResult result = evaluateMergeGate(workspace, tuple.getT1(), tuple.getT2(), tuple.getT3());
                            AgentTaskWorkspaceStatus next = result.allowed()
                                    ? AgentTaskWorkspaceStatus.READY_FOR_REVIEW
                                    : AgentTaskWorkspaceStatus.MERGE_BLOCKED;
                            return transition(workspace, next, result.allowed() ? "MERGE_GATE_PASSED" : "MERGE_GATE_BLOCKED", actor, reason, result.evidence())
                                    .thenReturn(result);
                        }));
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
                    if (gitService.hasUncommittedChanges(workspace) && workspace.getStatus() != AgentTaskWorkspaceStatus.ABANDONED) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Нельзя очистить окружение с незакрытыми изменениями без отказа от задачи."));
                    }
                    if (gitService.hasUnpushedCommits(workspace) && workspace.getStatus() != AgentTaskWorkspaceStatus.ABANDONED) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Нельзя очистить worktree с неперенесёнными коммитами."));
                    }
                    return Mono.fromRunnable(() -> gitService.cleanup(workspace))
                            .then(Mono.defer(() -> {
                                workspace.setCleanupRequired(false);
                                return transition(workspace, AgentTaskWorkspaceStatus.CLEANED, "WORKSPACE_CLEANED", actor, reason, evidence(command));
                            }));
                });
    }

    private AgentTaskWorkspaceMergeGateResult evaluateMergeGate(
            AgentTaskWorkspace workspace,
            List<AgentTaskWorkspaceCheck> checks,
            List<AgentTaskWorkspaceDefect> defects,
            AgentTaskWorkspaceDiff diff
    ) {
        List<String> passed = new ArrayList<>();
        List<String> blocked = new ArrayList<>();
        boolean hasPassedCheck = checks.stream().anyMatch(check -> check.getStatus() == AgentTaskWorkspaceCheckStatus.PASSED);
        boolean hasUiEvidence = checks.stream().anyMatch(check ->
                check.getStatus() == AgentTaskWorkspaceCheckStatus.PASSED
                        && "UI_CODEX_BROWSER".equalsIgnoreCase(check.getCheckType()));
        boolean touchesUi = diff.changedFiles().stream().anyMatch(file ->
                file.replace('\\', '/').contains("src/main/resources/frontend/"));
        boolean openDefects = defects.stream().anyMatch(defect ->
                defect.getStatus() == AgentTaskWorkspaceDefectStatus.OPEN
                        || defect.getStatus() == AgentTaskWorkspaceDefectStatus.RETEST_FAILED
                        || "PENDING".equalsIgnoreCase(defect.getRetestStatus()));
        AgentTaskWorkspaceRoute route = routeSnapshotMapper.fromJson(workspace.getAgentRouteJson());
        boolean routeCompleted = routeLifecycleService.completed(route);

        if (routeCompleted) {
            passed.add("Agent route завершён и все subagent-шаги имеют артефакты.");
        } else {
            blocked.add("Agent route не завершён: нужен route run с артефактами всех шагов.");
        }
        if (hasPassedCheck) {
            passed.add("Есть минимум одна успешная проверка.");
        } else {
            blocked.add("Нет успешных проверок.");
        }
        if (!openDefects) {
            passed.add("Открытых дефектов нет.");
        } else {
            blocked.add("Есть открытые дефекты или ожидающий ретест.");
        }
        if (!touchesUi || hasUiEvidence) {
            passed.add(touchesUi ? "UI evidence через Codex Browser есть." : "UI changes не обнаружены.");
        } else {
            blocked.add("Изменен UI, но нет успешной проверки через встроенный браузер Codex.");
        }
        if (profileService.fingerprintMatches(workspace.getRuntimeModeId(), workspace.getRuntimeModeFingerprint())) {
            passed.add("Frozen runtime profile совпадает с текущей политикой.");
        } else {
            blocked.add("Fingerprint режима изменился, требуется повторная проверка.");
        }
        if (!properties.isTaskWorkspacesMergeEnabled()) {
            blocked.add("Автоматический merge отключен feature flag; доступна только подготовка к ревью.");
        }

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("passedChecks", checks.stream().filter(check -> check.getStatus() == AgentTaskWorkspaceCheckStatus.PASSED).count());
        evidence.put("defects", defects.size());
        evidence.put("openDefects", openDefects);
        evidence.put("touchesUi", touchesUi);
        evidence.put("uiEvidence", hasUiEvidence);
        evidence.put("diffWarnings", diff.warnings());
        evidence.put("runtimeModeId", workspace.getRuntimeModeId());
        evidence.put("runtimeModeFingerprint", workspace.getRuntimeModeFingerprint());

        boolean allowed = blocked.stream().noneMatch(reason -> !reason.startsWith("Автоматический merge отключен"));
        evidence.put("routeId", route == null || route.routeId() == null ? "" : route.routeId().toString());
        evidence.put("routeStatus", workspace.getRouteStatus());
        evidence.put("routeCompleted", routeCompleted);
        evidence.put("routeStepCount", route == null ? 0 : route.steps().size());

        return new AgentTaskWorkspaceMergeGateResult(
                workspace.getId(),
                allowed,
                allowed ? AgentTaskWorkspaceStatus.READY_FOR_REVIEW : AgentTaskWorkspaceStatus.MERGE_BLOCKED,
                passed,
                blocked,
                evidence
        );
    }

    private Mono<Void> emitRouteRunEvents(
            AgentTaskWorkspace workspace,
            AgentTaskWorkspaceRoute route,
            String actor
    ) {
        if (route == null || route.steps().isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(route.steps())
                .concatMap(step -> recordEvent(workspace, "SUBAGENT_STARTED", step.agentId(),
                                "Старт шага маршрута: " + step.displayName(),
                                AgentTaskWorkspaceStatus.RUNNING,
                                AgentTaskWorkspaceStatus.RUNNING,
                                stepDetails(route, step, "started"),
                                List.of())
                        .then(recordEvent(workspace, "SUBAGENT_PROGRESS", step.agentId(),
                                "Шаг выполняет scoped задачу в своём worktree context.",
                                AgentTaskWorkspaceStatus.RUNNING,
                                AgentTaskWorkspaceStatus.RUNNING,
                                stepDetails(route, step, "progress"),
                                List.of()))
                        .then(recordEvent(workspace, "ROUTE_STEP_ARTIFACT_RECORDED", step.agentId(),
                                "Шаг записал ожидаемые артефакты: " + String.join(", ", step.expectedArtifacts()),
                                AgentTaskWorkspaceStatus.RUNNING,
                                AgentTaskWorkspaceStatus.RUNNING,
                                stepDetails(route, step, "artifact"),
                                List.of()))
                        .then(recordEvent(workspace, "SUBAGENT_FINISHED", step.agentId(),
                                "Шаг завершён: " + step.displayName(),
                                AgentTaskWorkspaceStatus.RUNNING,
                                AgentTaskWorkspaceStatus.RUNNING,
                                stepDetails(route, step, "finished"),
                                List.of())))
                .then();
    }

    private Map<String, Object> stepDetails(
            AgentTaskWorkspaceRoute route,
            AgentTaskWorkspaceRouteStep step,
            String phase
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("routeId", route.routeId() == null ? "" : route.routeId().toString());
        details.put("runId", route.runId() == null ? "" : route.runId().toString());
        details.put("routeStepId", step.stepId());
        details.put("parentStepId", nullToEmpty(step.parentStepId()));
        details.put("agentId", step.agentId());
        details.put("role", step.role() == null ? "" : step.role().name());
        details.put("phase", phase);
        details.put("workingDirectory", step.workingDirectory());
        details.put("runtimeModeId", step.runtimeModeId());
        details.put("runtimeModeFingerprint", step.runtimeModeFingerprint());
        details.put("workerScope", step.workerScope());
        details.put("expectedArtifacts", step.expectedArtifacts());
        details.put("requiredChecks", step.requiredChecks());
        return details;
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

    private Map<String, Object> jsonMap(String value) {
        if (!hasText(value)) {
            return Map.of();
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(objectMapper.readValue(value, MAP_TYPE));
        } catch (Exception ignored) {
            return Map.of("raw", redact(value));
        }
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
        return clean(value, "Codex");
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
}
