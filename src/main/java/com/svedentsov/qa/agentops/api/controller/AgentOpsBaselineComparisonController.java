package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsBaselineComparisonResponse.PromotionResultDto;
import com.svedentsov.qa.agentops.application.service.AgentOpsBaselineComparisonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/runs/{candidateRunId}/baseline-comparison")
@RequiredArgsConstructor
@Tag(name = "Сравнение с эталоном AgentOps", description = "Сравнение запуска-кандидата с эталоном для тестирования ИИ-агентов")
public class AgentOpsBaselineComparisonController {

    private final AgentOpsBaselineComparisonService comparisonService;

    @GetMapping
    @Operation(summary = "Получить расширенное сравнение запуска-кандидата с эталоном")
    public Mono<ResponseEntity<AgentOpsBaselineComparisonResponse>> getComparison(
            @PathVariable UUID candidateRunId,
            @RequestParam(required = false) UUID leftRunId,
            @RequestParam(required = false) UUID baselineRunId,
            @RequestParam(required = false) UUID scenarioId,
            @RequestParam(required = false) UUID packageId
    ) {
        UUID resolvedBaselineRunId = baselineRunId != null ? baselineRunId : leftRunId;
        return comparisonService.getComparison(candidateRunId, resolvedBaselineRunId, scenarioId, packageId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/promote")
    @Operation(summary = "Сделать запуск-кандидат новым эталоном")
    public Mono<ResponseEntity<PromotionResultDto>> promoteCandidate(
            @PathVariable UUID candidateRunId,
            @CurrentUser String userId
    ) {
        return comparisonService.promoteCandidate(candidateRunId, userId)
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalStateException.class, error -> Mono.just(ResponseEntity.badRequest().build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
