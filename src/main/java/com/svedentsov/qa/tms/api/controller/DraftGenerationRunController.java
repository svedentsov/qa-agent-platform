package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationCompareRequest;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationCompareResponse;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationProgressEvent;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationRunRequest;
import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationRunResponse;
import com.svedentsov.qa.tms.application.service.DraftGenerationProgressService;
import com.svedentsov.qa.tms.application.service.DraftGenerationRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/tms/draft-generation-runs")
@RequiredArgsConstructor
@Tag(name = "Прогоны генерации черновиков", description = "API стенда для генерации черновиков тест-кейсов по требованиям")
public class DraftGenerationRunController {

    private final DraftGenerationRunService runService;
    private final DraftGenerationProgressService progressService;

    @PostMapping
    @Operation(summary = "Создать и запустить прогон генерации черновиков")
    public Mono<ResponseEntity<DraftGenerationRunResponse>> createRun(
            @RequestBody DraftGenerationRunRequest request,
            @CurrentUser String userId
    ) {
        return runService.createRun(request, userId)
                .flatMap(response -> runService.executeRunAsync(response.runId()).thenReturn(response))
                .map(response -> ResponseEntity.accepted().body(response));
    }

    @GetMapping("/{runId}")
    @Operation(summary = "Получить прогон генерации черновиков")
    public Mono<ResponseEntity<DraftGenerationRunResponse>> getRun(@PathVariable UUID runId) {
        return runService.getRun(runId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping
    @Operation(summary = "Получить историю прогонов генерации черновиков")
    public Flux<DraftGenerationRunResponse> getHistory(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false, defaultValue = "10") Integer limit
    ) {
        return runService.getHistory(projectId, agentName, limit);
    }

    @PostMapping("/{runId}/retry")
    @Operation(summary = "Повторить прогон генерации черновиков")
    public Mono<ResponseEntity<DraftGenerationRunResponse>> retryRun(
            @PathVariable UUID runId,
            @CurrentUser String userId
    ) {
        return runService.retryRun(runId, userId)
                .flatMap(response -> runService.executeRunAsync(response.runId()).thenReturn(response))
                .map(response -> ResponseEntity.accepted().body(response))
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/compare")
    @Operation(summary = "Сравнить два прогона генерации черновиков")
    public Mono<DraftGenerationCompareResponse> compareRuns(@RequestBody DraftGenerationCompareRequest request) {
        return runService.compare(request.leftRunId(), request.rightRunId());
    }

    @GetMapping(value = "/{runId}/events", produces = "text/event-stream")
    @Operation(summary = "Передавать прогресс генерации черновиков")
    public Flux<ServerSentEvent<DraftGenerationProgressEvent>> streamRunEvents(@PathVariable UUID runId) {
        log.debug("SSE-подписка на генерацию черновиков: runId={}", runId);

        ServerSentEvent<DraftGenerationProgressEvent> connected = ServerSentEvent.<DraftGenerationProgressEvent>builder()
                .event("connected")
                .comment("SSE-соединение установлено")
                .data(new DraftGenerationProgressEvent(
                        runId,
                        null,
                        "CONNECTED",
                        "CONNECTED",
                        0,
                        "SSE-соединение установлено",
                        OffsetDateTime.now()
                ))
                .build();

        Flux<ServerSentEvent<DraftGenerationProgressEvent>> heartbeat = Flux.interval(Duration.ofSeconds(15))
                .map(sequence -> ServerSentEvent.<DraftGenerationProgressEvent>builder()
                        .event("heartbeat")
                        .comment("служебный сигнал " + sequence)
                        .build());

        Flux<ServerSentEvent<DraftGenerationProgressEvent>> events = progressService.subscribeToRun(runId)
                .map(event -> ServerSentEvent.<DraftGenerationProgressEvent>builder()
                        .event(event.status())
                        .id(event.runId() + "-" + event.timestamp().toInstant().toEpochMilli())
                        .data(event)
                        .build());

        return Flux.concat(Flux.just(connected), events.mergeWith(heartbeat))
                .doOnCancel(() -> log.debug("Подписка на поток событий генерации черновиков закрыта: runId={}", runId))
                .doOnError(error -> log.error("Ошибка потока событий генерации черновиков для {}: {}", runId, error.getMessage()));
    }
}
