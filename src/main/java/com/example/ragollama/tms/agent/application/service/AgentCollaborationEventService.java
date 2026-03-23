package com.example.ragollama.tms.agent.application.service;

import com.example.ragollama.tms.agent.domain.entity.AgentActivityLog;
import com.example.ragollama.tms.agent.domain.entity.AgentNotification;
import com.example.ragollama.tms.agent.domain.repository.AgentNotificationRepository;
import com.example.ragollama.tms.domain.integration.entity.CollaborationTimeline;
import com.example.ragollama.tms.domain.integration.repository.CollaborationTimelineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления событиями совместной работы агентов.
 * Обеспечивает real-time обновления через WebSocket и сохранение истории.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentCollaborationEventService {

    private final CollaborationTimelineRepository timelineRepository;
    private final AgentNotificationRepository notificationRepository;
    private final AgentActivityService activityService;

    // Sink для multicast событий всем подписчикам
    private final Sinks.Many<AgentCollaborationEvent> eventSink = Sinks.many().multicast().onBackpressureBuffer();

    // Типы событий
    public enum EventType {
        AGENT_STARTED,
        AGENT_PROGRESS,
        AGENT_COMPLETED,
        AGENT_FAILED,
        DELEGATION_CREATED,
        DELEGATION_ACCEPTED,
        DELEGATION_REJECTED,
        WORKFLOW_PENDING,
        WORKFLOW_APPROVED,
        WORKFLOW_REJECTED,
        NOTIFICATION_CREATED,
        TEST_CASE_UPDATED
    }

    /**
     * Публикует событие совместной работы.
     */
    public Mono<AgentCollaborationEvent> publishEvent(AgentCollaborationEvent event) {
        event.setEventId(UUID.randomUUID());
        event.setTimestamp(OffsetDateTime.now());

        return saveTimelineEvent(event)
                .doOnNext(saved -> {
                    // Отправляем событие всем подписчикам
                    Sinks.EmitResult result = eventSink.tryEmitNext(saved);
                    if (result.isFailure()) {
                        log.warn("Failed to emit event: {}", result);
                    }
                })
                .doOnNext(saved -> log.debug("Published collaboration event: {} from agent {}",
                        saved.getEventType(), saved.getAgentName()));
    }

    /**
     * Публикует событие и создаёт уведомление для указанного агента.
     */
    public Mono<AgentCollaborationEvent> publishEventWithNotification(
            AgentCollaborationEvent event,
            String targetAgent,
            AgentNotification.NotificationType notificationType,
            String title,
            String message) {

        return publishEvent(event)
                .flatMap(saved -> createNotification(saved, targetAgent, notificationType, title, message)
                        .thenReturn(saved));
    }

    /**
     * Публикует событие и логирует активность агента.
     *
     * @param event        событие
     * @param activityType тип активности для логирования
     * @return опубликованное событие
     */
    public Mono<AgentCollaborationEvent> publishEventWithActivity(
            AgentCollaborationEvent event,
            AgentActivityLog.ActivityType activityType) {

        return publishEvent(event)
                .flatMap(saved -> {
                    // Логируем активность агента
                    return activityService.startActivity(
                                    saved.getAgentName(),
                                    saved.getTestCaseId(),
                                    saved.getProjectId(),
                                    activityType,
                                    saved.getData()
                            )
                            .thenReturn(saved);
                });
    }

    /**
     * Публикует событие о начале работы агента и логирует активность.
     */
    public Mono<AgentCollaborationEvent> publishAgentStarted(
            String agentName,
            UUID testCaseId,
            UUID projectId,
            String description) {

        AgentCollaborationEvent event = eventBuilder()
                .eventType(EventType.AGENT_STARTED)
                .agentName(agentName)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .description(description)
                .build();

        return publishEventWithActivity(event, AgentActivityLog.ActivityType.EDITING);
    }

    /**
     * Публикует событие о завершении работы агента и завершает активность.
     */
    public Mono<AgentCollaborationEvent> publishAgentCompleted(
            String agentName,
            UUID testCaseId,
            UUID projectId,
            String description,
            Map<String, Object> result) {

        AgentCollaborationEvent event = eventBuilder()
                .eventType(EventType.AGENT_COMPLETED)
                .agentName(agentName)
                .testCaseId(testCaseId)
                .projectId(projectId)
                .description(description)
                .data(result)
                .build();

        return publishEvent(event)
                .flatMap(saved -> activityService
                        .endActivityByAgentAndTestCase(agentName, testCaseId)
                        .thenReturn(saved));
    }

    /**
     * Возвращает поток событий для подписки (WebSocket).
     */
    public Flux<AgentCollaborationEvent> subscribeToEvents() {
        return eventSink.asFlux();
    }

    /**
     * Возвращает поток событий для конкретного проекта.
     */
    public Flux<AgentCollaborationEvent> subscribeToProjectEvents(UUID projectId) {
        return eventSink.asFlux()
                .filter(event -> projectId.equals(event.getProjectId()));
    }

    /**
     * Возвращает поток событий для конкретного тест-кейса.
     */
    public Flux<AgentCollaborationEvent> subscribeToTestCaseEvents(UUID testCaseId) {
        return eventSink.asFlux()
                .filter(event -> testCaseId.equals(event.getTestCaseId()));
    }

    /**
     * Возвращает поток событий для конкретного агента.
     */
    public Flux<AgentCollaborationEvent> subscribeToAgentEvents(String agentName) {
        return eventSink.asFlux()
                .filter(event -> agentName.equals(event.getAgentName()) ||
                        agentName.equals(event.getTargetAgent()));
    }

    // ==================== Private Methods ====================

    private Mono<AgentCollaborationEvent> saveTimelineEvent(AgentCollaborationEvent event) {
        CollaborationTimeline timeline = new CollaborationTimeline();
        // Не устанавливаем ID - пусть база данных сгенерирует его автоматически
        timeline.setTestCaseId(event.getTestCaseId());
        timeline.setProjectId(event.getProjectId());
        timeline.setAgentName(event.getAgentName());
        timeline.setEventType(mapEventType(event.getEventType()).name());
        timeline.setEventData(event.getData()); // Передаём Map напрямую, конвертер обработает
        timeline.setDescription(event.getDescription());
        timeline.setRelatedAgent(event.getTargetAgent());
        timeline.setIsAiGenerated(true);
        timeline.setCreatedAt(event.getTimestamp());

        return timelineRepository.save(timeline)
                .doOnNext(saved -> event.setEventId(saved.getId()))
                .map(saved -> event);
    }

    private Mono<AgentNotification> createNotification(
            AgentCollaborationEvent event,
            String targetAgent,
            AgentNotification.NotificationType notificationType,
            String title,
            String message) {

        AgentNotification notification = new AgentNotification();
        // Не устанавливаем ID - пусть база данных сгенерирует его автоматически
        notification.setAgentName(targetAgent);
        notification.setTestCaseId(event.getTestCaseId());
        notification.setProjectId(event.getProjectId());
        notification.setNotificationType(notificationType.name());
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setPriority(AgentNotification.Priority.NORMAL.name());
        notification.setStatus(AgentNotification.Status.PENDING.name());
        notification.setContext(event.getData()); // Передаём Map напрямую, конвертер обработает
        notification.setCreatedAt(OffsetDateTime.now());

        return notificationRepository.save(notification);
    }

    private CollaborationTimeline.EventType mapEventType(EventType eventType) {
        return switch (eventType) {
            case AGENT_STARTED -> CollaborationTimeline.EventType.CREATED;
            case AGENT_PROGRESS -> CollaborationTimeline.EventType.UPDATED;
            case AGENT_COMPLETED -> CollaborationTimeline.EventType.COMPLETED;
            case AGENT_FAILED -> CollaborationTimeline.EventType.BLOCKED;
            case DELEGATION_CREATED -> CollaborationTimeline.EventType.DELEGATED;
            case DELEGATION_ACCEPTED, DELEGATION_REJECTED -> CollaborationTimeline.EventType.STATUS_CHANGED;
            case WORKFLOW_PENDING -> CollaborationTimeline.EventType.REVIEWED;
            case WORKFLOW_APPROVED -> CollaborationTimeline.EventType.APPROVED;
            case WORKFLOW_REJECTED -> CollaborationTimeline.EventType.REJECTED;
            case NOTIFICATION_CREATED -> CollaborationTimeline.EventType.MENTIONED;
            case TEST_CASE_UPDATED -> CollaborationTimeline.EventType.UPDATED;
        };
    }

    // ==================== Event Builder ====================

    /**
     * Строитель для создания событий совместной работы.
     */
    public static class EventBuilder {
        private final AgentCollaborationEvent event = new AgentCollaborationEvent();

        public EventBuilder eventType(EventType eventType) {
            event.setEventType(eventType);
            return this;
        }

        public EventBuilder agentName(String agentName) {
            event.setAgentName(agentName);
            return this;
        }

        public EventBuilder targetAgent(String targetAgent) {
            event.setTargetAgent(targetAgent);
            return this;
        }

        public EventBuilder testCaseId(UUID testCaseId) {
            event.setTestCaseId(testCaseId);
            return this;
        }

        public EventBuilder projectId(UUID projectId) {
            event.setProjectId(projectId);
            return this;
        }

        public EventBuilder description(String description) {
            event.setDescription(description);
            return this;
        }

        public EventBuilder data(Map<String, Object> data) {
            event.setData(data);
            return this;
        }

        public EventBuilder progress(int progress) {
            if (event.getData() == null) {
                event.setData(new HashMap<>());
            }
            event.getData().put("progress", progress);
            return this;
        }

        public EventBuilder result(Object result) {
            if (event.getData() == null) {
                event.setData(new HashMap<>());
            }
            event.getData().put("result", result);
            return this;
        }

        public EventBuilder error(String error) {
            if (event.getData() == null) {
                event.setData(new HashMap<>());
            }
            event.getData().put("error", error);
            return this;
        }

        public AgentCollaborationEvent build() {
            if (event.getEventType() == null) {
                throw new IllegalStateException("EventType is required");
            }
            if (event.getAgentName() == null) {
                throw new IllegalStateException("AgentName is required");
            }
            return event;
        }
    }

    public EventBuilder eventBuilder() {
        return new EventBuilder();
    }

    // ==================== Event DTO ====================

    /**
     * DTO для события совместной работы агентов.
     */
    @lombok.Data
    public static class AgentCollaborationEvent {
        private UUID eventId;
        private EventType eventType;
        private String agentName;
        private String targetAgent;
        private UUID testCaseId;
        private UUID projectId;
        private String description;
        private Map<String, Object> data;
        private OffsetDateTime timestamp;
    }
}
