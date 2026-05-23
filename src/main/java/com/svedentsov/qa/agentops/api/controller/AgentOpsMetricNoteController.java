package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.MetricNoteRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricNoteStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.MetricNoteResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsMetricNoteService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/metric-notes")
@RequiredArgsConstructor
@Tag(name = "Заметки по метрикам AgentOps", description = "Операторские заметки и решения по метрикам AgentOps")
public class AgentOpsMetricNoteController {

    private final AgentOpsMetricNoteService noteService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить заметки по метрике")
    public Flux<MetricNoteResponse> listNotes(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String metricCode,
            @RequestParam(required = false) UUID runId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(noteService.listNotes(projectId, metricCode, runId, status, limit));
    }

    @PostMapping
    @Operation(summary = "Создать заметку по метрике")
    public Mono<ResponseEntity<MetricNoteResponse>> createNote(@RequestBody MetricNoteRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(noteService.createNote(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/{noteId}/status")
    @Operation(summary = "Обновить статус заметки по метрике")
    public Mono<ResponseEntity<MetricNoteResponse>> updateStatus(
            @PathVariable UUID noteId,
            @RequestBody MetricNoteStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(noteService.updateStatus(noteId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
