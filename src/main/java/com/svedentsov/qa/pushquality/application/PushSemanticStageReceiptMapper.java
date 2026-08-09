package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .SuccessDetails;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import org.springframework.stereotype.Component;

/** Maps the typed agent boundary into one durable stage receipt contract. */
@Component
public final class PushSemanticStageReceiptMapper {

    static final String RESULT_INVALID = "SEMANTIC_AGENT_RESULT_INVALID";

    PushSemanticStageReceipt map(
            PushSemanticStagePlanner.PlannedCall call,
            PushSemanticBatchAccess access,
            Result result
    ) {
        if (result == null) {
            return failed(call, access);
        }
        return switch (result.status()) {
            case SUCCESS -> success(call, access, result.success());
            case FAILURE -> failure(call, access, result.failure());
            case PENDING -> failed(call, access);
        };
    }

    private static PushSemanticStageReceipt success(
            PushSemanticStagePlanner.PlannedCall call,
            PushSemanticBatchAccess access,
            SuccessDetails details
    ) {
        if (details == null) {
            return failed(call, access);
        }
        if (!call.plannedCallId().equals(
                details.semanticExecutionId()
        )
                || !access.semanticBatchId().equals(
                details.semanticBatchId()
        )
                || access.taskType() != details.taskType()
                || details.resultCount()
                != access.expectedReferences().size()
                || (details.cacheStatus() == CacheStatus.REUSED
                && (details.usage().inputTokens() != 0
                || details.usage().outputTokens() != 0))) {
            return failed(call, access);
        }
        return PushSemanticStageReceipt.stored(
                call,
                access,
                details.stageResultId(),
                details.outputFingerprint(),
                details.securedRequestDigest(),
                details.sourceSecuredRequestDigest(),
                details.providerOutputDigest(),
                details.replay(),
                details.providerReasoningDiscarded(),
                details.usage().inputTokens(),
                details.usage().outputTokens(),
                details.cacheStatus(),
                details.evaluationFingerprint(),
                details.cacheSourceExecutionId(),
                details.cacheSourceStageAttemptId()
        );
    }

    private static PushSemanticStageReceipt failure(
            PushSemanticStagePlanner.PlannedCall call,
            PushSemanticBatchAccess access,
            FailureDetails details
    ) {
        if (details == null) {
            return failed(call, access);
        }
        return PushSemanticStageReceipt.failed(
                call,
                access,
                details.failureCode(),
                details.retryable(),
                details.usage().inputTokens(),
                details.usage().outputTokens()
        );
    }

    private static PushSemanticStageReceipt failed(
            PushSemanticStagePlanner.PlannedCall call,
            PushSemanticBatchAccess access
    ) {
        return PushSemanticStageReceipt.failed(
                call,
                access,
                RESULT_INVALID,
                false
        );
    }
}
