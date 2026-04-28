package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RawSignalRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/raw-signals")
@RequiredArgsConstructor
@Tag(name = "AgentOps Raw Signal Registry", description = "Raw signals used by AgentOps metrics")
public class RawSignalRegistryController {

    private final RawSignalRegistryService rawSignalRegistryService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Search raw signals")
    public Mono<RawSignalRegistryResponse> searchSignals(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) UUID sourceId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String qualityStatus,
            @RequestParam(required = false) Boolean required,
            @RequestParam(required = false) Boolean usedInMetrics,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "code") String sort
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(rawSignalRegistryService.searchSignals(
                        query,
                        sourceId,
                        category,
                        domain,
                        qualityStatus,
                        required,
                        usedInMetrics,
                        offset,
                        limit,
                        sort
                ));
    }

    @GetMapping("/filters")
    @Operation(summary = "Get raw signal registry filters")
    public Mono<RawSignalRegistryResponse.RawSignalFiltersResponse> getFilters() {
        return permissionService.require("AGENTOPS_VIEW")
                .then(rawSignalRegistryService.getFilters());
    }

    @GetMapping("/{signalId}")
    @Operation(summary = "Get raw signal details")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> getSignalDetail(
            @Parameter(description = "Raw signal id")
            @PathVariable UUID signalId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(rawSignalRegistryService.getSignalDetail(signalId));
    }
}
