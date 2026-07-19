package com.svedentsov.qa.orchestration.runtime.learning;

import java.util.Map;
import java.util.UUID;

/** Trust boundary for a receipt issued by the offline comparison runner. */
@FunctionalInterface
interface AgentLearningEvaluationReceiptVerifier {

    Verification verify(ReceiptEvidence evidence);

    enum Verification {
        VERIFIED,
        REJECTED,
        UNAVAILABLE
    }

    record ReceiptEvidence(
            UUID candidateId,
            UUID trajectoryId,
            String receiptRef,
            String canonicalReceiptHash,
            Map<String, Object> binding
    ) {
        public ReceiptEvidence {
            receiptRef = receiptRef == null ? "" : receiptRef.trim();
            canonicalReceiptHash = canonicalReceiptHash == null ? "" : canonicalReceiptHash.trim();
            binding = Map.copyOf(binding == null ? Map.of() : binding);
        }
    }
}
