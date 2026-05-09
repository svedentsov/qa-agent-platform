package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsRecommendationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/recommendations")
@RequiredArgsConstructor
@Tag(name = "Рекомендации AgentOps", description = "Рекомендации AgentOps")
public class AgentOpsRecommendationController {

    private final AgentOpsRecommendationService recommendationService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить рекомендации AgentOps")
    public Flux<RecommendationResponse> getRecommendations(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(defaultValue = "open") String status,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(recommendationService.getRecommendations(projectId, agentName, status, limit));
    }

    @PostMapping
    @Operation(summary = "Создать рекомендацию AgentOps")
    public Mono<ResponseEntity<RecommendationResponse>> createRecommendation(@RequestBody RecommendationRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(recommendationService.createRecommendation(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/{recommendationId}/status")
    @Operation(summary = "Обновить статус жизненного цикла рекомендации AgentOps")
    public Mono<ResponseEntity<RecommendationResponse>> updateStatus(
            @PathVariable UUID recommendationId,
            @RequestBody RecommendationStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(recommendationService.updateStatus(recommendationId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
