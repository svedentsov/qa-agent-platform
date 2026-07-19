package com.svedentsov.qa.tms.agent.api.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.tms.agent.domain.entity.AgentActivityLog;
import com.svedentsov.qa.tms.agent.service.AgentActivityService;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService.AgentCollaborationEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

/** Streams real-time agent collaboration events to an authorized browser session. */
@Slf4j
@Component("agentCollaborationWebSocketHandler")
@RequiredArgsConstructor
public class AgentCollaborationWebSocketHandler implements WebSocketHandler {

    private static final int MAX_QUERY_LENGTH = 2_048;
    private static final int MAX_AGENT_NAME_LENGTH = 100;
    private static final Set<String> SUPPORTED_QUERY_PARAMETERS = Set.of(
            "projectId", "testCaseId", "agentName"
    );

    private final AgentCollaborationEventService eventService;
    private final AgentActivityService activityService;
    private final ObjectMapper objectMapper;
    private final BackgroundAuthorizationService authorizations;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        log.info("New agent collaboration WebSocket connection: {}", session.getId());

        return Mono.fromCallable(() -> parseQueryParams(session.getHandshakeInfo().getUri()))
                .flatMap(params -> authorizations.captureLease(
                                IamPermissionCatalog.PLATFORM_USE,
                                params.resourceScope()
                        )
                        .flatMap(lease -> runAuthorizedSession(session, lease, params)))
                .onErrorResume(StaleBackgroundAuthorizationException.class,
                        ignored -> session.close(CloseStatus.POLICY_VIOLATION))
                .onErrorResume(WebSocketPolicyViolation.class,
                        ignored -> session.close(CloseStatus.POLICY_VIOLATION));
    }

    private Mono<Void> runAuthorizedSession(
            WebSocketSession session,
            BackgroundAuthorizationLease lease,
            SubscriptionParams params
    ) {
        return Mono.usingWhen(
                startActivity(lease, params),
                activity -> session.send(authorizations.authorizeStreamingSideEffect(
                        lease,
                        () -> eventFlux(params)
                                .map(this::serializeEvent)
                                .map(session::textMessage)
                )),
                this::endActivity,
                (activity, ignored) -> endActivity(activity),
                this::endActivity
        );
    }

    private Mono<ActivityHandle> startActivity(
            BackgroundAuthorizationLease lease,
            SubscriptionParams params
    ) {
        if (params.subscriptionType() != SubscriptionType.AGENT) {
            return Mono.just(ActivityHandle.NONE);
        }
        return authorizations.authorizeSideEffect(
                        lease,
                        () -> activityService.startActivity(
                                params.agentName(),
                                null,
                                null,
                                AgentActivityLog.ActivityType.VIEWING,
                                null
                        )
                )
                .map(activity -> new ActivityHandle(activity.getId()))
                .defaultIfEmpty(ActivityHandle.NONE);
    }

    private Mono<Void> endActivity(ActivityHandle activity) {
        if (activity.activityId() == null) {
            return Mono.empty();
        }
        return activityService.endActivity(activity.activityId()).then();
    }

    private Flux<AgentCollaborationEvent> eventFlux(SubscriptionParams params) {
        return switch (params.subscriptionType()) {
            case PROJECT -> eventService.subscribeToProjectEvents(params.projectId());
            case TEST_CASE -> eventService.subscribeToTestCaseEvents(params.testCaseId());
            case AGENT -> eventService.subscribeToAgentEvents(params.agentName());
            case ALL -> eventService.subscribeToEvents();
        };
    }

    private String serializeEvent(AgentCollaborationEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException serializationFailure) {
            log.error("Could not serialize collaboration WebSocket event", serializationFailure);
            return "{\"eventType\":\"ERROR\",\"message\":\"Serialization failed\"}";
        }
    }

    private SubscriptionParams parseQueryParams(URI uri) {
        try {
            String rawQuery = uri.getRawQuery();
            if (rawQuery == null || rawQuery.isBlank()) {
                return SubscriptionParams.all();
            }
            if (rawQuery.length() > MAX_QUERY_LENGTH) {
                throw new WebSocketPolicyViolation("WebSocket query is too long");
            }

            MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(uri)
                    .build()
                    .getQueryParams();
            if (!SUPPORTED_QUERY_PARAMETERS.containsAll(query.keySet())) {
                throw new WebSocketPolicyViolation("Unsupported WebSocket query parameter");
            }
            long selectors = SUPPORTED_QUERY_PARAMETERS.stream().filter(query::containsKey).count();
            if (selectors != 1) {
                throw new WebSocketPolicyViolation("Exactly one WebSocket subscription selector is allowed");
            }

            if (query.containsKey("projectId")) {
                return SubscriptionParams.project(parseUuid(singleValue(query, "projectId")));
            }
            if (query.containsKey("testCaseId")) {
                return SubscriptionParams.testCase(parseUuid(singleValue(query, "testCaseId")));
            }
            return SubscriptionParams.agent(normalizeAgentName(singleValue(query, "agentName")));
        } catch (WebSocketPolicyViolation policyViolation) {
            throw policyViolation;
        } catch (RuntimeException invalidQuery) {
            throw new WebSocketPolicyViolation("Invalid WebSocket query", invalidQuery);
        }
    }

    private String singleValue(MultiValueMap<String, String> query, String name) {
        if (query.get(name) == null || query.get(name).size() != 1) {
            throw new WebSocketPolicyViolation("Duplicate WebSocket query parameter");
        }
        String value = query.getFirst(name);
        if (value == null || value.isBlank()) {
            throw new WebSocketPolicyViolation("WebSocket query value is required");
        }
        return UriUtils.decode(value, StandardCharsets.UTF_8);
    }

    private UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalidUuid) {
            throw new WebSocketPolicyViolation("Invalid WebSocket resource identifier", invalidUuid);
        }
    }

    private String normalizeAgentName(String value) {
        String normalized = value.trim();
        if (normalized.length() > MAX_AGENT_NAME_LENGTH
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new WebSocketPolicyViolation("Invalid WebSocket agent name");
        }
        return normalized;
    }

    private enum SubscriptionType {
        ALL, PROJECT, TEST_CASE, AGENT
    }

    private record SubscriptionParams(
            SubscriptionType subscriptionType,
            UUID projectId,
            UUID testCaseId,
            String agentName
    ) {
        private static SubscriptionParams all() {
            return new SubscriptionParams(SubscriptionType.ALL, null, null, null);
        }

        private static SubscriptionParams project(UUID projectId) {
            return new SubscriptionParams(SubscriptionType.PROJECT, projectId, null, null);
        }

        private static SubscriptionParams testCase(UUID testCaseId) {
            return new SubscriptionParams(SubscriptionType.TEST_CASE, null, testCaseId, null);
        }

        private static SubscriptionParams agent(String agentName) {
            return new SubscriptionParams(SubscriptionType.AGENT, null, null, agentName);
        }

        private AuthorizationResourceScope resourceScope() {
            String coordinate = switch (subscriptionType) {
                case PROJECT -> "websocket:collaboration:project:" + projectId;
                case TEST_CASE -> "websocket:collaboration:test-case:" + testCaseId;
                case AGENT -> "websocket:collaboration:agent";
                case ALL -> "websocket:collaboration:all";
            };
            // The current IAM MVP is instance-wide. A project/tenant scope must remain fail-closed
            // until durable membership is introduced, so these selectors are resource coordinates only.
            return AuthorizationResourceScope.instance(coordinate);
        }
    }

    private record ActivityHandle(UUID activityId) {
        private static final ActivityHandle NONE = new ActivityHandle(null);
    }

    private static final class WebSocketPolicyViolation extends RuntimeException {
        private WebSocketPolicyViolation(String message) {
            super(message);
        }

        private WebSocketPolicyViolation(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
