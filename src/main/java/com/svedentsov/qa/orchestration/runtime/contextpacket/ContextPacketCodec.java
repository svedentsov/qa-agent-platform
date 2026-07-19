package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.lang.reflect.Array;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Strict, deterministic wire and persistence codec for signed ContextPackets. */
final class ContextPacketCodec {

    static final int MAX_PACKET_BYTES = 262_144;
    static final int MAX_DEPTH = 24;
    static final int MAX_CONTAINER_WIDTH = 256;
    static final int MAX_NODES = 4_096;
    static final int MAX_STRING_CHARS = 131_072;

    private final ObjectMapper mapper;
    private final ContextPacketCompatibilityMapper compatibility = new ContextPacketCompatibilityMapper();

    ContextPacketCodec(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy()
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
        this.mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(MAX_DEPTH)
                .maxStringLength(MAX_STRING_CHARS)
                .maxNumberLength(64)
                .build());
    }

    AgentContextPacket parse(Object raw) {
        if (raw instanceof AgentContextPacket packet) {
            return packet;
        }
        try {
            JsonNode tree;
            if (raw instanceof String json) {
                requirePacketBytes(json.getBytes(StandardCharsets.UTF_8).length);
                tree = mapper.readTree(json);
            } else {
                validateRawShape(raw, 0, new ShapeBudget(), new IdentityHashMap<>());
                tree = mapper.valueToTree(raw);
            }
            validateTree(tree, 0, new int[]{0});
            if (!(tree instanceof ObjectNode object)) {
                throw new IllegalArgumentException("ContextPacket must be a JSON object");
            }
            ObjectNode normalized = compatibility.normalize(object);
            AgentContextPacket packet = mapper.treeToValue(normalized, AgentContextPacket.class);
            JsonNode roundTrip = mapper.valueToTree(packet);
            if (!MessageDigest.isEqual(canonicalBytes(normalized), canonicalBytes(roundTrip))) {
                throw new IllegalArgumentException(
                        "ContextPacket content is incomplete or non-canonical; mismatched fields: "
                                + mismatchedFields(normalized, roundTrip));
            }
            return packet;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "ContextPacket cannot be decoded strictly", error);
        }
    }

    private String mismatchedFields(ObjectNode expected, JsonNode actual) {
        java.util.List<String> paths = new java.util.ArrayList<>();
        collectMismatches(expected, actual, "", paths);
        return paths.stream().limit(16).collect(java.util.stream.Collectors.joining(","));
    }

    private void collectMismatches(JsonNode expected, JsonNode actual, String path, java.util.List<String> result) {
        if (result.size() >= 16 || Objects.equals(expected, actual)) {
            return;
        }
        if (expected != null && actual != null && expected.isObject() && actual.isObject()) {
            java.util.Set<String> fields = new java.util.TreeSet<>();
            expected.fieldNames().forEachRemaining(fields::add);
            actual.fieldNames().forEachRemaining(fields::add);
            fields.forEach(field -> collectMismatches(
                    expected.get(field), actual.get(field), path.isEmpty() ? field : path + "." + field, result));
            return;
        }
        if (expected != null && actual != null && expected.isArray() && actual.isArray()
                && expected.size() == actual.size()) {
            for (int index = 0; index < expected.size() && result.size() < 16; index++) {
                collectMismatches(expected.get(index), actual.get(index), path + "[" + index + "]", result);
            }
            return;
        }
        result.add(path.isEmpty() ? "<root>" : path);
    }

    AgentDurableContextPacketSnapshot snapshot(AgentContextPacket packet) {
        AgentContextPacket value = Objects.requireNonNull(packet, "packet");
        String json = canonicalJson(value);
        return new AgentDurableContextPacketSnapshot(
                json,
                sha256(json.getBytes(StandardCharsets.UTF_8)),
                value.keyId(),
                value.schemaVersion(),
                value.expiresAt()
        );
    }

    AgentContextPacket readSnapshot(AgentDurableContextPacketSnapshot snapshot) {
        AgentDurableContextPacketSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        String actualDigest = sha256(value.canonicalJson().getBytes(StandardCharsets.UTF_8));
        if (!constantTimeEquals(actualDigest, value.digest())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE,
                    "Durable ContextPacket digest verification failed");
        }
        AgentContextPacket packet = parse(value.canonicalJson());
        String canonical = canonicalJson(packet);
        if (!constantTimeEquals(canonical, value.canonicalJson())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Durable ContextPacket JSON is not the canonical wire representation");
        }
        if (!value.keyId().equals(packet.keyId())
                || !value.schemaVersion().equals(packet.schemaVersion())
                || !value.expiresAt().equals(packet.expiresAt())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Durable ContextPacket identity columns do not match canonical JSON");
        }
        return packet;
    }

    byte[] canonicalUnsigned(AgentContextPacket packet) {
        ObjectNode values = mapper.valueToTree(Objects.requireNonNull(packet, "packet"));
        compatibility.prepareUnsignedCanonicalView(packet, values);
        return canonicalBytes(values);
    }

    String canonicalJson(AgentContextPacket packet) {
        ObjectNode values = mapper.valueToTree(packet);
        if (!AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion())) {
            JsonNode rawBudget = values.get("remainingBudget");
            if (rawBudget instanceof ObjectNode budget) {
                budget.remove("tokenLimitEnforced");
            }
        }
        return new String(canonicalBytes(values), StandardCharsets.UTF_8);
    }

    String approvalCheckpointDigest(Map<String, Object> persistedContext, String contextKey) {
        Map<String, Object> checkpoint = new java.util.LinkedHashMap<>(
                persistedContext == null ? Map.of() : persistedContext
        );
        checkpoint.remove(contextKey);
        return sha256(canonicalBytes(checkpoint));
    }

    byte[] canonicalBytes(Object value) {
        try {
            validateRawShape(value, 0, new ShapeBudget(), new IdentityHashMap<>());
            Object canonical = canonicalize(value);
            JsonNode tree = mapper.valueToTree(canonical);
            validateTree(tree, 0, new int[]{0});
            byte[] encoded = mapper.writeValueAsBytes(canonical);
            requirePacketBytes(encoded.length);
            return encoded;
        } catch (JsonProcessingException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "ContextPacket canonical serialization failed", error);
        } catch (IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "ContextPacket canonical content exceeds strict limits", error);
        }
    }

    Object canonicalize(Object value) {
        if (value instanceof JsonNode node) {
            return canonicalize(mapper.convertValue(node, Object.class));
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(this::canonicalize).toList();
        }
        return value;
    }

    <T> T convert(Object value, Class<T> type) {
        try {
            return mapper.convertValue(value, type);
        } catch (IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "ContextPacket nested value is invalid", error);
        }
    }

    String sha256(byte[] value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    String sha256(String value) {
        return sha256(Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8));
    }

    private boolean constantTimeEquals(String first, String second) {
        byte[] left = first == null ? new byte[0] : first.getBytes(StandardCharsets.UTF_8);
        byte[] right = second == null ? new byte[0] : second.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(left, right);
    }

    private void validateRawShape(
            Object value,
            int depth,
            ShapeBudget budget,
            IdentityHashMap<Object, Boolean> visiting
    ) {
        if (depth > MAX_DEPTH || ++budget.nodes > MAX_NODES) {
            throw new IllegalArgumentException("ContextPacket exceeds structural limits");
        }
        if (value == null || value instanceof Number || value instanceof Boolean
                || value instanceof java.time.temporal.TemporalAccessor
                || value instanceof java.util.UUID || value instanceof Enum<?>) {
            budget.bytes += 32;
            requirePacketBytes(budget.bytes);
            return;
        }
        if (value instanceof CharSequence text) {
            if (text.length() > MAX_STRING_CHARS) {
                throw new IllegalArgumentException("ContextPacket string exceeds its limit");
            }
            budget.bytes += text.toString().getBytes(StandardCharsets.UTF_8).length;
            requirePacketBytes(budget.bytes);
            return;
        }
        if (visiting.put(value, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("ContextPacket contains a cyclic object graph");
        }
        try {
            if (value instanceof Map<?, ?> map) {
                if (map.size() > MAX_CONTAINER_WIDTH) {
                    throw new IllegalArgumentException("ContextPacket object is too wide");
                }
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    validateRawShape(String.valueOf(entry.getKey()), depth + 1, budget, visiting);
                    validateRawShape(entry.getValue(), depth + 1, budget, visiting);
                }
                return;
            }
            if (value instanceof Collection<?> collection) {
                if (collection.size() > MAX_CONTAINER_WIDTH) {
                    throw new IllegalArgumentException("ContextPacket array is too wide");
                }
                for (Object item : collection) {
                    validateRawShape(item, depth + 1, budget, visiting);
                }
                return;
            }
            if (value.getClass().isArray()) {
                int length = Array.getLength(value);
                if (length > MAX_CONTAINER_WIDTH) {
                    throw new IllegalArgumentException("ContextPacket array is too wide");
                }
                for (int index = 0; index < length; index++) {
                    validateRawShape(Array.get(value, index), depth + 1, budget, visiting);
                }
                return;
            }
            // A typed record/DTO is bounded after conversion; count its estimated representation.
            budget.bytes += 64;
            requirePacketBytes(budget.bytes);
        } finally {
            visiting.remove(value);
        }
    }

    private void validateTree(JsonNode node, int depth, int[] nodes) {
        if (node == null) {
            return;
        }
        if (depth > MAX_DEPTH || ++nodes[0] > MAX_NODES) {
            throw new IllegalArgumentException("ContextPacket exceeds structural limits");
        }
        if (node.isTextual() && node.textValue().length() > MAX_STRING_CHARS) {
            throw new IllegalArgumentException("ContextPacket string exceeds its limit");
        }
        if (node.isContainerNode() && node.size() > MAX_CONTAINER_WIDTH) {
            throw new IllegalArgumentException("ContextPacket container is too wide");
        }
        node.elements().forEachRemaining(child -> validateTree(child, depth + 1, nodes));
    }

    private void requirePacketBytes(int bytes) {
        if (bytes > MAX_PACKET_BYTES) {
            throw new IllegalArgumentException("ContextPacket exceeds " + MAX_PACKET_BYTES + " bytes");
        }
    }

    private static final class ShapeBudget {
        private int nodes;
        private int bytes;
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }

    private AgentContextPacketException failure(
            AgentContextPacketFailureCode code,
            String message,
            Throwable cause
    ) {
        return new AgentContextPacketException(code, message, cause);
    }
}
