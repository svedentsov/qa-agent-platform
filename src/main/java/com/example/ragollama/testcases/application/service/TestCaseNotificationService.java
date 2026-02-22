package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.orchestration.model.Notification;
import com.example.ragollama.agent.orchestration.model.Notification.NotificationType;
import com.example.ragollama.agent.orchestration.model.Notification.Severity;
import com.example.ragollama.agent.orchestration.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления уведомлениями в системе тест-кейсов.
 * Обеспечивает информирование пользователей о событиях.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseNotificationService {

    private final NotificationRepository notificationRepository;

    /**
     * Создать уведомление.
     *
     * @param userId           ID пользователя
     * @param type             тип уведомления
     * @param title            заголовок
     * @param message          сообщение
     * @param severity         уровень важности
     * @param relatedEntityType тип связанной сущности
     * @param relatedEntityId   ID связанной сущности
     * @return созданное уведомление
     */
    public Mono<Notification> createNotification(
            String userId,
            NotificationType type,
            String title,
            String message,
            Severity severity,
            String relatedEntityType,
            UUID relatedEntityId) {
        
        log.debug("Creating notification for user {}: {}", userId, title);
        
        Notification notification = Notification.builder()
                .userId(userId)
                .type(type)
                .title(title)
                .message(message)
                .severity(severity)
                .relatedEntityType(relatedEntityType)
                .relatedEntityId(relatedEntityId)
                .isRead(false)
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plus(30, ChronoUnit.DAYS))
                .build();
        
        return notificationRepository.save(notification)
                .doOnSuccess(n -> log.info("Created notification: {} for user: {}", n.getId(), userId));
    }

    /**
     * Уведомление о новом тест-кейсе на утверждение.
     */
    public Mono<Notification> notifyPendingApproval(String userId, UUID testCaseId, String testCaseName) {
        return createNotification(
                userId,
                NotificationType.APPROVAL_REQUIRED,
                "Требуется утверждение тест-кейса",
                String.format("Тест-кейс '%s' ожидает вашего утверждения", testCaseName),
                Severity.WARNING,
                "TestCase",
                testCaseId
        );
    }

    /**
     * Уведомление об утверждении тест-кейса.
     */
    public Mono<Notification> notifyApproved(String userId, UUID testCaseId, String testCaseName, String approvedBy) {
        return createNotification(
                userId,
                NotificationType.APPROVAL_APPROVED,
                "Тест-кейс утверждён",
                String.format("Тест-кейс '%s' был утверждён пользователем %s", testCaseName, approvedBy),
                Severity.INFO,
                "TestCase",
                testCaseId
        );
    }

    /**
     * Уведомление об отклонении тест-кейса.
     */
    public Mono<Notification> notifyRejected(String userId, UUID testCaseId, String testCaseName, 
                                              String rejectedBy, String reason) {
        return createNotification(
                userId,
                NotificationType.APPROVAL_REJECTED,
                "Тест-кейс отклонён",
                String.format("Тест-кейс '%s' был отклонён пользователем %s. Причина: %s", 
                        testCaseName, rejectedBy, reason),
                Severity.ERROR,
                "TestCase",
                testCaseId
        );
    }

    /**
     * Уведомление о завершении генерации тест-кейса.
     */
    public Mono<Notification> notifyGenerationComplete(String userId, UUID testCaseId, 
                                                        String testCaseName, boolean success) {
        NotificationType type = success ? NotificationType.TEST_CASE_GENERATED : NotificationType.AGENT_FAILURE;
        Severity severity = success ? Severity.INFO : Severity.ERROR;
        String title = success ? "Генерация завершена" : "Ошибка генерации";
        String message = success 
                ? String.format("Тест-кейс '%s' успешно сгенерирован", testCaseName)
                : String.format("Не удалось сгенерировать тест-кейс '%s'", testCaseName);
        
        return createNotification(userId, type, title, message, severity, "TestCase", testCaseId);
    }

    /**
     * Уведомление о завершении пайплайна.
     */
    public Mono<Notification> notifyPipelineComplete(String userId, UUID executionId, 
                                                      String pipelineName, boolean success) {
        NotificationType type = success ? NotificationType.PIPELINE_COMPLETED : NotificationType.PIPELINE_FAILED;
        Severity severity = success ? Severity.INFO : Severity.ERROR;
        String title = success ? "Пайплайн завершён" : "Пайплайн завершился с ошибкой";
        String message = success 
                ? String.format("Пайплайн '%s' успешно выполнен", pipelineName)
                : String.format("Пайплайн '%s' завершился с ошибкой", pipelineName);
        
        return createNotification(userId, type, title, message, severity, "PipelineExecution", executionId);
    }

    /**
     * Системное уведомление.
     */
    public Mono<Notification> notifySystem(String userId, String title, String message, Severity severity) {
        return createNotification(
                userId,
                NotificationType.SYSTEM_NOTIFICATION,
                title,
                message,
                severity,
                null,
                null
        );
    }

    /**
     * Получить все уведомления пользователя.
     */
    public Flux<Notification> getUserNotifications(String userId) {
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * Получить непрочитанные уведомления пользователя.
     */
    public Flux<Notification> getUnreadNotifications(String userId) {
        return notificationRepository.findByUserIdAndIsReadFalseOrderByCreatedAtDesc(userId);
    }

    /**
     * Подсчитать непрочитанные уведомления.
     */
    public Mono<Long> countUnreadNotifications(String userId) {
        return notificationRepository.countByUserIdAndIsReadFalse(userId);
    }

    /**
     * Пометить уведомление как прочитанное.
     */
    public Mono<Notification> markAsRead(UUID notificationId) {
        return notificationRepository.findById(notificationId)
                .flatMap(notification -> {
                    notification.setRead(true);
                    notification.setReadAt(Instant.now());
                    return notificationRepository.save(notification);
                })
                .doOnSuccess(n -> log.debug("Marked notification as read: {}", notificationId));
    }

    /**
     * Пометить все уведомления пользователя как прочитанные.
     */
    public Mono<Long> markAllAsRead(String userId) {
        return notificationRepository.findByUserIdAndIsReadFalseOrderByCreatedAtDesc(userId)
                .flatMap(notification -> {
                    notification.setRead(true);
                    notification.setReadAt(Instant.now());
                    return notificationRepository.save(notification);
                })
                .count()
                .doOnSuccess(count -> log.info("Marked {} notifications as read for user: {}", count, userId));
    }

    /**
     * Удалить уведомление.
     */
    public Mono<Void> deleteNotification(UUID notificationId) {
        return notificationRepository.deleteById(notificationId)
                .doOnSuccess(v -> log.debug("Deleted notification: {}", notificationId));
    }

    /**
     * Удалить все прочитанные уведомления пользователя.
     */
    public Mono<Long> deleteReadNotifications(String userId) {
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .filter(Notification::isRead)
                .flatMap(notificationRepository::delete)
                .count()
                .doOnSuccess(count -> log.info("Deleted {} read notifications for user: {}", count, userId));
    }

    /**
     * Очистка устаревших уведомлений.
     */
    public Mono<Long> cleanupExpiredNotifications() {
        log.info("Cleaning up expired notifications");
        return notificationRepository.deleteByExpiresAtBefore(Instant.now());
    }

    /**
     * Получить уведомления по связанной сущности.
     */
    public Flux<Notification> getNotificationsForEntity(String entityType, UUID entityId) {
        return notificationRepository.findByRelatedEntityTypeAndRelatedEntityIdOrderByCreatedAtDesc(entityType, entityId);
    }

    /**
     * Массовое создание уведомлений.
     */
    public Mono<Long> notifyUsers(List<String> userIds, NotificationType type, 
                                   String title, String message, Severity severity,
                                   String relatedEntityType, UUID relatedEntityId) {
        log.info("Creating notifications for {} users: {}", userIds.size(), title);
        
        return Flux.fromIterable(userIds)
                .flatMap(userId -> createNotification(
                        userId, type, title, message, severity, relatedEntityType, relatedEntityId))
                .count();
    }

    /**
     * Уведомить всех участников проекта.
     */
    public Mono<Long> notifyProjectMembers(UUID projectId, NotificationType type,
                                            String title, String message, Severity severity) {
        // В реальной реализации здесь будет запрос к сервису проектов
        // для получения списка участников
        log.info("Notifying project {} members: {}", projectId, title);
        return Mono.just(0L);
    }
}