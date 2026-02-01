package com.example.ragollama.chat.api;

import com.example.ragollama.chat.api.dto.UpdateMessageRequest;
import com.example.ragollama.chat.domain.ChatMessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/messages")
@RequiredArgsConstructor
@Tag(name = "Chat Message Controller", description = "API для управления отдельными сообщениями чата")
public class ChatMessageController {

    private final ChatMessageService chatMessageService;

    @PutMapping("/{messageId}")
    @Operation(summary = "Обновить сообщение пользователя")
    public Mono<ResponseEntity<Void>> updateMessage(
            @PathVariable UUID messageId,
            @Valid @RequestBody UpdateMessageRequest request) {
        return chatMessageService.updateMessage(messageId, request.newContent())
                .thenReturn(ResponseEntity.ok().build());
    }

    @DeleteMapping("/{messageId}")
    @Operation(summary = "Удалить сообщение пользователя")
    public Mono<ResponseEntity<Void>> deleteMessage(@PathVariable UUID messageId) {
        return chatMessageService.deleteMessage(messageId)
                .thenReturn(ResponseEntity.noContent().build());
    }
}
