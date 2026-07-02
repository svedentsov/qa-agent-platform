package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalQualityCheckRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalQualityRuleEnabledRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalQualityRuleUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityReferenceResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleListResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalQualityCheckService;
import com.svedentsov.qa.agentops.application.service.SignalQualityRuleCommandService;
import com.svedentsov.qa.agentops.application.service.SignalQualityRuleQueryService;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "Правила качества сигналов AgentOps", description = "Правила, проверяющие полноту и корректность сигналов перед расчетом метрик")
public class SignalQualityRuleController {

    private final SignalQualityRuleQueryService queryService;
    private final SignalQualityRuleCommandService commandService;
    private final SignalQualityCheckService checkService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/signal-quality-rules")
    @Operation(summary = "Найти правила качества сигналов")
    public Mono<SignalQualityRuleListResponse> searchRules(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(queryService.searchRules(query, domain, severity, action, enabled, offset, limit));
    }

    @PostMapping("/signal-quality-rules")
    @Operation(summary = "Создать правило качества сигналов")
    public Mono<SignalQualityRuleResponse> createRule(@RequestBody SignalQualityRuleUpsertRequest request) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(commandService.createRule(request));
    }

    @GetMapping("/signal-quality-rules/groups")
    @Operation(summary = "Получить группы правил качества сигналов")
    public Flux<SignalQualityReferenceResponse.GroupDto> getGroups() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getGroups());
    }

    @GetMapping("/signal-quality-rules/profiles")
    @Operation(summary = "Получить профили качества сигналов")
    public Flux<SignalQualityReferenceResponse.ProfileDto> getProfiles() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getProfiles());
    }

    @GetMapping("/signal-quality-rules/history")
    @Operation(summary = "Получить последние проверки качества сигналов")
    public Flux<SignalQualityHistoryResponse> getHistory(@RequestParam(defaultValue = "50") int limit) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(queryService.getHistory(limit));
    }

    @GetMapping("/signal-quality-rules/{ruleId}")
    @Operation(summary = "Получить правило качества сигналов")
    public Mono<SignalQualityRuleResponse> getRule(@PathVariable UUID ruleId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(queryService.getRule(ruleId));
    }

    @PutMapping("/signal-quality-rules/{ruleId}")
    @Operation(summary = "Обновить правило качества сигналов")
    public Mono<SignalQualityRuleResponse> updateRule(
            @PathVariable UUID ruleId,
            @RequestBody SignalQualityRuleUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(commandService.updateRule(ruleId, request));
    }

    @PatchMapping("/signal-quality-rules/{ruleId}/enabled")
    @Operation(summary = "Включить или отключить правило качества сигналов")
    public Mono<SignalQualityRuleResponse> updateEnabled(
            @PathVariable UUID ruleId,
            @RequestBody SignalQualityRuleEnabledRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(commandService.updateEnabled(ruleId, request));
    }

    @PostMapping("/runs/{runId}/signal-quality-check")
    @Operation(summary = "Запустить проверку качества сигналов")
    public Mono<SignalQualityCheckResponse> runCheck(
            @PathVariable UUID runId,
            @RequestBody(required = false) SignalQualityCheckRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(checkService.runCheck(runId, request));
    }

    @GetMapping("/signal-quality-checks/{checkId}")
    @Operation(summary = "Получить результат проверки качества сигналов")
    public Mono<SignalQualityCheckResponse> getCheck(@PathVariable UUID checkId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(checkService.getCheck(checkId));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException exception) {
        return Map.of(
                "error", "signal_quality_request_invalid",
                "message", exception.getMessage()
        );
    }
}
