package com.svedentsov.qa.rag.api;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/rag")
@RequiredArgsConstructor
@Tag(name = "RAG Controller", description = "Основной API для выполнения RAG-запросов")
public class RagController {

    private final AssistantTurnPort assistantTurnPort;
    private final SemanticCacheService semanticCacheService;
    private final PermissionDecisionService permissionDecisionService;

    @PostMapping("/query")
    @Operation(summary = "Задать вопрос к базе знаний (асинхронный запуск)")
    public Mono<ResponseEntity<TaskSubmissionResponse>> query(@Valid @RequestBody RagQueryRequest request) {
        return Mono.from(JdkFlowAdapter.flowPublisherToFlux(
                        assistantTurnPort.submit(request.toAssistantTurnRequest())))
                .map(submission -> new TaskSubmissionResponse(submission.taskId()))
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    @PostMapping(value = "/query/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Задать вопрос к базе знаний (потоковый ответ)")
    public Flux<AssistantStreamEvent> queryStream(@Valid @RequestBody RagQueryRequest request) {
        return JdkFlowAdapter.flowPublisherToFlux(
                assistantTurnPort.stream(request.toAssistantTurnRequest()));
    }

    @DeleteMapping("/cache")
    @Operation(summary = "Очистить семантический кэш RAG")
    public Mono<ResponseEntity<Void>> clearCache() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(Mono.defer(semanticCacheService::clearAll))
                .thenReturn(ResponseEntity.noContent().build());
    }
}
