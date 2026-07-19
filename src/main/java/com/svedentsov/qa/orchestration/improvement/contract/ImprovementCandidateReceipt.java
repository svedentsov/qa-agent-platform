package com.svedentsov.qa.orchestration.improvement.contract;

/** Durable candidate creation result; it never means that the change was promoted. */
public record ImprovementCandidateReceipt(
        String candidateId,
        String status,
        String message
) {
}
