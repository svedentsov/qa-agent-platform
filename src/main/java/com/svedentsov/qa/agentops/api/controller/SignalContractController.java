package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalContractUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractValidationRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractVersionUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalContractResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalContractRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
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
@RequestMapping("/api/v1/agentops/signal-contracts")
@RequiredArgsConstructor
@Tag(name = "Контракты сигналов AgentOps", description = "Версионированные схемы событий, валидация и анализ влияния для сигналов AgentOps")
public class SignalContractController {

    private final SignalContractRegistryService signalContractRegistryService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Найти контракты сигналов")
    public Mono<SignalContractResponse> searchContracts(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) UUID sourceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String validationStatus,
            @RequestParam(required = false) Boolean showDeprecated,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "code") String sort
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalContractRegistryService.searchContracts(
                        query,
                        sourceId,
                        status,
                        validationStatus,
                        showDeprecated,
                        offset,
                        limit,
                        sort
                ));
    }

    @PostMapping
    @Operation(summary = "Создать контракт сигнала")
    public Mono<SignalContractResponse.SignalContractDetailResponse> createContract(@RequestBody SignalContractUpsertRequest request) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalContractRegistryService.createContract(request));
    }

    @GetMapping("/{contractId}")
    @Operation(summary = "Получить детали контракта сигнала")
    public Mono<SignalContractResponse.SignalContractDetailResponse> getContract(@PathVariable UUID contractId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalContractRegistryService.getDetail(contractId));
    }

    @PostMapping("/{contractId}/versions")
    @Operation(summary = "Создать версию контракта сигнала")
    public Mono<SignalContractResponse.SignalContractDetailResponse> createVersion(
            @PathVariable UUID contractId,
            @RequestBody SignalContractVersionUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalContractRegistryService.createVersion(contractId, request));
    }

    @GetMapping("/{contractId}/versions/compare")
    @Operation(summary = "Сравнить две версии контракта сигнала")
    public Mono<SignalContractResponse.SignalContractCompareResponse> compareVersions(
            @PathVariable UUID contractId,
            @RequestParam(required = false) UUID fromVersionId,
            @RequestParam(required = false) UUID toVersionId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalContractRegistryService.compare(contractId, fromVersionId, toVersionId));
    }

    @PutMapping("/versions/{versionId}")
    @Operation(summary = "Обновить версию контракта сигнала")
    public Mono<SignalContractResponse.SignalContractDetailResponse> updateVersion(
            @PathVariable UUID versionId,
            @RequestBody SignalContractVersionUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalContractRegistryService.updateVersion(versionId, request));
    }

    @PostMapping("/versions/{versionId}/publish")
    @Operation(summary = "Опубликовать версию контракта сигнала")
    public Mono<SignalContractResponse.SignalContractDetailResponse> publishVersion(
            @PathVariable UUID versionId,
            @RequestParam(required = false) String requestedBy
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalContractRegistryService.publishVersion(versionId, requestedBy));
    }

    @PostMapping("/versions/{versionId}/validate")
    @Operation(summary = "Проверить данные события по версии контракта сигнала")
    public Mono<SignalContractResponse.SignalContractValidationRunDto> validatePayload(
            @PathVariable UUID versionId,
            @RequestBody(required = false) SignalContractValidationRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalContractRegistryService.validate(versionId, request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException exception) {
        return Map.of(
                "error", "signal_contract_request_invalid",
                "message", exception.getMessage()
        );
    }
}
