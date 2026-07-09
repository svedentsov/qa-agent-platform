package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.api.dto.ChatMessageDto;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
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
    private final SecurityContextAccessor securityContextAccessor;

    @Transactional(readOnly = true)
    public Flux<ChatSession> searchChatsForCurrentUser(String searchTerm) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(username -> {
                    Flux<ChatSession> sessionsFlux;

        if (searchTerm != null && !searchTerm.isBlank()) {
            String tsQuery = java.util.Arrays.stream(searchTerm.trim().split("\\s+"))
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.joining(" & "));
            sessionsFlux = chatSessionRepository.searchSessions(username, tsQuery);
        } else {
            sessionsFlux = chatSessionRepository.findByUserNameOrderByActivityDesc(username);
        }
        return sessionsFlux.collectList()
                .flatMapMany(sessions -> Flux.fromIterable(sessions)
                        .concatMap(session ->
                                chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(session.getSessionId())
                                        .doOnNext(session::setLastMessage)
                                        .thenReturn(session)
                        ));
        });
    }

    public Mono<ChatSession> createNewChat() {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    return chatSessionRepository.findByUserNameOrderByActivityDesc(username)
                .map(ChatSession::getChatName)
                .collect(Collectors.toSet())
                .flatMap(existingNames ->
                        chatSessionRepository.findMaxSortOrder(username)
                                .defaultIfEmpty(-1)
                                .flatMap(maxSortOrder -> {
                                    int index = 1;
                                    while (existingNames.contains("Новый чат " + index)) {
                                        index++;
                                    }
                                    String newName = "Новый чат " + index;
                                    ChatSession newSession = ChatSession.builder()
                                            .userName(username)
                                            .chatName(newName)
                                            .sortOrder(maxSortOrder + 1)
                                            .build();
                                    return chatSessionRepository.save(newSession);
                                })
                );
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
                .then();
    }

    public Mono<Void> setChatPinned(UUID sessionId, boolean pinned) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.setPinned(pinned);
                    return chatSessionRepository.save(session);
                })
                .then();
    }

    public Mono<Void> deleteChat(UUID sessionId) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session ->
                        taskLifecycleService.getActiveTaskForSession(sessionId)
                                .flatMap(task -> taskLifecycleService.cancel(task.getId()))
                                .then(chatSessionRepository.delete(session))
                );
    }

    /**
     * Изменить порядок чатов пользователя
     *
     * @param sessionIds список ID чатов в нужном порядке
     */
    public Mono<Void> reorderChats(List<UUID> sessionIds) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    final int[] index = {0};
                    return Flux.fromIterable(sessionIds)
                .concatMap(sessionId ->
                        chatSessionRepository.findById(sessionId)
                                .flatMap(session -> {
                                    if (!session.getUserName().equals(username)) {
                                        return Mono.error(new AccessDeniedException("У вас нет доступа к чату " + sessionId));
                                    }
                                    session.setSortOrder(index[0]++);
                                    session.setUpdatedAt(OffsetDateTime.now());
                                    return chatSessionRepository.save(session);
                                })
                )
                .then()
                .doOnSuccess(v -> log.info("Обновлен порядок чатов: {}", sessionIds));
        });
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
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> chatSessionRepository.findById(sessionId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Чат с ID " + sessionId + " не найден.")))
                .handle((session, sink) -> {
                    if (!session.getUserName().equals(username)) {
                        sink.error(new AccessDeniedException("У вас нет доступа к этому чату."));
                    } else {
                        sink.next(session);
                    }
                }));
    }
}
