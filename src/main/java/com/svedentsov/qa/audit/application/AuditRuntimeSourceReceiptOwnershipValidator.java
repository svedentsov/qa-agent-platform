package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import org.springframework.stereotype.Component;

/**
 * Enforces the Audit-owned producer-to-event-type policy for leaf runtime receipts.
 *
 * <p>The shared receipt SPI validates only privacy-minimal shape constraints. Keeping ownership
 * here prevents the leaf contract from depending on the Audit catalog while still failing closed
 * before a receipt reaches durable storage.</p>
 */
@Component
public final class AuditRuntimeSourceReceiptOwnershipValidator {

    public AuditRuntimeSourceReceipt validate(AuditRuntimeSourceReceipt receipt) {
        if (receipt == null) {
            throw new IllegalArgumentException("Runtime source receipt is required");
        }
        AuditRuntimeExpectationCoverageRegistry.InstrumentedProducer producer =
                AuditRuntimeExpectationCoverageRegistry.producers().get(receipt.producerId());
        if (producer == null || !producer.eventTypes().contains(receipt.expectedEventType())) {
            throw new IllegalArgumentException(
                    "Runtime receipt event type is not owned by producer " + receipt.producerId()
            );
        }
        return receipt;
    }
}
