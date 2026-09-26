package com.svedentsov.qa.pushquality.integration.platform.audit;

import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceipt;
import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceiptPort;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Maps owned Push Quality receipts onto the platform audit SPI. */
@Component
public final class PlatformPushAuditReceiptAdapter implements PushAuditReceiptPort {

    private final AuditRuntimeSourceReceiptWriter writer;

    public PlatformPushAuditReceiptAdapter(AuditRuntimeSourceReceiptWriter writer) {
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    @Override
    public Mono<Void> registerInCurrentTransaction(PushAuditReceipt receipt) {
        Objects.requireNonNull(receipt, "receipt");
        return writer.registerInCurrentTransaction(new AuditRuntimeSourceReceipt(
            receipt.producerId(),
            receipt.expectedEventType(),
            receipt.occurredAt(),
            receipt.sourceSystem(),
            receipt.sourceRecordType(),
            receipt.sourceRecordId(),
            receipt.sourceSequence()
        ));
    }
}
