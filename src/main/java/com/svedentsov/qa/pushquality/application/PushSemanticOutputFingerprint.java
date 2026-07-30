package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .OUTPUT_FINGERPRINT_VERSION;

/**
 * Dedicated canonical serializer for private typed semantic outputs.
 */
public final class PushSemanticOutputFingerprint {

    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private PushSemanticOutputFingerprint() {
    }

    public static String digest(PushSemanticTaskOutput output) {
        PushSemanticTaskOutput requiredOutput = Objects.requireNonNull(
                output,
                "output"
        );
        JsonNode tree = CANONICAL_MAPPER.valueToTree(requiredOutput);
        return digestCanonicalTree(
                requiredOutput.taskType(),
                requiredOutput.schemaVersion(),
                tree
        );
    }

    static String digestCanonicalTree(
            SemanticTaskType taskType,
            String schemaVersion,
            JsonNode tree
    ) {
        MessageDigest digest = sha256();
        update(digest, OUTPUT_FINGERPRINT_VERSION);
        update(digest, Objects.requireNonNull(taskType, "taskType").name());
        update(
                digest,
                Objects.requireNonNull(schemaVersion, "schemaVersion")
        );
        appendNode(digest, Objects.requireNonNull(tree, "tree"));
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
                "unsupported semantic output node type"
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
