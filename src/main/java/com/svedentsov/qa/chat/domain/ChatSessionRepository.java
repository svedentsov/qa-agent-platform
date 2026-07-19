package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.domain.model.ChatSession;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ChatSessionRepository extends ReactiveCrudRepository<ChatSession, UUID> {

    /**
     * Получить все чаты пользователя по времени последнего сообщения или создания чата.
     */
    @Query("""
                SELECT cs.*
                FROM chat_sessions cs
                LEFT JOIN LATERAL (
                    SELECT cm.created_at AS last_message_created_at
                    FROM agent_active_chat_messages cm
                    WHERE cm.session_id = cs.session_id
                    ORDER BY cm.created_at DESC
                    LIMIT 1
                ) lm ON TRUE
                WHERE cs.user_name = :userName
                ORDER BY COALESCE(cs.pinned, FALSE) DESC,
                         COALESCE(lm.last_message_created_at, cs.created_at, cs.updated_at) DESC,
                         cs.created_at DESC,
                         cs.session_id DESC
            """)
    Flux<ChatSession> findByUserNameOrderByActivityDesc(@Param("userName") String userName);

    /**
     * Получить максимальное значение sortOrder для пользователя
     */
    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM chat_sessions WHERE user_name = :userName")
    Mono<Integer> findMaxSortOrder(String userName);

    @Query("""
                SELECT cs.*
                FROM chat_sessions cs
                LEFT JOIN LATERAL (
                    SELECT cm.created_at AS last_message_created_at
                    FROM agent_active_chat_messages cm
                    WHERE cm.session_id = cs.session_id
                    ORDER BY cm.created_at DESC
                    LIMIT 1
                ) lm ON TRUE
                WHERE cs.user_name = :userName AND cs.session_id IN (
                    SELECT session_id FROM chat_sessions WHERE user_name = :userName AND name_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                    UNION
                    SELECT session_id FROM agent_active_chat_messages WHERE session_id IN (SELECT session_id FROM chat_sessions WHERE user_name = :userName) AND content_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                )
                ORDER BY COALESCE(cs.pinned, FALSE) DESC,
                         COALESCE(lm.last_message_created_at, cs.created_at, cs.updated_at) DESC,
                         cs.created_at DESC,
                         cs.session_id DESC
            """)
    Flux<ChatSession> searchSessions(@Param("userName") String userName, @Param("tsQuery") String tsQuery);

    @Query("SELECT * FROM chat_sessions WHERE session_id = :sessionId")
    Mono<ChatSession> findByIdWithLock(UUID sessionId);
}
