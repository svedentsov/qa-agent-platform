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

    Flux<ChatSession> findByUserNameOrderByUpdatedAtDesc(String userName);

    @Query("""
                SELECT cs.* FROM chat_sessions cs WHERE cs.user_name = :userName AND cs.session_id IN (
                    SELECT session_id FROM chat_sessions WHERE user_name = :userName AND name_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                    UNION
                    SELECT session_id FROM chat_messages WHERE session_id IN (SELECT session_id FROM chat_sessions WHERE user_name = :userName) AND content_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                )
                ORDER BY cs.updated_at DESC
            """)
    Flux<ChatSession> searchSessions(@Param("userName") String userName, @Param("tsQuery") String tsQuery);

    @Query("SELECT * FROM chat_sessions WHERE session_id = :sessionId")
    Mono<ChatSession> findByIdWithLock(UUID sessionId);
}
