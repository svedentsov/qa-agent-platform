package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис для отслеживания прогресса обогащения тест-кейсов.
 * Обеспечивает real-time обновления через SSE.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EnrichmentProgressService {

    // Sink для multicast событий всем подписчикам с replay для новых подписчиков
    // Буферизирует последние 100 событий для опоздавших подписчиков
    private final Sinks.Many<EnrichmentProgressEvent> eventSink = Sinks.many().replay().limit(100);

    // Хранилище активных сессий обогащения
    private final Map<String, EnrichmentSession> activeSessions = new ConcurrentHashMap<>();
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;

    /**
     * Начинает сессию обогащения для группы тест-кейсов.
     *
     * @param sessionId   уникальный ID сессии
     * @param projectId   ID проекта
     * @param testCaseIds список ID тест-кейсов
     */
    public void startEnrichmentSession(String sessionId, UUID projectId, List<UUID> testCaseIds) {
        EnrichmentSession session = new EnrichmentSession(
                sessionId,
                projectId,
                testCaseIds,
                OffsetDateTime.now()
        );
        activeSessions.put(sessionId, session);

        // Отправляем событие начала сессии
        emitEvent(new EnrichmentProgressEvent(
                sessionId,
                projectId,
                null, // testCaseId - для сессии это null
                0,
                testCaseIds.size(),
                0,
                null, // testCaseProgress - для сессии не применимо
                "STARTED",
                "Начато обогащение " + testCaseIds.size() + " тест-кейсов",
                null,
                OffsetDateTime.now()
        ));

        log.info("Начата сессия обогащения {} для {} тест-кейсов", sessionId, testCaseIds.size());
    }

    /**
     * Обновляет прогресс для конкретного тест-кейса.
     *
     * @param sessionId     ID сессии
     * @param testCaseId    ID тест-кейса
     * @param testCaseTitle название тест-кейса
     * @param status        статус (PROCESSING, COMPLETED, FAILED)
     */
    public void updateProgress(String sessionId, UUID testCaseId, String testCaseTitle, String status) {
        updateProgress(sessionId, testCaseId, testCaseTitle, status, null);
    }

    /**
     * Обновляет прогресс для конкретного тест-кейса с указанием прогресса генерации.
     *
     * @param sessionId        ID сессии
     * @param testCaseId       ID тест-кейса
     * @param testCaseTitle    название тест-кейса
     * @param status           статус (PROCESSING, COMPLETED, FAILED)
     * @param testCaseProgress прогресс генерации тест-кейса (0-100, null если неизвестен)
     */
    public void updateProgress(String sessionId, UUID testCaseId, String testCaseTitle, String status, Integer testCaseProgress) {
        EnrichmentSession session = activeSessions.get(sessionId);
        if (session == null) {
            log.warn("Сессия {} не найдена", sessionId);
            return;
        }

        // Обновляем счётчики
        int completed = session.getCompletedCount();
        int failed = session.getFailedCount();

        if ("COMPLETED".equals(status)) {
            session.incrementCompleted();
            completed = session.getCompletedCount();
            testCaseProgress = 100;
        } else if ("FAILED".equals(status)) {
            session.incrementFailed();
            failed = session.getFailedCount();
        }

        int total = session.getTestCaseIds().size();
        int overallProgress = calculateOverallProgress(session);

        // Отправляем событие
        emitEvent(new EnrichmentProgressEvent(
                sessionId,
                session.getProjectId(),
                testCaseId,
                completed,
                total,
                overallProgress,
                testCaseProgress,
                status,
                formatStatusMessage(testCaseTitle, status, completed, total),
                testCaseTitle,
                OffsetDateTime.now()
        ));
    }

    /**
     * Завершает сессию обогащения.
     *
     * @param sessionId ID сессии
     */
    public void completeSession(String sessionId) {
        EnrichmentSession session = activeSessions.get(sessionId);
        if (session == null) {
            log.warn("Сессия {} не найдена при завершении", sessionId);
            return;
        }

        int completed = session.getCompletedCount();
        int failed = session.getFailedCount();
        int total = session.getTestCaseIds().size();

        emitEvent(new EnrichmentProgressEvent(
                sessionId,
                session.getProjectId(),
                null,
                completed,
                total,
                100,
                null, // testCaseProgress - для SESSION_COMPLETED не применимо
                "SESSION_COMPLETED",
                String.format("Завершено: %d успешно, %d с ошибками из %d", completed, failed, total),
                null,
                OffsetDateTime.now()
        ));

        // Удаляем сессию через задержку (чтобы клиенты успели получить финальное событие)
        backgroundTaskSupervisor.launch(
                "enrichment-session-cleanup:" + sessionId,
                Mono.delay(java.time.Duration.ofSeconds(5))
                        .doOnNext(ignored -> activeSessions.remove(sessionId))
                        .then()
        );

        log.info("Завершена сессия обогащения {}: {} успешно, {} ошибок", sessionId, completed, failed);
    }

    /**
     * Возвращает поток событий для подписки (SSE).
     */
    public Flux<EnrichmentProgressEvent> subscribeToEvents() {
        return eventSink.asFlux();
    }

    /**
     * Возвращает поток событий для конкретного проекта.
     */
    public Flux<EnrichmentProgressEvent> subscribeToProjectEvents(UUID projectId) {
        return eventSink.asFlux()
                .filter(event -> projectId.equals(event.projectId()));
    }

    /**
     * Возвращает поток событий для конкретной сессии.
     */
    public Flux<EnrichmentProgressEvent> subscribeToSessionEvents(String sessionId) {
        return eventSink.asFlux()
                .filter(event -> sessionId.equals(event.sessionId()));
    }

    /**
     * Возвращает активную сессию по ID.
     */
    public EnrichmentSession getSession(String sessionId) {
        return activeSessions.get(sessionId);
    }

    /**
     * Проверяет, активна ли сессия.
     */
    public boolean isSessionActive(String sessionId) {
        return activeSessions.containsKey(sessionId);
    }

    // ==================== Private Methods ====================

    private void emitEvent(EnrichmentProgressEvent event) {
        Sinks.EmitResult result = eventSink.tryEmitNext(event);
        switch (result) {
            case OK:
                // Успешно отправлено - не логируем
                break;
            case FAIL_CANCELLED:
                // Подписчик отменил подписку - это нормальная ситуация, не логируем
                break;
            case FAIL_OVERFLOW:
                // Буфер переполнен - логируем как предупреждение
                log.warn("Буфер событий переполнен, событие потеряно: session={}", event.sessionId());
                break;
            case FAIL_TERMINATED:
                // Sink был завершён - критическая ошибка
                log.error("Sink завершён, невозможно отправить событие: session={}", event.sessionId());
                break;
            case FAIL_NON_SERIALIZED:
                // Конкурентный доступ - пробуем ещё раз без логирования
                eventSink.tryEmitNext(event);
                break;
            default:
                log.warn("Неизвестный результат отправки события: {}", result);
        }
    }

    private int calculateOverallProgress(EnrichmentSession session) {
        int total = session.getTestCaseIds().size();
        if (total == 0) return 100;
        int processed = session.getCompletedCount() + session.getFailedCount();
        return (int) ((processed * 100.0) / total);
    }

    private String formatStatusMessage(String testCaseTitle, String status, int completed, int total) {
        String shortTitle = testCaseTitle != null && testCaseTitle.length() > 50
                ? testCaseTitle.substring(0, 47) + "..."
                : testCaseTitle;

        switch (status) {
            case "PROCESSING":
                return String.format("[%d/%d] Обработка: %s", completed + 1, total, shortTitle);
            case "COMPLETED":
                return String.format("[%d/%d] Готово: %s", completed, total, shortTitle);
            case "FAILED":
                return String.format("[%d/%d] Ошибка: %s", completed, total, shortTitle);
            default:
                return status;
        }
    }

    // ==================== Inner Classes ====================

    /**
     * Сессия обогащения.
     */
    @lombok.Data
    public static class EnrichmentSession {
        private final String sessionId;
        private final UUID projectId;
        private final List<UUID> testCaseIds;
        private final OffsetDateTime startedAt;
        private int completedCount = 0;
        private int failedCount = 0;

        public EnrichmentSession(String sessionId, UUID projectId, List<UUID> testCaseIds, OffsetDateTime startedAt) {
            this.sessionId = sessionId;
            this.projectId = projectId;
            this.testCaseIds = testCaseIds;
            this.startedAt = startedAt;
        }

        public synchronized void incrementCompleted() {
            completedCount++;
        }

        public synchronized void incrementFailed() {
            failedCount++;
        }
    }

    /**
     * Событие прогресса обогащения.
     *
     * @param sessionId        ID сессии обогащения
     * @param projectId        ID проекта
     * @param testCaseId       ID тест-кейса (null для событий сессии)
     * @param completedCount   количество завершённых тест-кейсов
     * @param totalCount       общее количество тест-кейсов
     * @param progress         общий прогресс сессии (0-100)
     * @param testCaseProgress прогресс конкретного тест-кейса (0-100, null если не применимо)
     * @param status           статус (STARTED, PROCESSING, COMPLETED, FAILED, SESSION_COMPLETED)
     * @param message          сообщение для отображения
     * @param testCaseTitle    название текущего тест-кейса
     * @param timestamp        время события
     */
    public record EnrichmentProgressEvent(
            String sessionId,
            UUID projectId,
            UUID testCaseId,
            int completedCount,
            int totalCount,
            int progress,
            Integer testCaseProgress,
            String status,
            String message,
            String testCaseTitle,
            OffsetDateTime timestamp
    ) {
        /**
         * Проверяет, завершена ли сессия.
         */
        public boolean isCompleted() {
            return "SESSION_COMPLETED".equals(status);
        }

        /**
         * Проверяет, есть ли ошибки.
         */
        public boolean hasErrors() {
            return "FAILED".equals(status);
        }
    }
}
