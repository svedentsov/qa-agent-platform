package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiExecution;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;

/** Public, vendor-neutral provenance inputs for a machine-executed command. */
public record PushGoldenAiExecutionV1(
    UUID receiptId,
    UUID principalGrantId,
    String traceId,
    String inputHash,
    String attestationStrength
) {

    PushGoldenAiExecution toCommand() {
        try {
            return new PushGoldenAiExecution(
                receiptId, principalGrantId, traceId, inputHash,
                attestationStrength
            );
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_AI_EXECUTION_EVIDENCE_INVALID"
            );
        }
    }

    static PushGoldenAiExecution command(PushGoldenAiExecutionV1 value) {
        return value == null ? null : value.toCommand();
    }
}
