package com.svedentsov.qa.pushquality.application.port.audit;

import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationCancelled;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationFailed;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationRetryRequested;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationStarted;
import reactor.core.publisher.Mono;

/**
 * Canonical audit events owned by individual row-evaluation workflows.
 */
public interface PushRowEvaluationAuditPort {

    Mono<Void> rowEvaluationStarted(RowEvaluationStarted command);

    Mono<Void> rowEvaluationRetryRequested(
        RowEvaluationRetryRequested command
    );

    Mono<Void> rowEvaluationCancelled(RowEvaluationCancelled command);

    Mono<Void> rowEvaluationCompleted(RowEvaluationCompleted command);

    Mono<Void> rowEvaluationFailed(RowEvaluationFailed command);
}
