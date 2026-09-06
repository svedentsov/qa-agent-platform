package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.DecimalNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeSet;

/** Canonical persistence for diagnostic material. Only declared Set fields are reordered. */
final class PushEvaluatorTestJson {
    private PushEvaluatorTestJson() { }
    static String write(ObjectMapper mapper, Object value) {
        try { return canonical(mapper, mapper.valueToTree(value), null).toString(); }
        catch (Exception invalid) { throw new IllegalStateException("TEST_OPERATIONAL_CONTEXT_INVALID"); }
    }
    private static JsonNode canonical(ObjectMapper mapper, JsonNode node, String field) {
        if (node.isObject()) {
            var result=mapper.createObjectNode();
            var keys=new TreeSet<String>(); node.fieldNames().forEachRemaining(keys::add);
            keys.forEach(key->result.set(key,canonical(mapper,node.get(key),key)));
            return result;
        }
        if (node.isArray()) {
            var result=mapper.createArrayNode();
            if ("allowedOutcomes".equals(field)) {
                java.util.stream.StreamSupport.stream(node.spliterator(),false).map(JsonNode::asText).sorted().forEach(result::add);
            } else node.forEach(value->result.add(canonical(mapper,value,null)));
            return result;
        }
        if (node.isFloatingPointNumber()) {
            var number=node.decimalValue().stripTrailingZeros();
            return DecimalNode.valueOf(number.scale()<0?number.setScale(0):number);
        }
        return node;
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException("TEST_FINGERPRINT_UNAVAILABLE"); }
    }
}
