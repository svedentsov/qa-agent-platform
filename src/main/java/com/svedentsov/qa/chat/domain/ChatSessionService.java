package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.api.dto.ChatMessageDto;
import com.svedentsov.qa.chat.api.dto.ChatSessionDto;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.assistant.contract.AssistantConversationPort;
import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final AssistantConversationPort assistantConversation;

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
                                Mono.when(
                                                chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(
                                                                session.getSessionId()
                                                        )
                                                        .doOnNext(session::setLastMessage)
                                                        .then(),
                                                JdkFlowAdapter.flowPublisherToFlux(
                                                                assistantConversation.findActiveBranchId(session.getSessionId())
                                                        )
                                                        .next()
                                                        .doOnNext(session::setActiveBranchId)
                                                        .then()
                                        )
                                        .thenReturn(session)
                        ));
        });
    }

    /**
     * The neutral conversation port deliberately uses the Java Flow boundary. Its subscription
     * must begin only after the chat row is committed, otherwise the branch service receives a
     * separate connection and cannot see the new row. A failed branch creation is compensated
     * by deleting the just-created session.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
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
                                    return chatSessionRepository.save(newSession)
                                            .flatMap(saved -> resolveCreatedChatBranch(saved, username));
                                })
                );
                });
    }

    private Mono<ChatSession> resolveCreatedChatBranch(ChatSession saved, String username) {
        return JdkFlowAdapter.flowPublisherToFlux(
                        assistantConversation.resolveActiveBranch(saved.getSessionId(), username)
                )
                .next()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Created chat session has no durable default branch"
                )))
                .map(activeBranchId -> {
                    saved.setActiveBranchId(activeBranchId);
                    return saved;
                })
                .onErrorResume(error -> chatSessionRepository.deleteById(saved.getSessionId())
                        .onErrorResume(cleanupError -> {
                            error.addSuppressed(cleanupError);
                            return Mono.empty();
                        })
                        .then(Mono.error(error)));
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

    public Mono<UUID> setActiveBranch(UUID sessionId, UUID parentMessageId, UUID activeChildId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> JdkFlowAdapter.flowPublisherToFlux(
                                assistantConversation.switchToAssistant(sessionId, activeChildId, username)
                        )
                        .next()
                        .flatMap(activeBranchId -> findAndVerifyOwnership(sessionId)
                                .flatMap(session -> {
                                    if (parentMessageId != null) {
                                        session.getActiveBranches().put(
                                                parentMessageId.toString(),
                                                activeChildId.toString()
                                        );
                                        return chatSessionRepository.save(session);
                                    }
                                    return Mono.just(session);
                                })
                                .thenReturn(activeBranchId)));
    }

    @Transactional(readOnly = true)
    public Flux<ChatSessionDto.BranchOption> getBranchOptions(UUID sessionId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> findAndVerifyOwnership(sessionId).thenReturn(username))
                .flatMapMany(username -> JdkFlowAdapter.flowPublisherToFlux(
                                assistantConversation.listBranches(sessionId, username)
                        )
                        .map(option -> new ChatSessionDto.BranchOption(
                                option.branchId(),
                                option.parentBranchId(),
                                option.forkPointTurnId(),
                                option.forkPointInclusive(),
                                option.active(),
                                option.assistantMessageId(),
                                option.createdAt()
                        )));
    }

    /**
     * Compatibility-only projection for the legacy parent -> assistant JSON map. Completing an
     * older in-flight run must never switch the durable active branch selected by the user.
     */
    public Mono<Void> recordAssistantBranchCompatibility(
            UUID sessionId,
            UUID parentMessageId,
            UUID assistantMessageId
    ) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.getActiveBranches().put(
                            parentMessageId.toString(),
                            assistantMessageId.toString()
                    );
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
                .flatMapMany(messages -> includeImmediateBranchChoices(sessionId, messages));
    }

    /**
     * The runtime transcript must stay active-branch-only, but a user still needs the IDs of the
     * sibling assistant answers in order to switch branches. Loading just the immediate children
     * of user turns already visible in the active transcript preserves both requirements: no
     * inactive descendants enter prompt/history resolution, while the UI can render its branch
     * selector and ask the server to activate a sibling.
     */
    private Flux<ChatMessageDto> includeImmediateBranchChoices(
            UUID sessionId,
            List<ChatMessage> activeMessages
    ) {
        List<UUID> visibleUserTurnIds = activeMessages.stream()
                .filter(message -> message.getRole() == MessageRole.USER)
                .map(ChatMessage::getId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (visibleUserTurnIds.isEmpty()) {
            return enrichMessagesWithAuditLogs(activeMessages);
        }

        return chatMessageRepository.findBySessionIdAndParentIdIn(sessionId, visibleUserTurnIds)
                .filter(message -> message.getRole() == MessageRole.ASSISTANT)
                .collectList()
                .map(branchChoices -> {
                    Map<UUID, ChatMessage> uniqueMessages = new LinkedHashMap<>();
                    activeMessages.forEach(message -> uniqueMessages.put(message.getId(), message));
                    branchChoices.forEach(message -> uniqueMessages.putIfAbsent(message.getId(), message));
                    return uniqueMessages.values().stream()
                            .sorted(Comparator.comparing(ChatMessage::getCreatedAt))
                            .toList();
                })
                .flatMapMany(this::enrichMessagesWithAuditLogs);
    }

    private Flux<ChatMessageDto> enrichMessagesWithAuditLogs(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return Flux.empty();
        }

        List<UUID> assistantMessageIds = messages.stream()
                .filter(msg -> msg.getRole() == MessageRole.ASSISTANT && msg.getId() != null)
                .map(ChatMessage::getId)
                .distinct()
                .toList();
        List<UUID> taskIdsToFetch = messages.stream()
                .filter(msg -> msg.getRole() == MessageRole.ASSISTANT && msg.getTaskId() != null)
                .map(ChatMessage::getTaskId)
                .distinct()
                .toList();

        Mono<Map<UUID, RagAuditLog>> auditLogs = taskIdsToFetch.isEmpty()
                ? Mono.just(Map.of())
                : ragAuditLogRepository.findByTaskIdIn(taskIdsToFetch)
                        .collectMap(RagAuditLog::getTaskId, Function.identity());
        Mono<Map<UUID, List<AssistantEvidenceCitation>>> durableCitations = assistantMessageIds.isEmpty()
                ? Mono.just(Map.of())
                : JdkFlowAdapter.flowPublisherToFlux(
                                assistantConversation.citationsForMessages(assistantMessageIds)
                        )
                        .collectList()
                        .map(citations -> citations.stream().collect(Collectors.groupingBy(
                                AssistantEvidenceCitation::assistantMessageId,
                                LinkedHashMap::new,
                                Collectors.toList()
                        )));

        return Mono.zip(auditLogs, durableCitations)
                .flatMapMany(tuple -> Flux.fromIterable(messages)
                        .map(message -> {
                            RagAuditLog auditLog = message.getTaskId() == null
                                    ? null
                                    : tuple.getT1().get(message.getTaskId());
                            List<AssistantEvidenceCitation> linked = message.getId() == null
                                    ? List.of()
                                    : tuple.getT2().getOrDefault(message.getId(), List.of());
                            return ChatMessageDto.fromEntityWithResolvedCitations(
                                    message,
                                    auditLog,
                                    AssistantCitationProjector.project(linked)
                            );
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
