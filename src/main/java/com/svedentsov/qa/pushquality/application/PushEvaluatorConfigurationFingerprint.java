package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;

/** Named, versioned source-free identity. Not a task-input cache key. */
final class PushEvaluatorConfigurationFingerprint {
    private PushEvaluatorConfigurationFingerprint() { }

    static String digest(ObjectMapper mapper, Map<String, Object> fields) {
        JsonNode canonical = canonical(mapper.valueToTree(fields), "");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static JsonNode canonical(JsonNode source, String field) {
        if (source.isObject()) {
            ObjectNode target = ((ObjectNode) source).objectNode();
            var keys = new ArrayList<String>();
            source.fieldNames().forEachRemaining(keys::add);
            keys.sort(String::compareTo);
            keys.forEach(key -> target.set(key, canonical(source.get(key), key)));
            return target;
        }
        if (source.isArray()) {
            ArrayNode target = ((ArrayNode) source).arrayNode();
            var values = new ArrayList<JsonNode>();
            source.forEach(value -> values.add(canonical(value, "")));
            // This runtime field is a Set. Input/rubric/condition array order is semantic.
            if (field.equals("allowedOutcomes")) {
                values.sort(Comparator.comparing(JsonNode::asText));
            }
            values.forEach(target::add);
            return target;
        }
        if (source.isFloatingPointNumber()) {
            var number = source.decimalValue().stripTrailingZeros();
            return DecimalNode.valueOf(number.scale() < 0 ? number.setScale(0) : number);
        }
        return source;
    }
}
