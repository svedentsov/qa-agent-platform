package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatSession;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Реактивный репозиторий для управления сущностями {@link ChatSession}.
 * Отвечает за все операции доступа к данным для сессий чата, включая полнотекстовый поиск.
 */
@Repository
public interface ChatSessionRepository extends ReactiveCrudRepository<ChatSession, UUID> {

    /**
     * Находит все сессии для указанного пользователя, отсортированные по времени последнего обновления.
     *
     * @param userName Имя пользователя.
     * @return {@link Flux} с найденными сессиями.
     */
    Flux<ChatSession> findByUserNameOrderByUpdatedAtDesc(String userName);

    /**
     * Выполняет полнотекстовый поиск по именам сессий и содержимому их сообщений.
     * <p>
     * Запрос сначала находит все `session_id`, которые соответствуют поисковому
     * запросу либо в таблице `chat_sessions` (по имени), либо в таблице
     * `chat_messages` (по содержимому), а затем извлекает полные данные
     * этих сессий.
     *
     * @param userName Имя пользователя для ограничения области поиска.
     * @param tsQuery  Строка запроса в формате PostgreSQL to_tsquery (например, 'слово1 & слово2').
     * @return {@link Flux} сессий, соответствующих поисковому запросу.
     */
    @Query("""
                SELECT cs.* FROM chat_sessions cs WHERE cs.user_name = :userName AND cs.session_id IN (
                    SELECT session_id FROM chat_sessions WHERE user_name = :userName AND name_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                    UNION
                    SELECT session_id FROM chat_messages WHERE session_id IN (SELECT session_id FROM chat_sessions WHERE user_name = :userName) AND content_tsv @@ to_tsquery('public.russian_nostop', :tsQuery)
                )
                ORDER BY cs.updated_at DESC
            """)
    Flux<ChatSession> searchSessions(@Param("userName") String userName, @Param("tsQuery") String tsQuery);

    /**
     * Находит сессию по ID.
     *
     * @param sessionId ID сессии.
     * @return {@link Mono} с сущностью.
     */
    @Query("SELECT * FROM chat_sessions WHERE session_id = :sessionId")
    Mono<ChatSession> findByIdWithLock(UUID sessionId);
}
