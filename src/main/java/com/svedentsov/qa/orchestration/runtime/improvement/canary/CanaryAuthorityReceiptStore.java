package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

interface CanaryAuthorityReceiptStore {

    Mono<CanaryOperationalRecords.AuthorityReceipt> append(
            CanaryOperationalRecords.AuthorityReceipt receipt);

    Mono<CanaryOperationalRecords.AuthorityReceipt> find(String receiptId);

    Mono<CanaryOperationalRecords.AuthorityReceipt> find(
            CanaryOperationalRecords.AuthorityReceiptKind kind,
            java.util.UUID operationId,
            String authorityRole,
            String subject);
}
