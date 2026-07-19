package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Recomputes the immutable identity of a stored trajectory without trusting its hash column. */
public final class AgentRuntimeTrajectoryIntegrity {

    private AgentRuntimeTrajectoryIntegrity() {
    }

    public static String hash(AgentRuntimeTrajectory trajectory, ObjectMapper objectMapper) {
        if (trajectory == null || objectMapper == null) {
            throw new IllegalArgumentException("Нужны траектория и JSON-кодек");
        }
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", trajectory.getId());
        value.put("sessionId", trajectory.getSessionId());
        value.put("userMessageId", trajectory.getUserMessageId());
        value.put("assistantMessageId", trajectory.getAssistantMessageId());
        value.put("taskId", trajectory.getTaskId());
        value.put("interactionMode", trajectory.getInteractionMode());
        value.put("status", trajectory.getStatus());
        value.put("eventCount", trajectory.getEventCount());
        value.put("finalEvent", trajectory.getFinalEvent());
        value.put("containsError", trajectory.isContainsError());
        value.put("userContentHash", trajectory.getUserContentHash());
        value.put("assistantContentHash", trajectory.getAssistantContentHash());
        value.put("traceJson", json(trajectory.getTraceJson()));
        value.put("replayFixtureJson", json(trajectory.getReplayFixtureJson()));
        value.put("evalSummaryJson", json(trajectory.getEvalSummaryJson()));
        value.put("executionProvenance", trajectory.getExecutionProvenance());
        value.put("createdAt", trajectory.getCreatedAt() == null ? null : trajectory.getCreatedAt().toString());
        try {
            ObjectMapper canonicalMapper = objectMapper.copy()
                    .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            byte[] canonical = canonicalMapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("не удалось сериализовать данные целостности траектории", error);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 недоступен", impossible);
        }
    }

    public static boolean verified(AgentRuntimeTrajectory trajectory, ObjectMapper objectMapper) {
        return trajectory != null
                && "VERIFIED".equals(trajectory.getIntegrityStatus())
                && !Boolean.TRUE.equals(trajectory.getExcludedFromLearning())
                && validHash(trajectory, objectMapper);
    }

    public static boolean validHash(AgentRuntimeTrajectory trajectory, ObjectMapper objectMapper) {
        return trajectory != null
                && constantTimeEquals(hash(trajectory, objectMapper), trajectory.getIntegrityHash());
    }

    private static String json(io.r2dbc.postgresql.codec.Json value) {
        return value == null ? "" : value.asString();
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return expected != null
                && actual != null
                && MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                actual.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
}
