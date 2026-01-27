package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.shared.aop.ResilientDatabaseOperation;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.UUID;

/**
 * Реактивный репозиторий для управления сущностями {@link ChatMessage}.
 */
@Repository
public interface ChatMessageRepository extends ReactiveCrudRepository<ChatMessage, UUID> {

    @ResilientDatabaseOperation
    @Query("SELECT * FROM (SELECT * FROM chat_messages WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit) AS recent_messages ORDER BY created_at ASC")
    Flux<ChatMessage> findRecentMessages(UUID sessionId, int limit);

    @ResilientDatabaseOperation
    @Query("SELECT * FROM chat_messages WHERE session_id = :sessionId AND created_at < :before ORDER BY created_at DESC LIMIT :limit")
    Flux<ChatMessage> findBySessionIdAndCreatedAtBefore(UUID sessionId, OffsetDateTime before, int limit);

    @ResilientDatabaseOperation
    @Query("SELECT * FROM chat_messages WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit")
    Flux<ChatMessage> findLatestBySessionId(UUID sessionId, int limit);

    @ResilientDatabaseOperation
    Mono<ChatMessage> findTopBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    @ResilientDatabaseOperation
    Flux<ChatMessage> findByParentId(UUID parentId);

    @ResilientDatabaseOperation
    Mono<Void> deleteAllByIdIn(Collection<UUID> ids);

    @Override
    @ResilientDatabaseOperation
    <S extends ChatMessage> Mono<S> save(S entity);

    @Override
    @ResilientDatabaseOperation
    Mono<ChatMessage> findById(UUID uuid);
}
