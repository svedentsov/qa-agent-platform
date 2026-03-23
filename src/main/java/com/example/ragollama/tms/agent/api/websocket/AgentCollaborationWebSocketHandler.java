package com.example.ragollama.tms.agent.api.websocket;

import com.example.ragollama.tms.agent.application.service.AgentActivityService;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService.AgentCollaborationEvent;
import com.example.ragollama.tms.agent.domain.entity.AgentActivityLog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * WebSocket handler для real-time событий совместной работы агентов.
 * Позволяет подписываться на события агентов, проектов и тест-кейсов.
 */
@Slf4j
@Component("agentCollaborationWebSocketHandler")
@RequiredArgsConstructor
public class AgentCollaborationWebSocketHandler implements WebSocketHandler {

    private final AgentCollaborationEventService eventService;
    private final AgentActivityService activityService;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        log.info("Новое WebSocket-соединение для совместной работы агентов: {}", session.getId());

        // Парсим query параметры для фильтрации
        String query = session.getHandshakeInfo().getUri().getQuery();
        SubscriptionParams params = parseQueryParams(query);

        // Начинаем отслеживание активности агента
        Mono<AgentActivityLog> startActivity = Mono.empty();
        if (params.agentName != null) {
            startActivity = activityService.startActivity(
                    params.agentName,
                    params.testCaseId,
                    params.projectId,
                    AgentActivityLog.ActivityType.VIEWING,
                    null
            ).doOnNext(activity -> 
                    log.debug("Started activity tracking for agent: {}", params.agentName));
        }

        // Выбираем поток в зависимости от параметров
        var eventFlux = switch (params.subscriptionType) {
            case PROJECT -> eventService.subscribeToProjectEvents(params.projectId);
            case TEST_CASE -> eventService.subscribeToTestCaseEvents(params.testCaseId);
            case AGENT -> eventService.subscribeToAgentEvents(params.agentName);
            case ALL -> eventService.subscribeToEvents();
        };

        // Завершаем активность при закрытии сессии
        Mono<Void> endActivity = Mono.empty();
        if (params.agentName != null && params.testCaseId != null) {
            endActivity = activityService.endActivityByAgentAndTestCase(params.agentName, params.testCaseId)
                    .doOnTerminate(() -> 
                            log.debug("Ended activity tracking for agent: {}", params.agentName));
        }

        return startActivity
                .then(session.send(eventFlux
                        .map(this::serializeEvent)
                        .map(session::textMessage)
                ))
                .then(endActivity);
    }

    private String serializeEvent(AgentCollaborationEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать событие: {}", event, e);
            return "{\"eventType\":\"ERROR\", \"message\":\"Serialization failed\"}";
        }
    }

    private SubscriptionParams parseQueryParams(String query) {
        SubscriptionParams params = new SubscriptionParams();

        if (query == null || query.isEmpty()) {
            params.subscriptionType = SubscriptionType.ALL;
            return params;
        }

        for (String param : query.split("&")) {
            String[] keyValue = param.split("=", 2);
            if (keyValue.length == 2) {
                String key = keyValue[0];
                String value = keyValue[1];

                switch (key) {
                    case "projectId" -> {
                        params.projectId = UUID.fromString(value);
                        params.subscriptionType = SubscriptionType.PROJECT;
                    }
                    case "testCaseId" -> {
                        params.testCaseId = UUID.fromString(value);
                        params.subscriptionType = SubscriptionType.TEST_CASE;
                    }
                    case "agentName" -> {
                        params.agentName = value;
                        params.subscriptionType = SubscriptionType.AGENT;
                    }
                }
            }
        }

        return params;
    }

    private enum SubscriptionType {
        ALL, PROJECT, TEST_CASE, AGENT
    }

    private static class SubscriptionParams {
        SubscriptionType subscriptionType = SubscriptionType.ALL;
        UUID projectId;
        UUID testCaseId;
        String agentName;
    }
}
