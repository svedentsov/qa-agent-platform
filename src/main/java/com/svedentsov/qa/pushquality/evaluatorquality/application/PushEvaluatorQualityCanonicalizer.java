package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Canonical JSON and SHA-256 contract for immutable evidence snapshots. */
public final class PushEvaluatorQualityCanonicalizer {

    public static final String VERSION = "push-evaluator-quality-canonical-json-v1";
    private final ObjectMapper mapper;

    public PushEvaluatorQualityCanonicalizer(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .configure(SerializationFeature.WRITE_BIGDECIMAL_AS_PLAIN, true);
    }

    public String canonicalJson(Object value) {
        JsonNode tree = mapper.valueToTree(value);
        JsonNode canonical = canonicalize(tree);
        try {
            return mapper.writeValueAsString(canonical);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                "cannot canonicalize evaluator-quality snapshot", exception
            );
        }
    }

    public String sha256(Object value) {
        byte[] bytes = canonicalJson(value).getBytes(StandardCharsets.UTF_8);
        try {
            return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private JsonNode canonicalize(JsonNode node) {
        if (node == null || node.isNull() || node.isBoolean()) return node;
        if (node.isTextual()) {
            return TextNode.valueOf(Normalizer.normalize(
                node.textValue(), Normalizer.Form.NFC
            ));
        }
        if (node.isNumber()) {
            BigDecimal normalized = node.decimalValue().stripTrailingZeros();
            if (normalized.scale() < 0) normalized = normalized.setScale(0);
            return DecimalNode.valueOf(normalized);
        }
        if (node.isArray()) {
            ArrayNode result = mapper.createArrayNode();
            node.forEach(child -> result.add(canonicalize(child)));
            return result;
        }
        if (node.isObject()) {
            ObjectNode result = mapper.createObjectNode();
            List<Map.Entry<String, JsonNode>> fields = new ArrayList<>();
            node.fields().forEachRemaining(fields::add);
            fields.sort(Comparator.comparing(entry -> Normalizer.normalize(
                entry.getKey(), Normalizer.Form.NFC
            )));
            for (Map.Entry<String, JsonNode> field : fields) {
                String key = Normalizer.normalize(
                    field.getKey(), Normalizer.Form.NFC
                );
                result.set(key, canonicalize(field.getValue()));
            }
            return result;
        }
        throw new IllegalArgumentException(
            "unsupported canonical JSON node: " + node.getNodeType()
        );
    }
}
