package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.shared.aop.ResilientDatabaseOperation;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.UUID;

@Repository
public interface ChatMessageRepository extends ReactiveCrudRepository<ChatMessage, UUID> {

    @ResilientDatabaseOperation
    @Query("SELECT * FROM (SELECT * FROM agent_active_chat_messages WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit) AS recent_messages ORDER BY created_at ASC")
    Flux<ChatMessage> findRecentMessages(UUID sessionId, int limit);

    @ResilientDatabaseOperation
    @Query("SELECT * FROM agent_active_chat_messages WHERE session_id = :sessionId AND created_at < :before ORDER BY created_at DESC LIMIT :limit")
    Flux<ChatMessage> findBySessionIdAndCreatedAtBefore(UUID sessionId, OffsetDateTime before, int limit);

    @ResilientDatabaseOperation
    @Query("SELECT * FROM agent_active_chat_messages WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit")
    Flux<ChatMessage> findLatestBySessionId(UUID sessionId, int limit);

    @ResilientDatabaseOperation
    @Query("""
            SELECT *
            FROM agent_active_chat_messages
            WHERE session_id = :sessionId
              AND content_tsv @@ websearch_to_tsquery('public.russian_nostop', :query)
            ORDER BY ts_rank_cd(content_tsv, websearch_to_tsquery('public.russian_nostop', :query)) DESC,
                     created_at DESC
            LIMIT :limit
            """)
    Flux<ChatMessage> searchBySessionId(UUID sessionId, String query, int limit);

    @ResilientDatabaseOperation
    @Query("SELECT * FROM agent_active_chat_messages WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT 1")
    Mono<ChatMessage> findTopBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    @ResilientDatabaseOperation
    Mono<ChatMessage> findTopByTaskIdAndRoleOrderByCreatedAtDesc(UUID taskId, MessageRole role);

    @ResilientDatabaseOperation
    Mono<ChatMessage> findTopBySessionIdAndTaskIdAndRoleOrderByCreatedAtDesc(UUID sessionId, UUID taskId, MessageRole role);

    @ResilientDatabaseOperation
    Mono<ChatMessage> findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(UUID sessionId, UUID taskId, MessageRole role, String content);

    @ResilientDatabaseOperation
    Mono<ChatMessage> findTopBySessionIdAndRoleAndContentOrderByCreatedAtDesc(UUID sessionId, MessageRole role, String content);

    @ResilientDatabaseOperation
    Flux<ChatMessage> findByParentId(UUID parentId);

    /**
     * Loads only the immediate assistant alternatives for user turns that are already present in
     * the active transcript. These rows are selector metadata for the chat UI; descendants from an
     * inactive branch remain excluded by {@code agent_active_chat_messages}.
     */
    @ResilientDatabaseOperation
    Flux<ChatMessage> findBySessionIdAndParentIdIn(UUID sessionId, Collection<UUID> parentIds);

    @ResilientDatabaseOperation
    Mono<Void> deleteAllByIdIn(Collection<UUID> ids);

    @Override
    @ResilientDatabaseOperation
    <S extends ChatMessage> Mono<S> save(S entity);

    @Override
    @ResilientDatabaseOperation
    Mono<ChatMessage> findById(UUID uuid);
}
