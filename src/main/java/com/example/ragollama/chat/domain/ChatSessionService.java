package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.api.dto.ChatMessageDto;
import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.monitoring.domain.RagAuditLogRepository;
import com.example.ragollama.monitoring.model.RagAuditLog;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.exception.AccessDeniedException;
import com.example.ragollama.shared.exception.ResourceNotFoundException;
import com.example.ragollama.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class ChatSessionService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final RagAuditLogRepository ragAuditLogRepository;
    private final AppProperties appProperties;
    private final TaskLifecycleService taskLifecycleService;

    @Transactional(readOnly = true)
    public Flux<ChatSession> searchChatsForCurrentUser(String searchTerm) {
        String username = getCurrentUsername();
        Flux<ChatSession> sessionsFlux;

        if (searchTerm != null && !searchTerm.isBlank()) {
            String tsQuery = Arrays.stream(searchTerm.trim().split("\\s+"))
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.joining(" & "));
            log.debug("Выполнение FTS поиска по чатам для пользователя '{}' с запросом: '{}'", username, tsQuery);
            sessionsFlux = chatSessionRepository.searchSessions(username, tsQuery);
        } else {
            sessionsFlux = chatSessionRepository.findByUserNameOrderByUpdatedAtDesc(username);
        }
        return sessionsFlux.flatMap(session ->
                chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(session.getSessionId())
                        .doOnNext(session::setLastMessage)
                        .thenReturn(session)
                        .defaultIfEmpty(session)
        );
    }

    public Mono<ChatSession> createNewChat() {
        String username = getCurrentUsername();
        return chatSessionRepository.findByUserNameOrderByUpdatedAtDesc(username)
                .map(ChatSession::getChatName)
                .collect(Collectors.toSet())
                .flatMap(existingNames -> {
                    int index = 1;
                    while (existingNames.contains("Новый чат " + index)) {
                        index++;
                    }
                    String newName = "Новый чат " + index;
                    ChatSession newSession = ChatSession.builder()
                            .userName(username)
                            .chatName(newName)
                            .build();
                    return chatSessionRepository.save(newSession);
                });
    }

    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        if (sessionId == null) {
            return createNewChat();
        }
        return findAndVerifyOwnership(sessionId);
    }

    public Mono<Void> updateChatName(UUID sessionId, String newName) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.setChatName(newName);
                    return chatSessionRepository.save(session);
                })
                .then();
    }

    public Mono<Void> setActiveBranch(UUID sessionId, UUID parentMessageId, UUID activeChildId) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.getActiveBranches().put(parentMessageId.toString(), activeChildId.toString());
                    return chatSessionRepository.save(session);
                })
                .doOnSuccess(s -> log.debug("В сессии {} для родителя {} выбрана активная ветка {}", sessionId, parentMessageId, activeChildId))
                .then();
    }

    public Mono<Void> deleteChat(UUID sessionId) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session ->
                        taskLifecycleService.getActiveTaskForSession(sessionId)
                                .doOnNext(task -> {
                                    log.warn("Чат {} удаляется, отменяем связанную задачу {}.", sessionId, task.getId());
                                    taskLifecycleService.cancel(task.getId()).subscribe();
                                })
                                .then(chatSessionRepository.delete(session))
                                .doOnSuccess(v -> log.info("Чат {} и все связанные с ним сообщения были успешно удалены базой данных.", sessionId))
                );
    }

    @Transactional(readOnly = true)
    public Flux<ChatMessageDto> getMessagesForSessionPaged(UUID sessionId, OffsetDateTime before, int limit) {
        int effectiveLimit = Math.min(Math.max(1, limit), 100);
        return findAndVerifyOwnership(sessionId)
                .thenMany(Flux.defer(() -> {
                    if (before == null) {
                        return chatMessageRepository.findLatestBySessionId(sessionId, effectiveLimit);
                    } else {
                        return chatMessageRepository.findBySessionIdAndCreatedAtBefore(sessionId, before, effectiveLimit);
                    }
                }))
                .sort(Comparator.comparing(ChatMessage::getCreatedAt))
                .collectList()
                .flatMapMany(this::enrichMessagesWithAuditLogs);
    }

    private Flux<ChatMessageDto> enrichMessagesWithAuditLogs(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return Flux.empty();
        }

        List<UUID> taskIdsToFetch = messages.stream()
                .filter(msg -> msg.getRole() == MessageRole.ASSISTANT && msg.getTaskId() != null)
                .map(ChatMessage::getTaskId)
                .distinct()
                .toList();
        if (taskIdsToFetch.isEmpty()) {
            return Flux.fromIterable(messages).map(ChatMessageDto::fromEntity);
        }
        return ragAuditLogRepository.findByTaskIdIn(taskIdsToFetch)
                .collectMap(RagAuditLog::getTaskId, Function.identity())
                .flatMapMany(auditLogsMap -> Flux.fromIterable(messages)
                        .map(message -> {
                            if (message.getTaskId() != null && auditLogsMap.containsKey(message.getTaskId())) {
                                return ChatMessageDto.fromEntityWithAudit(message, auditLogsMap.get(message.getTaskId()));
                            }
                            return ChatMessageDto.fromEntity(message);
                        })
                );
    }

    public Mono<ChatSession> findAndVerifyOwnership(UUID sessionId) {
        return chatSessionRepository.findById(sessionId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Чат с ID " + sessionId + " не найден.")))
                .handle((session, sink) -> {
                    if (!session.getUserName().equals(getCurrentUsername())) {
                        sink.error(new AccessDeniedException("У вас нет доступа к этому чату."));
                    } else {
                        sink.next(session);
                    }
                });
    }

    private String getCurrentUsername() {
        return "default-user";
    }
}
