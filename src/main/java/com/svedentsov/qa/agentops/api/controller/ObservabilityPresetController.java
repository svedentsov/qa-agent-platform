package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ObservabilityDashboardPresetRequest;
import com.svedentsov.qa.agentops.api.dto.response.ObservabilityDashboardPresetResponse;
import com.svedentsov.qa.agentops.application.service.ObservabilityPresetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/observability/presets")
@RequiredArgsConstructor
@Tag(name = "AgentOps Observability Presets", description = "Dashboard presets for filters and widget layout")
public class ObservabilityPresetController {

    private final ObservabilityPresetService presetService;

    @GetMapping
    @Operation(summary = "List user presets")
    public Flux<ObservabilityDashboardPresetResponse> getPresets(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName
    ) {
        return presetService.getUserPresets(userName);
    }

    @PostMapping
    @Operation(summary = "Create a new preset")
    public Mono<ResponseEntity<ObservabilityDashboardPresetResponse>> createPreset(
            @Valid @RequestBody ObservabilityDashboardPresetRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName
    ) {
        return presetService.createPreset(userName, request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PutMapping("/{presetId}")
    @Operation(summary = "Update existing preset")
    public Mono<ResponseEntity<ObservabilityDashboardPresetResponse>> updatePreset(
            @PathVariable UUID presetId,
            @Valid @RequestBody ObservabilityDashboardPresetRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName
    ) {
        return presetService.updatePreset(presetId, userName, request)
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(ResponseEntity.notFound().build()));
    }

    @DeleteMapping("/{presetId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete preset")
    public Mono<Void> deletePreset(
            @PathVariable UUID presetId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName
    ) {
        return presetService.deletePreset(presetId, userName);
    }
}
