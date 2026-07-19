package com.svedentsov.qa.chat.api;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@Tag(name = "Chat Controller", description = "API для простого чата (без RAG)")
public class ChatController {

    private final AssistantTurnPort assistantTurnPort;

    @PostMapping
    @Operation(summary = "Отправить сообщение в чат (асинхронный запуск)")
    public Mono<ResponseEntity<TaskSubmissionResponse>> chat(@Valid @RequestBody ChatRequest request) {
        return Mono.from(JdkFlowAdapter.flowPublisherToFlux(
                        assistantTurnPort.submit(request.toAssistantTurnRequest())))
                .map(submission -> new TaskSubmissionResponse(submission.taskId()))
                .map(response -> new ResponseEntity<>(response, HttpStatus.ACCEPTED));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Отправить сообщение в чат (потоковый ответ)")
    public Flux<AssistantStreamEvent> chatStream(@Valid @RequestBody ChatRequest request) {
        return JdkFlowAdapter.flowPublisherToFlux(
                assistantTurnPort.stream(request.toAssistantTurnRequest()));
    }
}
