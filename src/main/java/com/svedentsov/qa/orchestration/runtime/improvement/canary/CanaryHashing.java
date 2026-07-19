package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Единое представление документов, контрольных сумм, ключей повтора и корзин группы. */
public final class CanaryHashing {

    private final ObjectMapper mapper;

    public CanaryHashing(ObjectMapper mapper) {
        ObjectMapper canonical = Objects.requireNonNull(mapper, "mapper").copy();
        canonical.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        canonical.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        this.mapper = canonical;
    }

    public String evaluationQueryHash(EvaluationQuery value) {
        return hashWithout(value, "queryHash");
    }

    public String evaluationSnapshotHash(EvaluationSnapshot value) {
        return hashWithout(value, "snapshotHash");
    }

    public String cohortHash(CohortDefinition value) {
        return hashWithout(value, "cohortHash");
    }

    public String rollbackPolicyHash(RollbackPolicy value) {
        return hashWithout(value, "policyHash");
    }

    public String approvalPayloadHash(PromotionApprovalClaim value) {
        return hashWithout(value, "payloadHash", "signatures");
    }

    public String approvalVerificationHash(VerifiedHumanApproval value) {
        return hashWithout(value, "verificationHash", "idempotencyKey");
    }

    public String planHash(CanaryPlan value) {
        return hashWithout(value, "planHash", "idempotencyKey");
    }

    public String exposureRequestHash(ExposureCommand value) {
        return hash(value);
    }

    public String exposureReceiptHash(ExposureReceipt value) {
        return hashWithout(value, "receiptHash", "idempotencyKey");
    }

    public String observationQueryHash(ObservationQuery value) {
        return hashWithout(value, "queryHash");
    }

    public String observationHash(CanaryObservation value) {
        return hashWithout(value, "observationHash");
    }

    public String monitoringRecordHash(MonitoringRecord value) {
        return hashWithout(value, "recordHash", "idempotencyKey");
    }

    public String rollbackCommandHash(RollbackCommand value) {
        return hashWithout(value, "commandHash", "idempotencyKey");
    }

    public String rollbackReceiptHash(RollbackReceipt value) {
        return hashWithout(value, "receiptHash", "idempotencyKey");
    }

    public String rollbackFailureHash(RollbackFailureRecord value) {
        return hashWithout(value, "recordHash", "idempotencyKey");
    }

    public String emergencyPayloadHash(EmergencyStopClaim value) {
        return hashWithout(value, "payloadHash");
    }

    public String emergencyVerificationHash(VerifiedEmergencyStop value) {
        return hashWithout(value, "verificationHash", "idempotencyKey");
    }

    public String emergencyRecordHash(EmergencyStopRecord value) {
        return hashWithout(value, "recordHash", "idempotencyKey");
    }

    public String failureEvidenceHash(Throwable error) {
        Throwable value = error == null ? new IllegalStateException("unknown") : error;
        return rawHash(value.getClass().getName());
    }

    public int routingBucket(CohortDefinition cohort, String subjectStableHash) {
        byte[] bytes = digest((cohort.routingSeedHash() + ":" + subjectStableHash)
            .getBytes(StandardCharsets.UTF_8));
        long unsigned = Integer.toUnsignedLong(ByteBuffer.wrap(bytes, 0, 4).getInt());
        return (int) (unsigned % 10_000L);
    }

    public EncodedDocument encode(Object value) {
        try {
            String json = mapper.writeValueAsString(canonicalTree(value));
            return new EncodedDocument(json, rawHash(json));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось записать канонический документ пробного запуска", error);
        }
    }

    public static String approvalKey(PromotionApprovalClaim claim) {
        return "canary-approval:" + claim.approvalId() + ":" + shortHash(claim.payloadHash());
    }

    public static String planKey(UUID planId, String planHash) {
        return "canary-plan:" + planId + ":" + shortHash(planHash);
    }

    public static String exposureKey(UUID planId, UUID exposureId, String requestHash) {
        return "canary-exposure:" + planId + ":" + exposureId + ":" + shortHash(requestHash);
    }

    public static String monitoringKey(UUID planId, UUID monitoringId, String planHash) {
        return "canary-monitor:" + planId + ":" + monitoringId + ":" + shortHash(planHash);
    }

    public static String rollbackKey(UUID planId, UUID rollbackId, String planHash) {
        return "canary-rollback:" + planId + ":" + rollbackId + ":" + shortHash(planHash);
    }

    public static String rollbackReceiptKey(UUID rollbackId, String commandHash) {
        return "canary-rollback-receipt:" + rollbackId + ":" + shortHash(commandHash);
    }

    public static String rollbackFailureKey(UUID rollbackId, UUID failureId, String commandHash) {
        return "canary-rollback-failure:" + rollbackId + ":" + failureId + ":" + shortHash(commandHash);
    }

    public static String emergencyVerificationKey(EmergencyStopClaim claim) {
        return "canary-stop-verification:" + claim.stopId() + ":" + shortHash(claim.payloadHash());
    }

    public static String emergencyRecordKey(EmergencyStopClaim claim) {
        return "canary-stop:" + claim.stopId() + ":" + shortHash(claim.payloadHash());
    }

    private String hashWithout(Object value, String... removedFields) {
        JsonNode tree = canonicalTree(value);
        if (!(tree instanceof ObjectNode object)) {
            throw new IllegalArgumentException("Для контрольной суммы нужен объект");
        }
        for (String field : removedFields) {
            object.remove(field);
        }
        try {
            return rawHash(mapper.writeValueAsBytes(object));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось рассчитать контрольную сумму", error);
        }
    }

    private String hash(Object value) {
        try {
            return rawHash(mapper.writeValueAsBytes(canonicalTree(value)));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось рассчитать контрольную сумму", error);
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
        String normalized = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Ожидалась контрольная сумма SHA-256");
        }
        return normalized.substring(0, 16);
    }

    private static String rawHash(String value) {
        return rawHash(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String rawHash(byte[] value) {
        return HexFormat.of().formatHex(digest(value));
    }

    private static byte[] digest(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    public record EncodedDocument(String json, String documentHash) {
        public EncodedDocument {
            json = Objects.requireNonNull(json, "json");
            documentHash = documentHash == null ? "" : documentHash.strip().toLowerCase(Locale.ROOT);
            if (!documentHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("documentHash должен быть SHA-256");
            }
        }
    }
}
