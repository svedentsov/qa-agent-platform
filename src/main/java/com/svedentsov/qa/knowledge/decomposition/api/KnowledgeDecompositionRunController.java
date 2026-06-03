package com.svedentsov.qa.knowledge.decomposition.api;

import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.dto.StartKnowledgeDecompositionRunRequest;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Knowledge Decomposition", description = "Manual decomposition runs for uploaded knowledge files")
public class KnowledgeDecompositionRunController {

    private final KnowledgeDecompositionRunService service;

    @PostMapping("/files/{fileId}/decomposition-runs")
    @Operation(summary = "Start manual decomposition for an uploaded knowledge file")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> startRun(
            @PathVariable UUID fileId,
            @RequestBody(required = false) StartKnowledgeDecompositionRunRequest request) {

        return service.startRun(fileId, request)
                .map(run -> ResponseEntity.accepted().body(run));
    }

    @PostMapping("/knowledge-base/{pageId}/decomposition-runs")
    @Operation(summary = "Start manual decomposition for an existing knowledge page")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> startPageRun(
            @PathVariable UUID pageId,
            @RequestBody(required = false) StartKnowledgeDecompositionRunRequest request) {

        return service.startPageRun(pageId, request)
                .map(run -> ResponseEntity.accepted().body(run));
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}")
    @Operation(summary = "Get a knowledge decomposition run by id")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getRun(@PathVariable UUID runId) {
        return service.getRun(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/files/{fileId}/decomposition-runs/latest")
    @Operation(summary = "Get the latest decomposition run for a file")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getLatestRun(
            @PathVariable UUID fileId) {

        return service.getLatestRun(fileId).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge-base/{pageId}/decomposition-runs/latest")
    @Operation(summary = "Get the latest decomposition run for a knowledge page")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getLatestPageRun(
            @PathVariable UUID pageId) {

        return service.getLatestPageRun(pageId).map(ResponseEntity::ok);
    }
}
