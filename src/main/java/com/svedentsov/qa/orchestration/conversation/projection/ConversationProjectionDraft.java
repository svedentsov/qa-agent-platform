package com.svedentsov.qa.orchestration.conversation.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

record ConversationProjectionDraft(
        String eventKey,
        ConversationProjectionEventType eventType,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID userMessageId,
        UUID assistantMessageId,
        UUID taskId,
        String payloadJson,
        Instant availableAt,
        int maxAttempts
) {
    private static final int DEFAULT_MAX_ATTEMPTS = 8;
    private static final ObjectMapper PAYLOAD_MAPPER = new ObjectMapper();

    public ConversationProjectionDraft {
        eventKey = Objects.requireNonNull(eventKey, "eventKey").trim();
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(turnId, "turnId");
        Objects.requireNonNull(userMessageId, "userMessageId");
        payloadJson = Objects.requireNonNull(payloadJson, "payloadJson").trim();
        Objects.requireNonNull(availableAt, "availableAt");
        if (eventKey.isEmpty() || payloadJson.isEmpty()) {
            throw new IllegalArgumentException("eventKey and payloadJson must not be blank");
        }
        if ((eventType == ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1)
                != (assistantMessageId != null)) {
            throw new IllegalArgumentException("assistantMessageId must match the projection event type");
        }
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
    }

    public static ConversationProjectionDraft userAccepted(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            Instant availableAt
    ) {
        Map<String, Object> payload = envelope(
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                sessionId,
                branchId,
                turnId,
                turnId,
                null,
                taskId);
        return new ConversationProjectionDraft(
                "USER_TURN_ACCEPTED_V1:" + turnId,
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                sessionId,
                branchId,
                turnId,
                turnId,
                null,
                taskId,
                json(payload),
                availableAt,
                DEFAULT_MAX_ATTEMPTS);
    }

    public static ConversationProjectionDraft assistantCommitted(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID assistantMessageId,
            UUID taskId,
            String outcome,
            String evidenceManifestHash,
            Instant availableAt
    ) {
        Map<String, Object> payload = envelope(
                ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
                sessionId,
                branchId,
                turnId,
                turnId,
                assistantMessageId,
                taskId);
        if (outcome != null && !outcome.isBlank()) {
            payload.put("outcome", outcome.trim());
        }
        if (evidenceManifestHash != null && !evidenceManifestHash.isBlank()) {
            payload.put("evidenceManifestHash", evidenceManifestHash.trim());
        }
        return new ConversationProjectionDraft(
                "ASSISTANT_TURN_COMMITTED_V1:" + assistantMessageId,
                ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
                sessionId,
                branchId,
                turnId,
                turnId,
                assistantMessageId,
                taskId,
                json(payload),
                availableAt,
                DEFAULT_MAX_ATTEMPTS);
    }

    private static Map<String, Object> envelope(
            ConversationProjectionEventType eventType,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", 1);
        payload.put("eventType", eventType.name());
        payload.put("sessionId", sessionId);
        payload.put("branchId", branchId);
        payload.put("turnId", turnId);
        payload.put("userMessageId", userMessageId);
        if (assistantMessageId != null) {
            payload.put("assistantMessageId", assistantMessageId);
        }
        if (taskId != null) {
            payload.put("taskId", taskId);
        }
        return payload;
    }

    private static String json(Map<String, Object> payload) {
        try {
            return PAYLOAD_MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Conversation projection payload serialization failed", error);
        }
    }
}
