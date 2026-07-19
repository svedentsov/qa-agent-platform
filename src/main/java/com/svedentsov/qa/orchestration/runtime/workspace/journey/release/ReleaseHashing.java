package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Канонические суммы и точные ключи повтора J7. */
public final class ReleaseHashing {

    private final ObjectMapper mapper;

    public ReleaseHashing(ObjectMapper mapper) {
        ObjectMapper canonical = Objects.requireNonNull(mapper, "mapper").copy();
        canonical.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        canonical.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        this.mapper = canonical;
    }

    public String scopeBindingHash(ReleaseScope scope) {
        return hash(scope);
    }

    public String queryHash(EvidenceQuery value) {
        return hashWithout(value, "queryHash");
    }

    public String versionHash(EvidenceVersion value) {
        return hashWithout(value, "versionHash");
    }

    public String bundleHash(JourneyEvidenceBundle value) {
        return hashWithout(value, "bundleHash");
    }

    public String snapshotHash(ReleaseEvidenceSnapshot value) {
        return hashWithout(value, "snapshotHash", "idempotencyKey");
    }

    public String decisionHash(ReleaseGateDecision value) {
        return hashWithout(value, "decisionHash", "idempotencyKey");
    }

    public String reviewHash(VerifiedDecisionReview value) {
        return hashWithout(value, "reviewHash", "idempotencyKey");
    }

    public String exceptionPayloadHash(ReleaseExceptionRequest value) {
        return hashWithout(value, "payloadHash");
    }

    public String exceptionVerificationHash(VerifiedReleaseException value) {
        return hashWithout(value, "verificationHash", "idempotencyKey");
    }

    public EncodedDocument encode(Object value) {
        try {
            String json = mapper.writeValueAsString(canonicalTree(value));
            return new EncodedDocument(json, sha256(json));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось закодировать неизменяемый документ J7", error);
        }
    }

    public static String snapshotKey(ReleaseEvidenceSnapshot snapshot) {
        return "j7-snapshot:" + snapshot.scope().workspaceId() + ":" + snapshot.scope().releaseId()
            + ":" + snapshot.snapshotId() + ":" + shortHash(snapshot.snapshotHash());
    }

    public static String decisionKey(
        UUID decisionId,
        ReleaseEvidenceSnapshot snapshot
    ) {
        return "j7-decision:" + snapshot.scope().workspaceId() + ":" + snapshot.snapshotId()
            + ":" + decisionId + ":" + shortHash(snapshot.snapshotHash());
    }

    public static String reviewKey(DecisionReviewClaim claim) {
        return "j7-review:" + claim.scope().workspaceId() + ":" + claim.decisionId()
            + ":" + claim.reviewId() + ":" + shortHash(claim.decisionHash());
    }

    public static String exceptionKey(ReleaseExceptionRequest request) {
        return "j7-exception:" + request.scope().workspaceId() + ":" + request.decisionId()
            + ":" + request.exceptionId() + ":" + shortHash(request.decisionHash());
    }

    private String hashWithout(Object value, String... removedFields) {
        JsonNode tree = canonicalTree(value);
        if (!(tree instanceof ObjectNode object)) {
            throw new IllegalArgumentException("Для контрольной суммы ожидается объект");
        }
        for (String field : removedFields) {
            object.remove(field);
        }
        try {
            return sha256(mapper.writeValueAsBytes(object));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось получить каноническое представление J7", error);
        }
    }

    private String hash(Object value) {
        try {
            return sha256(mapper.writeValueAsBytes(canonicalTree(value)));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось получить каноническое представление J7", error);
        }
    }

    private JsonNode canonicalTree(Object value) {
        return canonicalize(mapper.valueToTree(value));
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value instanceof ObjectNode object) {
            ObjectNode result = mapper.createObjectNode();
            List<String> names = new ArrayList<>();
            object.fieldNames().forEachRemaining(names::add);
            names.sort(String::compareTo);
            for (String name : names) {
                result.set(name, canonicalize(object.get(name)));
            }
            return result;
        }
        if (value instanceof ArrayNode array) {
            ArrayNode result = mapper.createArrayNode();
            array.forEach(item -> result.add(canonicalize(item)));
            return result;
        }
        return value;
    }

    private static String shortHash(String value) {
        String hash = value == null ? "" : value.strip().toLowerCase(java.util.Locale.ROOT);
        if (!hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Ожидалась контрольная сумма SHA-256");
        }
        return hash.substring(0, 16);
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    public record EncodedDocument(String json, String documentHash) {
        public EncodedDocument {
            json = Objects.requireNonNull(json, "json");
            String normalized = documentHash == null
                ? "" : documentHash.strip().toLowerCase(java.util.Locale.ROOT);
            if (!normalized.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("documentHash не является SHA-256");
            }
            documentHash = normalized;
        }
    }
}
