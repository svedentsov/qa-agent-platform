package com.svedentsov.qa.pushquality.application.port.audit;

import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.ExportCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.ExportRequested;
import reactor.core.publisher.Mono;

/**
 * Canonical audit events owned by export creation and completion.
 */
public interface PushExportAuditPort {

    Mono<Void> exportRequested(ExportRequested command);

    Mono<Void> exportCompleted(ExportCompleted command);
}
