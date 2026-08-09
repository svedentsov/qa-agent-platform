package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Length-framed canonical JSON-tree digest used by private semantic contracts.
 */
final class PushSemanticCanonicalTreeDigest {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private PushSemanticCanonicalTreeDigest() {
    }

    static String digest(String domainVersion, Object value) {
        MessageDigest digest = sha256();
        update(
                digest,
                Objects.requireNonNull(domainVersion, "domainVersion")
        );
        appendNode(
                digest,
                MAPPER.valueToTree(Objects.requireNonNull(value, "value"))
        );
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void appendNode(MessageDigest digest, JsonNode node) {
        if (node == null || node.isNull()) {
            update(digest, "NULL");
            return;
        }
        if (node.isObject()) {
            update(digest, "OBJECT");
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.sort(Comparator.naturalOrder());
            update(digest, Integer.toString(names.size()));
            for (String name : names) {
                update(digest, name);
                appendNode(digest, node.get(name));
            }
            return;
        }
        if (node.isArray()) {
            update(digest, "ARRAY");
            update(digest, Integer.toString(node.size()));
            node.forEach(child -> appendNode(digest, child));
            return;
        }
        if (node.isTextual()) {
            update(digest, "STRING");
            update(digest, node.textValue());
            return;
        }
        if (node.isNumber()) {
            update(digest, "NUMBER");
            BigDecimal number = node.decimalValue().stripTrailingZeros();
            update(
                    digest,
                    number.signum() == 0 ? "0" : number.toPlainString()
            );
            return;
        }
        if (node.isBoolean()) {
            update(digest, "BOOLEAN");
            update(digest, Boolean.toString(node.booleanValue()));
            return;
        }
        throw new IllegalArgumentException(
                "unsupported semantic canonical-tree node"
        );
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(
                ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array()
        );
        digest.update(bytes);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception
            );
        }
    }
}
