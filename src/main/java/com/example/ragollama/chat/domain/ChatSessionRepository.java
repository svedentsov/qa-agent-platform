package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatSession;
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
     * Получить все чаты пользователя, отсортированные по порядку (sortOrder), затем по дате обновления
     */
    Flux<ChatSession> findByUserNameOrderBySortOrderAscUpdatedAtDesc(String userName);

    /**
     * Получить максимальное значение sortOrder для пользователя
     */
    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM chat_sessions WHERE user_name = :userName")
    Mono<Integer> findMaxSortOrder(String userName);

    @Query("""
                SELECT cs.* FROM chat_sessions cs WHERE cs.user_name = :userName AND cs.session_id IN (
                    SELECT session_id FROM chat_sessions WHERE user_name = :userName AND name_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                    UNION
                    SELECT session_id FROM chat_messages WHERE session_id IN (SELECT session_id FROM chat_sessions WHERE user_name = :userName) AND content_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                )
                ORDER BY cs.sort_order ASC, cs.updated_at DESC
            """)
    Flux<ChatSession> searchSessions(@Param("userName") String userName, @Param("tsQuery") String tsQuery);

    @Query("SELECT * FROM chat_sessions WHERE session_id = :sessionId")
    Mono<ChatSession> findByIdWithLock(UUID sessionId);
}
