package com.svedentsov.qa.orchestration.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import com.svedentsov.qa.orchestration.stream.AssistantEventStreamService;
import com.svedentsov.qa.orchestration.stream.AssistantStreamCursor;
import com.svedentsov.qa.orchestration.stream.AssistantStreamFaultInjector;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

/**
 * Описывает вложенный компонент Universal Controller, используемый в контуре HTTP API agent runtime.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/orchestrator")
@RequiredArgsConstructor
@Tag(name = "Универсальный ИИ-оркестратор", description = "Единый интерфейс для поиска по базе знаний, чата и агентов")
public class UniversalController {

    private static final Duration ASSISTANT_SSE_HEARTBEAT_INTERVAL = Duration.ofMillis(150);

    private final AssistantTurnPort assistantTurnPort;
    private final ObjectMapper objectMapper;
    private final AssistantEventStreamService assistantEventStreamService;
    private final SecurityContextAccessor securityContextAccessor;
    private final AssistantStreamFaultInjector assistantStreamFaultInjector;
    private final ProjectAccessPolicy projectAccessPolicy;

    @PostMapping("/ask")
    @Operation(summary = "Универсальный асинхронный запрос (Запрос-Ответ)")
    @ApiResponse(responseCode = "202", description = "Задача принята")
    public Mono<ResponseEntity<TaskSubmissionResponse>> ask(@Valid @RequestBody UniversalRequest request) {
        AssistantTurnRequest turn = UniversalAssistantContractMapper.toAssistantTurnRequest(request);
        return authorizeRagProject(request)
                .then(Mono.from(JdkFlowAdapter.flowPublisherToFlux(assistantTurnPort.submit(turn))))
                .map(response -> new ResponseEntity<>(
                        new TaskSubmissionResponse(response.taskId()), HttpStatus.ACCEPTED));
    }

    @PostMapping(value = "/ask-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Универсальный потоковый запрос через поток событий")
    public Mono<ResponseEntity<?>> askStream(
             @Valid @RequestBody UniversalRequest request,
             @RequestHeader(value = "X-Assistant-Event-Version", required = false) String eventVersion,
             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId
     ) {
        if (!hasText(eventVersion) || "1".equals(eventVersion.trim())) {
            return askStreamV2(request, lastEventId);
        }
        if (!"legacy".equalsIgnoreCase(eventVersion.trim())) {
            return Mono.error(new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported assistant event stream version"
            ));
        }
        return authorizeRagProject(request)
                .thenReturn(ResponseEntity
                        .ok()
                        .contentType(MediaType.TEXT_EVENT_STREAM)
                        .body(askStreamEvents(request)));
    }

    @PostMapping(value = "/ask-stream-v2", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Versioned durable assistant event stream with Last-Event-ID replay")
    public Mono<ResponseEntity<?>> askStreamV2(
            @Valid @RequestBody UniversalRequest request,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId
    ) {
        Mono<AssistantStreamCursor> cursor = authorizeRagProject(request)
                .then(securityContextAccessor.getCurrentTrustedIdentity())
                .switchIfEmpty(Mono.error(new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Trusted identity is required"
                )))
                .flatMap(identity -> hasText(lastEventId)
                        ? assistantEventStreamService.resume(
                                parseEventId(lastEventId),
                                request.sessionId(),
                                request.clientTurnId(),
                                identity
                        )
                        : assistantEventStreamService.start(
                                UniversalAssistantContractMapper.toAssistantTurnRequest(request), identity))
                .cache();
        return cursor.map(resolved -> {
            Flux<ServerSentEvent<String>> journalEvents = assistantEventStreamService.events(resolved)
                    .map(event -> ServerSentEvent.<String>builder(event.envelopeJson())
                            .id(event.eventId().toString())
                            .event("assistant.v1." + event.eventType())
                            .build());
            Flux<ServerSentEvent<String>> body = journalEvents.publish(shared -> Flux.merge(
                    shared,
                    Flux.interval(ASSISTANT_SSE_HEARTBEAT_INTERVAL)
                            .map(ignored -> ServerSentEvent.<String>builder()
                                    .comment("assistant-stream-keepalive")
                                    .build())
                            .takeUntilOther(shared.ignoreElements())
            ));
            body = assistantStreamFaultInjector.beforeFirstEvent(body);
            return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).body(body);
        });
    }

    private Flux<ServerSentEvent<String>> askStreamEvents(UniversalRequest request) {
        AssistantTurnRequest turn = UniversalAssistantContractMapper.toAssistantTurnRequest(request);
        return JdkFlowAdapter.flowPublisherToFlux(assistantTurnPort.stream(turn))
                .map(this::toServerSentEvent);
    }

    private ServerSentEvent<String> toServerSentEvent(AssistantStreamEvent response) {
        try {
            return ServerSentEvent.<String>builder(
                    objectMapper.writerFor(AssistantStreamEvent.class).writeValueAsString(response)).build();
        } catch (JsonProcessingException error) {
            log.warn("Не удалось сериализовать SSE-событие: {}",
                AgentRuntimeLogSanitizer.errorSummary(error));
            return ServerSentEvent.<String>builder("{\"type\":\"error\",\"message\":\"Ошибка сериализации события потока.\"}").build();
        }
    }

    private UUID parseEventId(String value) {
        try {
            return UUID.fromString(value.trim());
        } catch (Exception error) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Last-Event-ID is invalid");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Mono<Void> authorizeRagProject(UniversalRequest request) {
        if (request == null || !isRagRequest(request)) {
            return Mono.empty();
        }
        return projectAccessPolicy.requireProjectAccess(
                        request.ragProjectId(), "UNIVERSAL_RAG_QUERY")
                .then();
    }

    private boolean isRagRequest(UniversalRequest request) {
        return request.ragOptions() != null
                || (request.fileIds() != null && !request.fileIds().isEmpty())
                || (request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty());
    }

}
