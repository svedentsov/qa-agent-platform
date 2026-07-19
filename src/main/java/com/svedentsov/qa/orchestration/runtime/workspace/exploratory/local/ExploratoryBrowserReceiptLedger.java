package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Неизменяемый источник локальных квитанций OPEN/ACTION/CLOSE. */
public interface ExploratoryBrowserReceiptLedger {

    Mono<StoredReceipt> append(AppendCommand command);

    Mono<StoredReceipt> findById(Operation operation, UUID receiptId);

    Mono<StoredReceipt> findByKey(Operation operation, UUID workspaceId, String idempotencyKey);

    enum Operation { OPEN, ACTION, CLOSE }

    record AppendCommand(
            Operation operation,
            UUID receiptId,
            UUID workspaceId,
            UUID journeyId,
            UUID runId,
            UUID sessionId,
            String idempotencyKey,
            String requestHash,
            String requestJson,
            String claimHash,
            String claimJson,
            String documentHash,
            Instant createdAt
    ) {
        public AppendCommand {
            java.util.Objects.requireNonNull(operation, "operation");
            java.util.Objects.requireNonNull(receiptId, "receiptId");
            java.util.Objects.requireNonNull(workspaceId, "workspaceId");
            java.util.Objects.requireNonNull(journeyId, "journeyId");
            java.util.Objects.requireNonNull(runId, "runId");
            java.util.Objects.requireNonNull(sessionId, "sessionId");
            required(idempotencyKey, "idempotencyKey");
            hash(requestHash, "requestHash");
            required(requestJson, "requestJson");
            hash(claimHash, "claimHash");
            required(claimJson, "claimJson");
            hash(documentHash, "documentHash");
            java.util.Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record StoredReceipt(
            Operation operation,
            UUID receiptId,
            UUID workspaceId,
            UUID journeyId,
            UUID runId,
            UUID sessionId,
            String idempotencyKey,
            String requestHash,
            String requestJson,
            String claimHash,
            String claimJson,
            String documentHash,
            Instant createdAt
    ) {
        public StoredReceipt {
            new AppendCommand(operation, receiptId, workspaceId, journeyId, runId, sessionId,
                    idempotencyKey, requestHash, requestJson, claimHash, claimJson,
                    documentHash, createdAt);
        }

        boolean matches(AppendCommand command) {
            return operation == command.operation()
                    && receiptId.equals(command.receiptId())
                    && workspaceId.equals(command.workspaceId())
                    && journeyId.equals(command.journeyId())
                    && runId.equals(command.runId())
                    && sessionId.equals(command.sessionId())
                    && idempotencyKey.equals(command.idempotencyKey())
                    && requestHash.equals(command.requestHash())
                    && requestJson.equals(command.requestJson())
                    && claimHash.equals(command.claimHash())
                    && claimJson.equals(command.claimJson())
                    && documentHash.equals(command.documentHash())
                    && createdAt.equals(command.createdAt());
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return value;
    }
}
