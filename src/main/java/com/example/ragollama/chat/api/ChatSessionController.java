package com.example.ragollama.chat.api;

import com.example.ragollama.chat.api.dto.ChatMessageDto;
import com.example.ragollama.chat.api.dto.ChatSessionDto;
import com.example.ragollama.chat.domain.ChatSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Контроллер для управления жизненным циклом сессий чата.
 */
@RestController
@RequestMapping("/api/v1/chats")
@RequiredArgsConstructor
@Tag(name = "Chat Session Controller", description = "API для управления сессиями чата")
public class ChatSessionController {

    private final ChatSessionService chatSessionService;

    /**
     * Получает список сессий чата для текущего пользователя с возможностью полнотекстового поиска.
     *
     * @param query Опциональный поисковый запрос для фильтрации чатов по имени и содержимому.
     * @return {@link Flux} с DTO сессий чата.
     */
    @GetMapping
    public Flux<ChatSessionDto> getUserChats(@RequestParam(required = false) String query) {
        return chatSessionService.searchChatsForCurrentUser(query).map(ChatSessionDto::fromEntity);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<ChatSessionDto> createNewChat() {
        return chatSessionService.createNewChat().map(ChatSessionDto::fromEntity);
    }

    @PutMapping("/{sessionId}")
    public Mono<ResponseEntity<Void>> updateChatName(@PathVariable UUID sessionId, @Valid @RequestBody ChatSessionDto.UpdateRequest request) {
        return chatSessionService.updateChatName(sessionId, request.newName()).thenReturn(ResponseEntity.ok().build());
    }

    @PutMapping("/{sessionId}/active-branch")
    public Mono<ResponseEntity<Void>> setActiveBranch(@PathVariable UUID sessionId, @Valid @RequestBody ChatSessionDto.UpdateActiveBranchRequest request) {
        return chatSessionService.setActiveBranch(sessionId, request.parentMessageId(), request.activeChildId()).thenReturn(ResponseEntity.ok().build());
    }

    @DeleteMapping("/{sessionId}")
    public Mono<ResponseEntity<Void>> deleteChat(@PathVariable UUID sessionId) {
        return chatSessionService.deleteChat(sessionId).thenReturn(ResponseEntity.noContent().build());
    }

    @GetMapping("/{sessionId}/messages")
    @Operation(summary = "Получить историю сообщений для сессии (с пагинацией)")
    public Flux<ChatMessageDto> getChatMessages(
            @PathVariable UUID sessionId,
            @Parameter(description = "Загрузить сообщения старше этой даты (курсор)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime before,
            @Parameter(description = "Количество сообщений")
            @RequestParam(defaultValue = "50") int limit
    ) {
        return chatSessionService.getMessagesForSessionPaged(sessionId, before, limit);
    }
}
