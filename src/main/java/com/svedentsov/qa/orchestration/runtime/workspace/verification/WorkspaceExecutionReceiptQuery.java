package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import reactor.core.publisher.Flux;

import java.util.UUID;

/** Read-only boundary for projecting immutable execution receipts into verification evidence. */
public interface WorkspaceExecutionReceiptQuery {
    Flux<ReceiptReference> findReceipts(UUID runId);

    record ReceiptReference(UUID receiptId, String checkType) {
        public ReceiptReference {
            java.util.Objects.requireNonNull(receiptId, "receiptId");
            if (checkType == null || checkType.isBlank()) {
                throw new IllegalArgumentException("checkType is required");
            }
            checkType = checkType.trim();
        }
    }
}
