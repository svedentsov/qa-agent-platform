package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationScheduler.WorkUnit;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner.FailureStage;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort.ProviderCallException;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.ProviderResponseRejectedException;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.ResponseViolation;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;

/** Executes one secured, cache-free calibration provider attempt. */
@Component
public final class PushSemanticCalibrationProviderExecutor {

    private static final Instant CALIBRATION_RETENTION_DEADLINE =
            Instant.parse("2099-01-01T00:00:00Z");
    private static final Set<ResponseViolation>
            NON_RETRYABLE_RESPONSE_VIOLATIONS = EnumSet.of(
            ResponseViolation.REQUEST_CAPABILITY_MISSING,
            ResponseViolation.MODEL_MISMATCH,
            ResponseViolation.TOOL_CHANNEL_PRESENT,
            ResponseViolation.NON_FINAL_CHANNEL_PRESENT
    );

    private final PushSemanticProviderRequestFactory requests;
    private final PushSemanticProviderPort provider;
    private final PushSemanticProviderResponseGuard responseGuard;
    private final PushSemanticTaskOutputDecoder decoder;
    private final PushSemanticOutputValidator outputValidator;
    private final PushEvidenceGroundingValidator groundingValidator;
    private final PushSemanticTaskContractRegistry contracts;

    public PushSemanticCalibrationProviderExecutor(
            PushSemanticProviderRequestFactory requests,
            PushSemanticProviderPort provider,
            PushSemanticProviderResponseGuard responseGuard,
            PushSemanticTaskOutputDecoder decoder,
            PushSemanticOutputValidator outputValidator,
            PushEvidenceGroundingValidator groundingValidator,
            PushSemanticTaskContractRegistry contracts
    ) {
        this.requests = Objects.requireNonNull(requests, "requests");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.responseGuard = Objects.requireNonNull(
                responseGuard,
                "responseGuard"
        );
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.outputValidator = Objects.requireNonNull(
                outputValidator,
                "outputValidator"
        );
        this.groundingValidator = Objects.requireNonNull(
                groundingValidator,
                "groundingValidator"
        );
        this.contracts = Objects.requireNonNull(contracts, "contracts");
    }

    Mono<SuccessfulAttempt> executeAttempt(
            PushSemanticCalibrationCorpus corpus,
            String modelFingerprint,
            WorkUnit unit,
            int attemptNumber
    ) {
        return executeAttempt(
                corpus,
                modelFingerprint,
                unit,
                attemptNumber,
                null
        );
    }

    Mono<SuccessfulAttempt> executeAttempt(
            PushSemanticCalibrationCorpus corpus,
            String modelFingerprint,
            WorkUnit unit,
            int attemptNumber,
            ProfileTaskInstruction profileInstruction
    ) {
        UUID attemptId = deterministicUuid(
                "attempt",
                corpus.manifest().manifestDigest(),
                unit.identity(),
                Integer.toString(attemptNumber)
        );
        SecuredRequest request;
        try {
            request = requests.create(
                    attemptId,
                    unit.input(),
                    profileInstruction
            );
        } catch (RuntimeException failure) {
            return Mono.error(new AttemptFailure(
                    FailureStage.REQUEST,
                    "REQUEST_REJECTED",
                    false,
                    false,
                    false,
                    false,
                    0,
                    0,
                    0,
                    failure
            ));
        }
        long started = System.nanoTime();
        return provider.execute(request)
                .onErrorMap(failure -> providerFailure(failure))
                .flatMap(raw -> Mono.fromCallable(() -> validateResponse(
                        corpus,
                        modelFingerprint,
                        unit,
                        request,
                        raw,
                        started
                )));
    }

