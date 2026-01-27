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

/**
 * Доменный сервис для управления жизненным циклом сессий чата, адаптированный для R2DBC.
 */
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

    /**
     * Выполняет поиск чатов для текущего пользователя.
     * Если предоставлен поисковый запрос, выполняется полнотекстовый поиск по имени чата и содержимому сообщений.
     * В противном случае возвращаются все чаты пользователя.
     *
     * @param searchTerm Опциональный поисковый запрос.
     * @return {@link Flux} с сущностями сессий чата, обогащенных последним сообщением.
     */
    @Transactional(readOnly = true)
    public Flux<ChatSession> searchChatsForCurrentUser(String searchTerm) {
        String username = getCurrentUsername();
        Flux<ChatSession> sessionsFlux;

        if (searchTerm != null && !searchTerm.isBlank()) {
            // Преобразуем поисковый запрос в формат to_tsquery ('word1 & word2 & ...')
            String tsQuery = Arrays.stream(searchTerm.trim().split("\\s+"))
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.joining(" & "));
            log.debug("Выполнение FTS поиска по чатам для пользователя '{}' с запросом: '{}'", username, tsQuery);
            sessionsFlux = chatSessionRepository.searchSessions(username, tsQuery);
        } else {
            sessionsFlux = chatSessionRepository.findByUserNameOrderByUpdatedAtDesc(username);
        }

        // Обогащаем каждую найденную сессию последним сообщением для отображения в UI
        return sessionsFlux.flatMap(session ->
                chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(session.getSessionId())
                        .doOnNext(session::setLastMessage)
                        .thenReturn(session)
                        .defaultIfEmpty(session)
        );
    }

    /**
     * Создает новую сессию чата для текущего пользователя с именем "Новый чат N".
     * Логика заполняет пробелы: если "Новый чат 2" переименован/удален, он будет создан снова.
     *
     * @return {@link Mono} с созданной сущностью {@link ChatSession}.
     */
    public Mono<ChatSession> createNewChat() {
        String username = getCurrentUsername();

        // 1. Загружаем все имена чатов пользователя
        return chatSessionRepository.findByUserNameOrderByUpdatedAtDesc(username)
                .map(ChatSession::getChatName)
                .collect(Collectors.toSet())
                .flatMap(existingNames -> {
                    // 2. Ищем первый свободный индекс, начиная с 1
                    int index = 1;
                    while (existingNames.contains("Новый чат " + index)) {
                        index++;
                    }
                    String newName = "Новый чат " + index;

                    // 3. Создаем сессию
                    ChatSession newSession = ChatSession.builder()
                            .userName(username)
                            .chatName(newName)
                            .build();
                    return chatSessionRepository.save(newSession);
                });
    }

    /**
     * Находит существующую сессию по ID или создает новую, если ID не предоставлен.
     *
     * @param sessionId Опциональный ID сессии.
     * @return {@link Mono} с найденной или созданной сессией.
     */
    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        if (sessionId == null) {
            return createNewChat();
        }
        return findAndVerifyOwnership(sessionId);
    }

    /**
     * Обновляет имя сессии чата после проверки прав доступа.
     *
     * @param sessionId ID сессии.
     * @param newName   Новое имя.
     * @return {@link Mono}, завершающийся после сохранения.
     */
    public Mono<Void> updateChatName(UUID sessionId, String newName) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.setChatName(newName);
                    return chatSessionRepository.save(session);
                })
                .then();
    }

    /**
     * Устанавливает активную ветку для родительского сообщения в сессии.
     *
     * @param sessionId       ID сессии.
     * @param parentMessageId ID родительского сообщения.
     * @param activeChildId   ID выбранного дочернего сообщения.
     * @return {@link Mono}, завершающийся после сохранения.
     */
    public Mono<Void> setActiveBranch(UUID sessionId, UUID parentMessageId, UUID activeChildId) {
        return findAndVerifyOwnership(sessionId)
                .flatMap(session -> {
                    session.getActiveBranches().put(parentMessageId.toString(), activeChildId.toString());
                    return chatSessionRepository.save(session);
                })
                .doOnSuccess(s -> log.debug("В сессии {} для родителя {} выбрана активная ветка {}", sessionId, parentMessageId, activeChildId))
                .then();
    }

    /**
     * Удаляет сессию чата и все связанные с ней сообщения.
     * Также отменяет любые активные асинхронные задачи, связанные с этой сессией.
     *
     * @param sessionId ID сессии для удаления.
     * @return {@link Mono}, завершающийся после удаления.
     */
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
        int effectiveLimit = Math.min(Math.max(1, limit), 100); // Ограничиваем лимит (1..100)

        return findAndVerifyOwnership(sessionId)
                .thenMany(Flux.defer(() -> {
                    if (before == null) {
                        // Загрузка первой страницы (самые новые сообщения)
                        return chatMessageRepository.findLatestBySessionId(sessionId, effectiveLimit);
                    } else {
                        // Загрузка предыдущих страниц (scroll up)
                        return chatMessageRepository.findBySessionIdAndCreatedAtBefore(sessionId, before, effectiveLimit);
                    }
                }))
                // Репозиторий возвращает ORDER BY created_at DESC (для корректного среза limit).
                // Сортируем обратно в ASC для консистентности DTO (старые -> новые).
                .sort(Comparator.comparing(ChatMessage::getCreatedAt))
                .collectList()
                .flatMapMany(this::enrichMessagesWithAuditLogs);
    }

    private Flux<ChatMessageDto> enrichMessagesWithAuditLogs(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return Flux.empty();
        }

        // Собираем ID задач только для сообщений ассистента, у которых есть taskId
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
                            // Если для сообщения есть лог аудита, используем расширенный маппер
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
