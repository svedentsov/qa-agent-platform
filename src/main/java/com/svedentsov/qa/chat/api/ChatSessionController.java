package com.svedentsov.qa.chat.api;

import com.svedentsov.qa.chat.api.dto.ChatMessageDto;
import com.svedentsov.qa.chat.api.dto.ChatSessionDto;
import com.svedentsov.qa.chat.domain.ChatSessionService;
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
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/chats")
@RequiredArgsConstructor
@Tag(name = "Chat Session Controller", description = "API для управления сессиями чата")
public class ChatSessionController {

    private final ChatSessionService chatSessionService;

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
    public Mono<ResponseEntity<ChatSessionDto.ActiveBranchResponse>> setActiveBranch(
            @PathVariable UUID sessionId,
            @Valid @RequestBody ChatSessionDto.UpdateActiveBranchRequest request
    ) {
        return chatSessionService.setActiveBranch(
                        sessionId,
                        request.parentMessageId(),
                        request.activeChildId()
                )
                .map(activeBranchId -> ResponseEntity.ok(
                        new ChatSessionDto.ActiveBranchResponse(activeBranchId)
                ));
    }

    @GetMapping("/{sessionId}/branches")
    public Flux<ChatSessionDto.BranchOption> getBranches(@PathVariable UUID sessionId) {
        return chatSessionService.getBranchOptions(sessionId);
    }

    @PutMapping("/{sessionId}/pin")
    public Mono<ResponseEntity<Void>> setChatPinned(@PathVariable UUID sessionId, @Valid @RequestBody ChatSessionDto.PinRequest request) {
        return chatSessionService.setChatPinned(sessionId, request.pinned()).thenReturn(ResponseEntity.ok().build());
    }

    @DeleteMapping("/{sessionId}")
    public Mono<ResponseEntity<Void>> deleteChat(@PathVariable UUID sessionId) {
        return chatSessionService.deleteChat(sessionId).thenReturn(ResponseEntity.noContent().build());
    }

    @PutMapping("/reorder")
    @Operation(summary = "Обновить порядок чатов")
    public Mono<ResponseEntity<Void>> reorderChats(@RequestBody List<UUID> sessionIds) {
        return chatSessionService.reorderChats(sessionIds)
                .thenReturn(ResponseEntity.noContent().<Void>build());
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