    private SuccessfulAttempt validateResponse(
            PushSemanticCalibrationCorpus corpus,
            String modelFingerprint,
            WorkUnit unit,
            SecuredRequest request,
            String raw,
            long started
    ) {
        GuardedStructuredOutput guarded;
        try {
            guarded = responseGuard.inspectPinnedOllama(request, raw);
        } catch (ProviderResponseRejectedException failure) {
            throw new AttemptFailure(
                    FailureStage.RESPONSE_GUARD,
                    failure.violation().name(),
                    !NON_RETRYABLE_RESPONSE_VIOLATIONS.contains(
                            failure.violation()
                    ),
                    false,
                    false,
                    false,
                    0,
                    0,
                    0,
                    failure
            );
        }
        long wallMillis = Duration.ofNanos(
                Math.max(0L, System.nanoTime() - started)
        ).toMillis();
        long providerMillis = Duration.ofNanos(
                guarded.totalDurationNanos()
        ).toMillis();
        long latencyMillis = Math.max(wallMillis, providerMillis);
        PushSemanticTaskOutput output;
        try {
            output = decoder.decodeGuarded(guarded);
        } catch (PushSemanticTaskOutputDecoder
                .DecodeRejectedException failure) {
            throw new AttemptFailure(
                    FailureStage.DECODE,
                    failure.violation().name(),
                    true,
                    false,
                    false,
                    false,
                    guarded.inputTokens(),
                    guarded.outputTokens(),
                    latencyMillis,
                    failure
            );
        }
        PushSemanticBatchAccess access = access(
                corpus,
                modelFingerprint,
                unit
        );
        PushSemanticOutputValidator.ValidatedOutput validated;
        try {
            validated = outputValidator.validate(
                    access,
                    unit.input(),
                    output
            );
        } catch (RuntimeException failure) {
            throw new AttemptFailure(
                    FailureStage.REFERENCE_VALIDATION,
                    referenceFailureCode(failure),
                    true,
                    false,
                    false,
                    false,
                    guarded.inputTokens(),
                    guarded.outputTokens(),
                    latencyMillis,
                    failure
            );
        }
        try {
            groundingValidator.validate(validated);
        } catch (PushEvidenceGroundingValidator
                .GroundingRejectedException failure) {
            throw new AttemptFailure(
                    FailureStage.GROUNDING,
                    failure.diagnosticCode(),
                    false,
                    true,
                    false,
                    false,
                    guarded.inputTokens(),
                    guarded.outputTokens(),
                    latencyMillis,
                    failure
            );
        }
        return new SuccessfulAttempt(
                validated.output(),
                guarded.inputTokens(),
                guarded.outputTokens(),
                latencyMillis
        );
    }

    private static String referenceFailureCode(RuntimeException failure) {
        if (failure instanceof PushSemanticOutputValidator
                .ReferenceRejectedException rejected) {
            return rejected.diagnosticCode();
        }
        if (failure instanceof PushSemanticRemediationProjector
                .SelectionRejectedException rejected) {
            return rejected.diagnosticCode();
        }
        return "REFERENCE_REJECTED";
    }

    private static AttemptFailure providerFailure(Throwable failure) {
        if (failure instanceof AttemptFailure attemptFailure) {
            return attemptFailure;
        }
        if (failure instanceof ProviderCallException providerFailure) {
            boolean timeout = providerFailure.failure()
                    == PushSemanticProviderPort.Failure.TIMEOUT;
            return new AttemptFailure(
                    FailureStage.PROVIDER,
                    providerFailure.failure().name(),
                    true,
                    true,
                    timeout,
                    !timeout,
                    0,
                    0,
                    0,
                    providerFailure
            );
        }
        return new AttemptFailure(
                FailureStage.PROVIDER,
                "UNEXPECTED_PROVIDER_FAILURE",
                true,
                true,
                false,
                true,
                0,
                0,
                0,
                failure
        );
    }

