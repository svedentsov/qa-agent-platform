package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditRuntimeSourceReceiptOwnershipValidatorTest {

    private final AuditRuntimeSourceReceiptOwnershipValidator validator =
            new AuditRuntimeSourceReceiptOwnershipValidator();

    @Test
    void acceptsEveryProducerEventTypePairDeclaredByAuditPolicy() {
        AuditRuntimeExpectationCoverageRegistry.producers().forEach((producerId, producer) ->
                producer.eventTypes().forEach(eventType ->
                        assertThatCode(() -> validator.validate(receipt(producerId, eventType)))
                                .doesNotThrowAnyException()
                )
        );
    }

    @Test
    void rejectsEventTypeOwnedByAnotherProducer() {
        AuditRuntimeSourceReceipt receipt = receipt(
                "authentication-boundary",
                "system.settings.updated"
        );

        assertThatThrownBy(() -> validator.validate(receipt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Runtime receipt event type is not owned by producer authentication-boundary");
    }

    @Test
    void rejectsUnknownProducer() {
        AuditRuntimeSourceReceipt receipt = receipt(
                "unregistered-boundary",
                "system.settings.updated"
        );

        assertThatThrownBy(() -> validator.validate(receipt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Runtime receipt event type is not owned by producer unregistered-boundary");
    }

    @Test
    void rejectsMissingReceipt() {
        assertThatThrownBy(() -> validator.validate(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Runtime source receipt is required");
    }

    private AuditRuntimeSourceReceipt receipt(String producerId, String eventType) {
        return new AuditRuntimeSourceReceipt(
                producerId,
                eventType,
                Instant.parse("2026-07-19T12:00:00Z"),
                "test-source",
                "test-record",
                "record-1",
                0
        );
    }
}
