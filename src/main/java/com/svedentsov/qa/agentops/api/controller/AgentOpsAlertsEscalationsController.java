package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertDryRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertRuleEnabledRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertRuleUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsEscalationChainUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAlertDryRunResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAlertsWorkspaceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsAlertEvaluationService;
import com.svedentsov.qa.agentops.application.service.AgentOpsAlertsWorkspaceService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/alerts-escalations")
@RequiredArgsConstructor
@Tag(name = "AgentOps: алерты и эскалации", description = "Рабочая область правил алертов, эскалационных цепочек и действий по алертам")
public class AgentOpsAlertsEscalationsController {

    private final AgentOpsAlertsWorkspaceService workspaceService;
    private final AgentOpsAlertEvaluationService alertEvaluationService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workspace")
    @Operation(summary = "Получить рабочую область алертов и эскалаций")
    public Mono<AgentOpsAlertsWorkspaceResponse> getWorkspace(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) String ruleSeverity,
            @RequestParam(required = false) String ruleStatus,
            @RequestParam(required = false) Boolean activeOnly,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String alertSeverity,
            @RequestParam(required = false) String alertStatus,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(workspaceService.getWorkspace(
                        projectId,
                        modelVersionId,
                        query,
                        sourceType,
                        ruleSeverity,
                        ruleStatus,
                        activeOnly,
                        agentName,
                        alertSeverity,
                        alertStatus,
                        offset,
                        limit
                ));
    }

    @PostMapping("/rules")
    @Operation(summary = "Создать метаданные правила алерта")
    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> createRule(
            @RequestBody AgentOpsAlertRuleUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.createRule(request));
    }

    @PutMapping("/rules/{ruleId}")
    @Operation(summary = "Обновить метаданные правила алерта")
    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> updateRule(
            @PathVariable UUID ruleId,
            @RequestBody AgentOpsAlertRuleUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.updateRule(ruleId, request));
    }

    @PatchMapping("/rules/{ruleId}/enabled")
    @Operation(summary = "Включить или отключить правило алерта")
    public Mono<AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto> updateRuleEnabled(
            @PathVariable UUID ruleId,
            @RequestBody AgentOpsAlertRuleEnabledRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.updateRuleEnabled(ruleId, request));
    }

    @PostMapping("/rules/dry-run")
    @Operation(summary = "Проверить правила алертов на сохраненной оценочной карте без создания алертов")
    public Mono<AgentOpsAlertDryRunResponse> dryRunRules(
            @RequestBody AgentOpsAlertDryRunRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(alertEvaluationService.dryRun(request));
    }

    @PostMapping("/alerts/{alertId}/acknowledge")
    @Operation(summary = "Подтвердить активный алерт")
    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> acknowledgeAlert(
            @PathVariable UUID alertId,
            @RequestBody(required = false) AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.acknowledgeAlert(alertId, request == null
                        ? AgentOpsAlertActionRequest.builder().build()
                        : request));
    }

    @PostMapping("/alerts/{alertId}/resolve")
    @Operation(summary = "Закрыть алерт")
    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> resolveAlert(
            @PathVariable UUID alertId,
            @RequestBody(required = false) AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.resolveAlert(alertId, request == null
                        ? AgentOpsAlertActionRequest.builder().build()
                        : request));
    }

    @PostMapping("/alerts/{alertId}/assign")
    @Operation(summary = "Назначить ответственного за алерт")
    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> assignAlert(
            @PathVariable UUID alertId,
            @RequestBody AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.assignAlert(alertId, request));
    }

    @PostMapping("/alerts/{alertId}/snooze")
    @Operation(summary = "Отложить следующую эскалацию алерта")
    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> snoozeAlert(
            @PathVariable UUID alertId,
            @RequestBody AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.snoozeAlert(alertId, request));
    }

    @PostMapping("/alerts/{alertId}/comments")
    @Operation(summary = "Добавить комментарий к алерту")
    public Mono<AgentOpsAlertsWorkspaceResponse.RecentAlertDto> commentAlert(
            @PathVariable UUID alertId,
            @RequestBody AgentOpsAlertActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.commentAlert(alertId, request));
    }

    @PostMapping("/escalation-chains")
    @Operation(summary = "Создать эскалационную цепочку")
    public Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> createChain(
            @RequestBody AgentOpsEscalationChainUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.createChain(request));
    }

    @PutMapping("/escalation-chains/{chainId}")
    @Operation(summary = "Обновить эскалационную цепочку")
    public Mono<AgentOpsAlertsWorkspaceResponse.EscalationChainDto> updateChain(
            @PathVariable UUID chainId,
            @RequestBody AgentOpsEscalationChainUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(workspaceService.updateChain(chainId, request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException exception) {
        return Map.of(
                "error", "alerts_escalations_request_invalid",
                "message", exception.getMessage()
        );
    }
}