    private PushSemanticBatchAccess access(
            PushSemanticCalibrationCorpus corpus,
            String modelFingerprint,
            WorkUnit unit
    ) {
        UUID runId = deterministicUuid(
                "run",
                corpus.manifest().manifestDigest(),
                unit.input().taskType().name()
        );
        UUID batchId = deterministicUuid(
                "batch",
                corpus.manifest().manifestDigest(),
                unit.identity()
        );
        String configFingerprint = PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-config-v1",
                Map.of(
                        "manifestDigest",
                        corpus.manifest().manifestDigest(),
                        "modelFingerprint",
                        modelFingerprint,
                        "taskType",
                        unit.input().taskType().name(),
                        "cachePolicy",
                        "BYPASS"
                )
        );
        return new PushSemanticBatchAccess(
                deterministicUuid(
                        "project",
                        corpus.manifest().manifestDigest()
                ),
                runId,
                PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN,
                runId,
                batchId,
                deterministicUuid(
                        "artifact",
                        corpus.manifest().manifestDigest(),
                        unit.identity()
                ),
                unit.input().taskType(),
                configFingerprint,
                PushSemanticTaskInputFingerprint.digest(unit.input()),
                versions(unit.input().taskType(), modelFingerprint),
                CALIBRATION_RETENTION_DEADLINE,
                expectedReferences(unit.input())
        );
    }

    private PushSemanticBatchVersions versions(
            SemanticTaskType taskType,
            String modelFingerprint
    ) {
        var contract = contracts.require(taskType);
        return new PushSemanticBatchVersions(
                "push-content-v1",
                contract.rubric().promptVersion(),
                contract.rubric().rubricDigest(),
                contract.rubric().rubricVersion(),
                contract.rubric().rubricDigest(),
                contract.outputSchema().outputContractVersion(),
                contract.outputSchema().schemaDigest(),
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                modelFingerprint,
                PushRowSemanticRuntimeService
                        .CALIBRATION_PROFILE_VERSION,
                REMEDIATION_VERSION,
                PushSemanticBatchSanitizer.VERSION,
                PushRowSemanticRuntimeService
                        .REFERENCE_SNAPSHOT_VERSION
        );
    }

    private static List<ExpectedReference> expectedReferences(
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case FindingVerifyTaskInput verification -> List.of(
                    new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    )
            );
            case RemediationTaskInput remediation -> List.of(
                    new ExpectedReference(
                            remediation.item().itemRef(),
                            remediation.item().contentHash(),
                            remediation.validatedFinding()
                                    .candidateRef()
                    )
            );
        };
    }

    private static UUID deterministicUuid(String... values) {
        return UUID.nameUUIDFromBytes(
                String.join("\u0000", values)
                        .getBytes(StandardCharsets.UTF_8)
        );
    }

    record SuccessfulAttempt(
            PushSemanticTaskOutput output,
            int inputTokens,
            int outputTokens,
            long latencyMillis
    ) {

        SuccessfulAttempt {
            output = Objects.requireNonNull(output, "output");
            if (inputTokens < 0
                    || outputTokens < 0
                    || latencyMillis < 0) {
                throw new IllegalArgumentException(
                        "calibration attempt telemetry is invalid"
                );
            }
        }

        SuccessfulAttempt withPrior(AttemptFailure prior) {
            return new SuccessfulAttempt(
                    output,
                    Math.addExact(inputTokens, prior.inputTokens()),
                    Math.addExact(outputTokens, prior.outputTokens()),
                    Math.addExact(latencyMillis, prior.latencyMillis())
            );
        }
    }

    static final class AttemptFailure extends RuntimeException {

        private final FailureStage stage;
        private final String failureCode;
        private final boolean retryable;
        private final boolean firstAttemptSchemaValid;
        private final boolean timeout;
        private final boolean runtimeUnavailable;
        private final int inputTokens;
        private final int outputTokens;
        private final long latencyMillis;

        private AttemptFailure(
                FailureStage stage,
                String failureCode,
                boolean retryable,
                boolean firstAttemptSchemaValid,
                boolean timeout,
                boolean runtimeUnavailable,
                int inputTokens,
                int outputTokens,
                long latencyMillis,
                Throwable cause
        ) {
            super("semantic calibration attempt failed", cause);
            this.stage = Objects.requireNonNull(stage, "stage");
            if (failureCode == null
                    || !failureCode.matches("[A-Z][A-Z0-9_]{1,95}")) {
                throw new IllegalArgumentException(
                        "calibration attempt failure code is invalid"
                );
            }
            this.failureCode = failureCode;
            this.retryable = retryable;
            this.firstAttemptSchemaValid = firstAttemptSchemaValid;
            this.timeout = timeout;
            this.runtimeUnavailable = runtimeUnavailable;
            if (inputTokens < 0
                    || outputTokens < 0
                    || latencyMillis < 0) {
                throw new IllegalArgumentException(
                        "calibration failure telemetry is invalid"
                );
            }
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.latencyMillis = latencyMillis;
        }

        boolean retryable() {
            return retryable;
        }

        FailureStage stage() {
            return stage;
        }

        String failureCode() {
            return failureCode;
        }

        boolean firstAttemptSchemaValid() {
            return firstAttemptSchemaValid;
        }

        boolean timeout() {
            return timeout;
        }

        boolean runtimeUnavailable() {
            return runtimeUnavailable;
        }

        int inputTokens() {
            return inputTokens;
        }

        int outputTokens() {
            return outputTokens;
        }

        long latencyMillis() {
            return latencyMillis;
        }

        AttemptFailure merge(AttemptFailure other) {
            return new AttemptFailure(
                    other.stage,
                    other.failureCode,
                    other.retryable,
                    firstAttemptSchemaValid
                            && other.firstAttemptSchemaValid,
                    timeout || other.timeout,
                    runtimeUnavailable || other.runtimeUnavailable,
                    Math.addExact(inputTokens, other.inputTokens),
                    Math.addExact(outputTokens, other.outputTokens),
                    Math.addExact(latencyMillis, other.latencyMillis),
                    other
            );
        }
    }
}
