package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ChatMessageService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final ChatSessionService chatSessionService;

    public Mono<Void> updateMessage(UUID messageId, String newContent) {
        return chatMessageRepository.findById(messageId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Сообщение с ID " + messageId + " не найдено.")))
                .flatMap(message ->
                        chatSessionService.findAndVerifyOwnership(message.getSessionId())
                                .thenReturn(message)
                )
                .flatMap(message -> {
                    message.setContent(newContent);
                    return chatMessageRepository.save(message);
                })
                .then();
    }

    public Mono<Void> deleteMessage(UUID messageId) {
        return chatMessageRepository.findById(messageId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Сообщение с ID " + messageId + " не найдено.")))
                .flatMap(message -> chatSessionService.findAndVerifyOwnership(message.getSessionId()).thenReturn(message))
                .flatMap(rootMessage -> {
                    Set<UUID> idsToDelete = new HashSet<>();
                    idsToDelete.add(rootMessage.getId());
                    return collectAllChildrenIds(rootMessage.getId(), idsToDelete)
                            .then(Mono.zip(
                                    Mono.just(idsToDelete),
                                    chatSessionRepository.findById(rootMessage.getSessionId())
                            ));
                })
                .flatMap(tuple -> {
                    Set<UUID> idsToDelete = tuple.getT1();
                    ChatSession session = tuple.getT2();

                    boolean modified = session.getActiveBranches().entrySet()
                            .removeIf(entry -> idsToDelete.contains(UUID.fromString(entry.getKey())) ||
                                    idsToDelete.contains(UUID.fromString(String.valueOf(entry.getValue()))));

                    Mono<ChatSession> saveSessionMono = modified ? chatSessionRepository.save(session) : Mono.just(session);

                    return saveSessionMono.then(
                            chatMessageRepository.deleteAllByIdIn(idsToDelete)
                                    .doOnSuccess(v -> log.info("Удалено {} сообщений и очищены ссылки в сессии {}.", idsToDelete.size(), session.getSessionId()))
                    );
                });
    }

    private Mono<Void> collectAllChildrenIds(UUID parentId, Set<UUID> collectedIds) {
        return chatMessageRepository.findByParentId(parentId)
                .map(ChatMessage::getId)
                .expand(childId -> {
                    if (collectedIds.add(childId)) {
                        return chatMessageRepository.findByParentId(childId).map(ChatMessage::getId);
                    }
                    return Flux.empty();
                })
                .doOnNext(collectedIds::add)
                .then();
    }
}
