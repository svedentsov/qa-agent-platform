package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .SuccessDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .TokenUsage;
import com.svedentsov.qa.pushquality.application.PushSemanticStageReceipt
        .Status;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlannedCall;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushSemanticStageReceiptMapperTest {

    private static final UUID EXECUTION_ID = id(1);
    private static final UUID BATCH_ID = id(2);
    private static final UUID RESULT_ID = id(3);

    private final PushSemanticStageReceiptMapper mapper =
            new PushSemanticStageReceiptMapper();

    @Test
    void mapsTypedSuccessAndConfirmedUsageWithoutGenericDetails() {
        var binding = binding();

        var receipt = mapper.map(
                binding.call(),
                binding.access(),
                Result.succeeded(success(
                        EXECUTION_ID,
                        CacheStatus.MISS,
                        TokenUsage.confirmed(17, 5),
                        null,
                        null
                ))
        );

        assertThat(receipt.status()).isEqualTo(Status.STORED);
        assertThat(receipt.semanticExecutionId()).isEqualTo(EXECUTION_ID);
        assertThat(receipt.semanticBatchId()).isEqualTo(BATCH_ID);
        assertThat(receipt.stageResultId()).isEqualTo(RESULT_ID);
        assertThat(receipt.inputTokens()).isEqualTo(17);
        assertThat(receipt.outputTokens()).isEqualTo(5);
        assertThat(receipt.cacheStatus()).isEqualTo(CacheStatus.MISS);
        assertThat(receipt.failureCode()).isNull();
    }

    @Test
    void rejectsCombinedMultiResultResponseForOneIndependentCheck() {
        var binding = binding();
        SuccessDetails success = success(
                EXECUTION_ID,
                CacheStatus.MISS,
                TokenUsage.confirmed(31, 12),
                null,
                null,
                3
        );

        var receipt = mapper.map(
                binding.call(),
                binding.access(),
                Result.succeeded(success)
        );

        assertThat(receipt.status()).isEqualTo(Status.FAILED);
        assertThat(receipt.failureCode()).isEqualTo(
                PushSemanticStageReceiptMapper.RESULT_INVALID
        );
    }

    @Test
    void mapsTypedFailureWithConfirmedUsageForDurableFinalization() {
        var binding = binding();

        var receipt = mapper.map(
                binding.call(),
                binding.access(),
                Result.failed(new FailureDetails(
                        "SEMANTIC_PROVIDER_TIMEOUT",
                        true,
                        TokenUsage.confirmed(7, 2)
                ))
        );

        assertThat(receipt.status()).isEqualTo(Status.FAILED);
        assertThat(receipt.failureCode())
                .isEqualTo("SEMANTIC_PROVIDER_TIMEOUT");
        assertThat(receipt.retryable()).isTrue();
        assertThat(receipt.inputTokens()).isEqualTo(7);
        assertThat(receipt.outputTokens()).isEqualTo(2);
    }

    @Test
    void rejectsPendingMismatchedAndInvalidReusedUsageUniformly() {
        var binding = binding();
        UUID cacheExecution = id(8);
        UUID cacheAttempt = id(9);

        for (Result result : java.util.List.of(
                Result.pending(),
                Result.succeeded(success(
                        id(7),
                        CacheStatus.MISS,
                        TokenUsage.confirmed(1, 1),
                        null,
                        null
                )),
                Result.succeeded(success(
                        EXECUTION_ID,
                        CacheStatus.REUSED,
                        TokenUsage.confirmed(1, 1),
                        cacheExecution,
                        cacheAttempt
                ))
        )) {
            var receipt = mapper.map(
                    binding.call(),
                    binding.access(),
                    result
            );

            assertThat(receipt.status()).isEqualTo(Status.FAILED);
            assertThat(receipt.failureCode()).isEqualTo(
                    PushSemanticStageReceiptMapper.RESULT_INVALID
            );
            assertThat(receipt.retryable()).isFalse();
            assertThat(receipt.inputTokens()).isZero();
            assertThat(receipt.outputTokens()).isZero();
        }
    }

    private static SuccessDetails success(
            UUID executionId,
            CacheStatus cacheStatus,
            TokenUsage usage,
            UUID cacheSourceExecutionId,
            UUID cacheSourceAttemptId
    ) {
        return success(
                executionId,
                cacheStatus,
                usage,
                cacheSourceExecutionId,
                cacheSourceAttemptId,
                1
        );
    }

    private static SuccessDetails success(
            UUID executionId,
            CacheStatus cacheStatus,
            TokenUsage usage,
            UUID cacheSourceExecutionId,
            UUID cacheSourceAttemptId,
            int resultCount
    ) {
        return new SuccessDetails(
                executionId,
                BATCH_ID,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                RESULT_ID,
                "1".repeat(64),
                resultCount,
                false,
                "2".repeat(64),
                "2".repeat(64),
                "3".repeat(64),
                true,
                usage,
                cacheStatus,
                "4".repeat(64),
                cacheSourceExecutionId,
                cacheSourceAttemptId
        );
    }

    private static Binding binding() {
        PlannedCall call = mock(PlannedCall.class);
        PushSemanticBatchAccess access = mock(
                PushSemanticBatchAccess.class
        );
        when(call.plannedCallId()).thenReturn(EXECUTION_ID);
        when(call.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        when(access.semanticBatchId()).thenReturn(BATCH_ID);
        when(access.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        when(access.expectedReferences()).thenReturn(
                java.util.List.of(new PushSemanticBatchAccess
                        .ExpectedReference(
                                "evaluator:row-1:check-one",
                                "5".repeat(64),
                                null
                        ))
        );
        return new Binding(call, access);
    }

    private static UUID id(int value) {
        return UUID.fromString(
                "71000000-0000-0000-0000-" + "%012d".formatted(value)
        );
    }

    private record Binding(
            PlannedCall call,
            PushSemanticBatchAccess access
    ) {
    }
}
