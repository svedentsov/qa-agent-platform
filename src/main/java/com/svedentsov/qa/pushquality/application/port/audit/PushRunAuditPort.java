package com.svedentsov.qa.pushquality.application.port.audit;

import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.EvaluationStarted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.PreflightCompleted;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.PreflightFailed;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.UploadCompleted;
import reactor.core.publisher.Mono;

/**
 * Canonical audit events owned by run admission and preflight workflows.
 */
public interface PushRunAuditPort {

    Mono<Void> uploadCompleted(UploadCompleted command);

    Mono<Void> preflightCompleted(PreflightCompleted command);

    Mono<Void> preflightFailed(PreflightFailed command);

    Mono<Void> evaluationStarted(EvaluationStarted command);
}
