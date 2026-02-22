package com.example.ragollama.agent.orchestration.repository;

import com.example.ragollama.agent.orchestration.model.Notification;
import com.example.ragollama.agent.orchestration.model.Notification.NotificationType;
import com.example.ragollama.agent.orchestration.model.Notification.Severity;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Репозиторий для работы с уведомлениями.
 */
@Repository
public interface NotificationRepository extends R2dbcRepository<Notification, UUID> {

    /**
     * Находит все уведомления пользователя.
     *
     * @param userId ID пользователя
     * @return поток уведомлений
     */
    Flux<Notification> findByUserIdOrderByCreatedAtDesc(String userId);

    /**
     * Находит непрочитанные уведомления пользователя.
     *
     * @param userId ID пользователя
     * @return поток непрочитанных уведомлений
     */
    Flux<Notification> findByUserIdAndIsReadFalseOrderByCreatedAtDesc(String userId);

    /**
     * Подсчитывает непрочитанные уведомления пользователя.
     *
     * @param userId ID пользователя
     * @return количество непрочитанных уведомлений
     */
    Mono<Long> countByUserIdAndIsReadFalse(String userId);

    /**
     * Находит уведомления пользователя по типу.
     *
     * @param userId ID пользователя
     * @param type   тип уведомления
     * @return поток уведомлений
     */
    Flux<Notification> findByUserIdAndTypeOrderByCreatedAtDesc(String userId, NotificationType type);

    /**
     * Находит уведомления пользователя по уровню важности.
     *
     * @param userId   ID пользователя
     * @param severity уровень важности
     * @return поток уведомлений
     */
    Flux<Notification> findByUserIdAndSeverityOrderByCreatedAtDesc(String userId, Severity severity);

    /**
     * Находит уведомления по связанной сущности.
     *
     * @param relatedEntityType тип связанной сущности
     * @param relatedEntityId   ID связанной сущности
     * @return поток уведомлений
     */
    Flux<Notification> findByRelatedEntityTypeAndRelatedEntityIdOrderByCreatedAtDesc(
            String relatedEntityType, UUID relatedEntityId);

    /**
     * Находит уведомления пользователя за период.
     *
     * @param userId  ID пользователя
     * @param start   начало периода
     * @param end     конец периода
     * @return поток уведомлений
     */
    Flux<Notification> findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(
            String userId, Instant start, Instant end);

    /**
     * Удаляет устаревшие уведомления.
     *
     * @param now текущее время
     * @return количество удалённых записей
     */
    Mono<Long> deleteByExpiresAtBefore(Instant now);

    /**
     * Удаляет прочитанные уведомления старше указанной даты.
     *
     * @param readBefore дата, старше которой удалять
     * @return количество удалённых записей
     */
    Mono<Long> deleteByIsReadTrueAndReadAtBefore(Instant readBefore);

    /**
     * Находит уведомления пользователя с пагинацией.
     *
     * @param userId ID пользователя
     * @param limit  максимальное количество
     * @return поток уведомлений
     */
    Flux<Notification> findTopByUserIdOrderByCreatedAtDesc(String userId, int limit);
}