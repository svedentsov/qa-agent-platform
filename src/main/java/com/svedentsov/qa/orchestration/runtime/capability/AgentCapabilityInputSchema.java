package com.svedentsov.qa.orchestration.runtime.capability;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable full input schema loaded for one exact capability before execution.
 */
public record AgentCapabilityInputSchema(
        String capabilityName,
        AgentCapabilityType capabilityType,
        Map<String, Object> schema,
        List<String> requiredFields,
        String fingerprint
) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public AgentCapabilityInputSchema {
        capabilityName = capabilityName == null ? "" : capabilityName.trim();
        capabilityType = capabilityType == null ? AgentCapabilityType.RUNTIME_ACTION : capabilityType;
        schema = AgentRuntimeImmutableMaps.copyNestedNullableValues(schema);
        requiredFields = List.copyOf(requiredFields == null ? List.of() : requiredFields);
        fingerprint = fingerprint == null ? "" : fingerprint;
    }

    public static AgentCapabilityInputSchema from(AgentCapability capability) {
        if (capability == null) {
            throw new IllegalArgumentException("Capability is required to load an input schema");
        }
        Map<String, Object> contract = contract(capability.metadata());
        Map<String, Object> rawSchema = inputSchema(contract);
        List<String> required = requiredFields(contract, rawSchema);
        Map<String, Object> normalizedSchema = normalizedSchema(rawSchema, required);

        Map<String, Object> fingerprintPayload = new LinkedHashMap<>();
        fingerprintPayload.put("name", capability.name());
        fingerprintPayload.put("type", capability.type().name());
        fingerprintPayload.put("schema", normalizedSchema);
        fingerprintPayload.put("requiredFields", required);
        return new AgentCapabilityInputSchema(
                capability.name(),
                capability.type(),
                normalizedSchema,
                required,
                sha256(json(fingerprintPayload))
        );
    }

    public Map<String, Object> traceSummary() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("capabilityName", capabilityName);
        result.put("capabilityType", capabilityType.name());
        result.put("schemaFingerprint", fingerprint);
        result.put("schemaLoadedBeforeExecute", true);
        result.put("requiredFields", requiredFields);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    public Map<String, Object> describeDetails() {
        Map<String, Object> result = new LinkedHashMap<>(traceSummary());
        result.put("inputSchema", schema);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static Map<String, Object> contract(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Object raw = metadata.get("contract");
        return raw instanceof Map<?, ?> map ? stringKeyMap(map) : Map.of();
    }

    private static Map<String, Object> inputSchema(Map<String, Object> contract) {
        Object nested = contract.get("inputSchema");
        if (nested instanceof Map<?, ?> map) {
            return stringKeyMap(map);
        }
        nested = contract.get("parameters");
        if (nested instanceof Map<?, ?> map) {
            return stringKeyMap(map);
        }
        if (contract.containsKey("type") || contract.containsKey("properties") || contract.containsKey("required")) {
            return contract;
        }
        return Map.of();
    }

    private static Map<String, Object> normalizedSchema(Map<String, Object> rawSchema, List<String> required) {
        Map<String, Object> result = new TreeMap<>();
        if (rawSchema != null) {
            rawSchema.forEach((key, value) -> result.put(key, canonicalValue(value)));
        }
        result.putIfAbsent("type", "object");
        result.putIfAbsent("properties", Map.of());
        result.put("required", required);
        result.putIfAbsent("additionalProperties", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(new LinkedHashMap<>(result));
    }

    private static List<String> requiredFields(Map<String, Object> contract, Map<String, Object> inputSchema) {
        List<String> result = new ArrayList<>();
        addRequired(result, inputSchema.get("required"));
        addRequired(result, contract.get("requiredFields"));
        addRequired(result, contract.get("required"));
        return result.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private static void addRequired(List<String> target, Object raw) {
        if (raw instanceof Collection<?> collection) {
            collection.stream()
                    .filter(value -> value != null && !value.toString().isBlank())
                    .map(Object::toString)
                    .forEach(target::add);
        } else if (raw instanceof String text) {
            for (String item : text.split(",")) {
                if (!item.isBlank()) {
                    target.add(item);
                }
            }
        }
    }

    private static Map<String, Object> stringKeyMap(Map<?, ?> source) {
        Map<String, Object> result = new TreeMap<>();
        source.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), canonicalValue(value));
            }
        });
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(new LinkedHashMap<>(result));
    }

    private static Object canonicalValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return stringKeyMap(map);
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(AgentCapabilityInputSchema::canonicalValue).toList();
        }
        if (value != null && value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            List<Object> items = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                items.add(canonicalValue(java.lang.reflect.Array.get(value, index)));
            }
            return List.copyOf(items);
        }
        return value;
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize capability input schema", error);
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
