package com.svedentsov.qa.orchestration.runtime.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceQuery;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceService;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Controller, используемый в контуре HTTP API agent runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/task-workspaces")
@Tag(name = "Агентский режим", description = "Изолированные рабочие окружения агентских задач")
public class AgentTaskWorkspaceController {

    private final AgentTaskWorkspaceService service;
    private final ObjectMapper objectMapper;

    public AgentTaskWorkspaceController(AgentTaskWorkspaceService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    @Operation(summary = "Получить список рабочих окружений задач")
    public Flux<AgentTaskWorkspaceApiDtos.Workspace> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String runtimeModeId,
            @RequestParam(required = false) UUID taskBoardId,
            @RequestParam(required = false) UUID taskId,
            @RequestParam(required = false) Boolean hasOpenDefects,
            @RequestParam(required = false) Boolean cleanupRequired,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "50") int limit
    ) {
        AgentTaskWorkspaceQuery query = new AgentTaskWorkspaceQuery(
                parseStatus(status),
                runtimeModeId,
                taskBoardId,
                taskId,
                hasOpenDefects,
                cleanupRequired,
                q,
                limit
        );
        return service.list(query).map(workspace -> AgentTaskWorkspaceApiDtos.Workspace.from(workspace, objectMapper));
    }

    @PostMapping
    @Operation(summary = "Создать изолированное рабочее окружение задачи")
    public Mono<AgentTaskWorkspaceApiDtos.Workspace> create(
            @RequestBody AgentTaskWorkspaceRequests.CreateWorkspace request
    ) {
        return service.create(request)
                .map(workspace -> AgentTaskWorkspaceApiDtos.Workspace.from(workspace, objectMapper));
    }

    @GetMapping("/{workspaceId}")
    @Operation(summary = "Получить детали рабочего окружения задачи")
    public Mono<AgentTaskWorkspaceApiDtos.Detail> details(@PathVariable UUID workspaceId) {
        return Mono.zip(
                        service.get(workspaceId),
                        service.checks(workspaceId).collectList(),
                        service.defects(workspaceId).collectList(),
                        service.events(workspaceId).collectList()
                )
                .map(tuple -> new AgentTaskWorkspaceApiDtos.Detail(
                        AgentTaskWorkspaceApiDtos.Workspace.from(tuple.getT1(), objectMapper),
                        tuple.getT2().stream().map(check -> AgentTaskWorkspaceApiDtos.Check.from(check, objectMapper)).toList(),
                        tuple.getT3().stream().map(defect -> AgentTaskWorkspaceApiDtos.Defect.from(defect, objectMapper)).toList(),
                        tuple.getT4().stream().map(event -> AgentTaskWorkspaceApiDtos.Event.from(event, objectMapper)).toList()
                ));
    }

    @GetMapping("/{workspaceId}/events")
    @Operation(summary = "Получить audit timeline рабочего окружения")
    public Flux<AgentTaskWorkspaceApiDtos.Event> events(@PathVariable UUID workspaceId) {
        return service.events(workspaceId).map(event -> AgentTaskWorkspaceApiDtos.Event.from(event, objectMapper));
    }

    @GetMapping("/{workspaceId}/diff")
    @Operation(summary = "Получить безопасный diff рабочего окружения")
    public Mono<AgentTaskWorkspaceApiDtos.Diff> diff(@PathVariable UUID workspaceId) {
        return service.diff(workspaceId).map(AgentTaskWorkspaceApiDtos.Diff::from);
    }

    @PostMapping("/{workspaceId}/runs")
    @Operation(summary = "Зафиксировать запуск задачи в рабочем окружении")
    public Mono<AgentTaskWorkspaceApiDtos.Workspace> startRun(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) AgentTaskWorkspaceRequests.WorkspaceCommand command
    ) {
        return service.startRun(workspaceId, command)
                .map(workspace -> AgentTaskWorkspaceApiDtos.Workspace.from(workspace, objectMapper));
    }

    @PostMapping("/{workspaceId}/checks")
    @Operation(summary = "Зафиксировать проверку рабочего окружения")
    public Mono<AgentTaskWorkspaceApiDtos.Check> recordCheck(
            @PathVariable UUID workspaceId,
            @RequestBody AgentTaskWorkspaceRequests.RecordCheck request
    ) {
        return service.recordCheck(workspaceId, request)
                .map(check -> AgentTaskWorkspaceApiDtos.Check.from(check, objectMapper));
    }

    @PostMapping("/{workspaceId}/defects")
    @Operation(summary = "Зафиксировать дефект рабочего окружения")
    public Mono<AgentTaskWorkspaceApiDtos.Defect> recordDefect(
            @PathVariable UUID workspaceId,
            @RequestBody AgentTaskWorkspaceRequests.RecordDefect request
    ) {
        return service.recordDefect(workspaceId, request)
                .map(defect -> AgentTaskWorkspaceApiDtos.Defect.from(defect, objectMapper));
    }

    @PostMapping("/{workspaceId}/route-artifacts")
    @Operation(summary = "Зафиксировать артефакт шага маршрута с проверкой worker ownership")
    public Mono<AgentTaskWorkspaceApiDtos.Event> recordRouteArtifact(
            @PathVariable UUID workspaceId,
            @RequestBody AgentTaskWorkspaceRequests.RecordRouteArtifact request
    ) {
        return service.recordRouteArtifact(workspaceId, request)
                .map(event -> AgentTaskWorkspaceApiDtos.Event.from(event, objectMapper));
    }

    @PostMapping("/{workspaceId}/defects/{defectId}/retest")
    @Operation(summary = "Зафиксировать успешный ретест дефекта")
    public Mono<AgentTaskWorkspaceApiDtos.Defect> retestDefect(
            @PathVariable UUID workspaceId,
            @PathVariable UUID defectId,
            @RequestBody AgentTaskWorkspaceRequests.RetestDefect request
    ) {
        return service.retestDefect(workspaceId, defectId, request)
                .map(defect -> AgentTaskWorkspaceApiDtos.Defect.from(defect, objectMapper));
    }

    @PostMapping("/{workspaceId}/merge-gate")
    @Operation(summary = "Проверить готовность рабочего окружения к merge")
    public Mono<AgentTaskWorkspaceApiDtos.MergeGate> mergeGate(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) AgentTaskWorkspaceRequests.WorkspaceCommand command
    ) {
        return service.mergeGate(workspaceId, command)
                .map(AgentTaskWorkspaceApiDtos.MergeGate::from);
    }

    @PostMapping("/{workspaceId}/abandon")
    @Operation(summary = "Закрыть рабочее окружение без merge")
    public Mono<AgentTaskWorkspaceApiDtos.Workspace> abandon(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) AgentTaskWorkspaceRequests.WorkspaceCommand command
    ) {
        return service.abandon(workspaceId, command)
                .map(workspace -> AgentTaskWorkspaceApiDtos.Workspace.from(workspace, objectMapper));
    }

    @PostMapping("/{workspaceId}/cleanup")
    @Operation(summary = "Очистить управляемую Git worktree рабочего окружения")
    public Mono<AgentTaskWorkspaceApiDtos.Workspace> cleanup(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) AgentTaskWorkspaceRequests.WorkspaceCommand command
    ) {
        return service.cleanup(workspaceId, command)
                .map(workspace -> AgentTaskWorkspaceApiDtos.Workspace.from(workspace, objectMapper));
    }

    private AgentTaskWorkspaceStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return AgentTaskWorkspaceStatus.valueOf(value.trim().toUpperCase());
    }
}
