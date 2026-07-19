package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class AuditCanonicalJson {

    private final ObjectMapper objectMapper;

    public AuditCanonicalJson(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper.copy();
    }

    public byte[] bytes(Object value) {
        try {
            JsonNode tree = objectMapper.valueToTree(value);
            return objectMapper.writeValueAsBytes(sort(tree));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize canonical Audit JSON", exception);
        }
    }

    public String string(Object value) {
        return new String(bytes(value), StandardCharsets.UTF_8);
    }

    public String integrityHash(AuditEventEnvelope envelope) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(integrityBytes(envelope)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    public String integrityPayload(AuditEventEnvelope envelope) {
        return new String(integrityBytes(envelope), StandardCharsets.UTF_8);
    }

    private byte[] integrityBytes(AuditEventEnvelope envelope) {
        ObjectNode tree = objectMapper.valueToTree(envelope);
        tree.remove("integrityHash");
        return bytes(tree);
    }

    private JsonNode sort(JsonNode node) {
        if (node == null || node.isNull() || node.isValueNode()) {
            return node;
        }
        if (node.isArray()) {
            ArrayNode result = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> result.add(sort(item)));
            return result;
        }
        ObjectNode result = JsonNodeFactory.instance.objectNode();
        List<Map.Entry<String, JsonNode>> fields = new ArrayList<>(node.properties());
        fields.stream()
                .sorted(Comparator.comparing(Map.Entry::getKey))
                .forEach(entry -> result.set(entry.getKey(), sort(entry.getValue())));
        return result;
    }
}
