package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalDomainUsageMatrixService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "Матрица использования сигналов по доменам AgentOps", description = "Матрица использования сигналов по доменам")
public class SignalDomainUsageMatrixController {

    private final SignalDomainUsageMatrixService matrixService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/signal-domain-usage-matrix")
    @Operation(summary = "Получить матрицу использования сигналов по доменам")
    public Mono<SignalDomainUsageMatrixResponse> getMatrix(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String signalType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String domain,
            @RequestParam(defaultValue = "false") boolean differencesOnly
    ) {
        SignalDomainUsageMatrixQuery request = SignalDomainUsageMatrixQuery.builder()
                .query(query)
                .signalType(signalType)
                .status(status)
                .source(source)
                .domain(domain)
                .differencesOnly(differencesOnly)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .then(matrixService.getMatrix(request));
    }

    @PutMapping("/signal-domain-usage-matrix/cells")
    @Operation(summary = "Обновить ячейку использования сигнала в домене")
    public Mono<SignalDomainUsageMatrixResponse.CellDto> updateCell(@RequestBody SignalDomainUsageUpdateRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .onErrorResume(AccessDeniedException.class, ignored -> permissionService.require("AGENTOPS_MANAGE"))
                .then(matrixService.updateCell(request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException exception) {
        return Map.of(
                "error", "signal_domain_usage_request_invalid",
                "message", exception.getMessage()
        );
    }
}
