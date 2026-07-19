package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.AppendCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.Operation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClosedClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.CloseSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.OpenSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PerformActionRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Каноническое кодирование и независимый хеш локальной квитанции. */
public final class LocalBrowserReceiptCodec {

    private final ObjectMapper mapper;

    public LocalBrowserReceiptCodec(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    public String claimHash(Operation operation, UUID receiptId, String requestHash, Object claim) {
        JsonNode tree = mapper.valueToTree(claim);
        if (!(tree instanceof ObjectNode object)) {
            throw new IllegalArgumentException("J4_LOCAL_RECEIPT_CLAIM_INVALID");
        }
        object.remove("serverReceiptHash");
        return sha256("j4-local-browser-receipt-v1\n" + operation + "\n" + receiptId
                + "\n" + requestHash + "\n" + json(object));
    }

    public AppendCommand encode(Operation operation, Object request, Object claim, Instant createdAt) {
        Coordinates coordinates = coordinates(operation, request, claim);
        String requestJson = json(request);
        String claimJson = json(claim);
        String claimHash = claimHash(operation, coordinates.receiptId(), coordinates.requestHash(), claim);
        if (!claimHash.equals(coordinates.claimHash())) {
            throw new IllegalArgumentException("J4_LOCAL_RECEIPT_HASH_INVALID");
        }
        String documentHash = sha256(requestJson + "\n" + claimJson);
        return new AppendCommand(operation, coordinates.receiptId(), coordinates.workspaceId(),
                coordinates.journeyId(), coordinates.runId(), coordinates.sessionId(),
                coordinates.idempotencyKey(), coordinates.requestHash(), requestJson,
                claimHash, claimJson, documentHash, createdAt);
    }

    public <T> T decodeRequest(ExploratoryBrowserReceiptLedger.StoredReceipt receipt, Class<T> type) {
        return read(receipt.requestJson(), type);
    }

    public <T> T decodeClaim(ExploratoryBrowserReceiptLedger.StoredReceipt receipt, Class<T> type) {
        return read(receipt.claimJson(), type);
    }

    public String documentHash(String requestJson, String claimJson) {
        return sha256(requestJson + "\n" + claimJson);
    }

    public static UUID stableReceiptId(Operation operation, UUID workspaceId, String idempotencyKey) {
        String value = "j4-local-browser-receipt-id-v1\n" + operation + "\n"
                + workspaceId + "\n" + idempotencyKey;
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    public static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private Coordinates coordinates(Operation operation, Object request, Object claim) {
        return switch (operation) {
            case OPEN -> {
                OpenSessionRequest value = require(request, OpenSessionRequest.class);
                BrowserSessionClaim result = require(claim, BrowserSessionClaim.class);
                yield new Coordinates(UUID.fromString(result.serverReceiptId()), value.scope().workspaceId(),
                        value.journeyId(), value.runId(), result.sessionId(), value.idempotencyKey(),
                        value.requestHash(), result.serverReceiptHash());
            }
            case ACTION -> {
                PerformActionRequest value = require(request, PerformActionRequest.class);
                BrowserActionClaim result = require(claim, BrowserActionClaim.class);
                yield new Coordinates(UUID.fromString(result.serverReceiptId()), value.scope().workspaceId(),
                        value.journeyId(), value.runId(), result.sessionId(), value.idempotencyKey(),
                        value.requestHash(), result.serverReceiptHash());
            }
            case CLOSE -> {
                CloseSessionRequest value = require(request, CloseSessionRequest.class);
                BrowserSessionClosedClaim result = require(claim, BrowserSessionClosedClaim.class);
                yield new Coordinates(UUID.fromString(result.serverReceiptId()), value.scope().workspaceId(),
                        value.journeyId(), value.runId(), result.sessionId(), value.idempotencyKey(),
                        value.requestHash(), result.serverReceiptHash());
            }
        };
    }

    private <T> T require(Object value, Class<T> type) {
        if (!type.isInstance(value)) throw new IllegalArgumentException("J4_LOCAL_RECEIPT_TYPE_INVALID");
        return type.cast(value);
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("J4_LOCAL_RECEIPT_JSON_INVALID", error);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception error) {
            throw new IllegalStateException("J4_LOCAL_RECEIPT_SOURCE_INVALID", error);
        }
    }

    private record Coordinates(
            UUID receiptId, UUID workspaceId, UUID journeyId, UUID runId, UUID sessionId,
            String idempotencyKey, String requestHash, String claimHash
    ) { }
}
