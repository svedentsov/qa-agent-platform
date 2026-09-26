package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Command;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.SuccessDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.TokenUsage;
import com.svedentsov.qa.pushquality.application.PrivateSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushEvidenceGroundingValidator;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptMaterialResolver;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchReadPort;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheEntry;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService;
import com.svedentsov.qa.pushquality.application.PushSemanticEvaluationFingerprintFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticFailureCodes;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.UsageTelemetry;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputValidator;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort.ProviderCallException;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.ProviderUsageTelemetry;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort.StageResultWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskOutputDecoder;
import com.svedentsov.qa.pushquality.application.ValidatedSemanticStageResultWrite;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts.FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Push-quality-owned execution flow for one already-authorized semantic
 * attempt. The platform agent adapter validates and re-authorizes references
 * before invoking this service.
 */
public final class PushSemanticAgentExecutionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushSemanticAgentExecutionService.class
    );
    private final PushSemanticBatchService batches;
    private final PushSemanticBatchReadPort batchReader;
    private final PushSemanticProviderRequestFactory requests;
    private final PushSemanticProviderPort provider;
    private final PushSemanticProviderResponseGuard responses;
    private final PushSemanticTaskOutputDecoder decoder;
    private final PushSemanticOutputValidator outputValidator;
    private final PushEvidenceGroundingValidator groundingValidator;
    private final PushSemanticStageResultPort stageResults;
    private final PushSemanticCacheService semanticCache;
    private final PushSemanticEvaluationFingerprintFactory fingerprints;
    private final SemanticBudgetLedgerPort budgets;
    private final PushProfileRunPromptMaterialResolver profilePrompts;
    private final PushSemanticLlmExchangePort llmExchanges;

    public PushSemanticAgentExecutionService(
        PushSemanticBatchService batches,
        PushSemanticBatchReadPort batchReader,
        PushSemanticProviderRequestFactory requests,
        PushSemanticProviderPort provider,
        PushSemanticProviderResponseGuard responses,
        PushSemanticTaskOutputDecoder decoder,
        PushSemanticOutputValidator outputValidator,
        PushSemanticStageResultPort stageResults,
        PushSemanticCacheService semanticCache,
        PushSemanticEvaluationFingerprintFactory fingerprints,
        SemanticBudgetLedgerPort budgets,
        PushProfileRunPromptMaterialResolver profilePrompts,
        PushSemanticLlmExchangePort llmExchanges,
        PushEvidenceGroundingValidator groundingValidator
    ) {
        this.batches = Objects.requireNonNull(batches, "batches");
        this.batchReader = Objects.requireNonNull(batchReader, "batchReader");
        this.requests = Objects.requireNonNull(requests, "requests");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.responses = Objects.requireNonNull(responses, "responses");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.outputValidator = Objects.requireNonNull(
            outputValidator,
            "outputValidator"
        );
        this.groundingValidator = Objects.requireNonNull(
            groundingValidator,
            "groundingValidator"
        );
        this.stageResults = Objects.requireNonNull(stageResults, "stageResults");
        this.semanticCache = Objects.requireNonNull(semanticCache, "semanticCache");
        this.fingerprints = Objects.requireNonNull(fingerprints, "fingerprints");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
        this.profilePrompts = Objects.requireNonNull(profilePrompts, "profilePrompts");
        this.llmExchanges = Objects.requireNonNull(llmExchanges, "llmExchanges");
    }

    public Mono<Result> execute(Command command, boolean recoveryOnly) {
        Objects.requireNonNull(command, "command");
        PushSemanticBatchAccess access = command.batchAccess();
        return batchReader.read(access)
            .flatMap(batch -> profileInstruction(access, batch)
                .flatMap(instruction -> executeApproved(
                    command,
                    batch,
                    instruction,
                    recoveryOnly
                ))
                .switchIfEmpty(Mono.error(
                    new SemanticExecutionRejectedException(
                        new IllegalStateException(
                            "Exact stored evaluator prompt is unavailable"
                        )
                    )
                )))
            .map(PushSemanticAgentExecutionService::success)
            .onErrorResume(error -> {
                LOGGER.warn(
                    "Push semantic evaluation failed for task {}",
                    access.taskType(),
                    error
                );
                return Mono.just(Result.failed(failure(error)));
            });
    }

    private Mono<ExecutionCompletion> executeApproved(
        Command authority,
        PrivateSemanticBatch batch,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction
            profileInstruction,
        boolean recoveryOnly
    ) {
        UUID stageAttemptId = authority.semanticExecutionId();
        SecuredRequest securedRequest;
        FullEvaluationFingerprint fingerprint;
        try {
            var frozenInference = authority.batchAccess().versions()
                .resolvedInferenceManifest();
            if (frozenInference == null) {
                return Mono.error(new SemanticExecutionRejectedException(
                    SemanticExecutionViolation.INFERENCE_MANIFEST_MISSING
                ));
            }
            securedRequest = requests.create(
                stageAttemptId,
                batch.taskInput(),
                profileInstruction,
                authority.attemptNumber(),
                frozenInference
            );
            fingerprint = fingerprints.create(
                authority.batchAccess(),
                batch.taskInput(),
                profileInstruction
            );
        } catch (RuntimeException exception) {
            return Mono.error(new SemanticExecutionRejectedException(
                exception
            ));
        }
        if (recoveryOnly) {
            return recoverApproved(authority, stageAttemptId, batch, profileInstruction, securedRequest, fingerprint);
        }
        PushSemanticCacheService.CacheLookup lookup =
            semanticCache.lookup(
                authority.semanticCachePolicy(),
                fingerprint
            );
        if (lookup.status() == CacheStatus.REUSED) {
            return materializeCached(
                authority,
                stageAttemptId,
                batch,
                securedRequest,
                fingerprint,
                lookup.entry()
            );
        }
        return Mono.defer(() -> {
            // Freeze before this physical call, never again during response/error handling.
            var transportSnapshot = provider.transportSnapshot();
            return Mono.defer(() -> provider.execute(securedRequest))
            .flatMap(raw -> captureUsageAndInspect(
                stageAttemptId,
                securedRequest,
                raw
            ))
            .flatMap(inspected -> recordLlmExchange(
                authority,
                securedRequest,
                inspected.guarded().structuredOutput(),
                null,
                inspected.usage(),
                profileInstruction,
                transportSnapshot,
                com.svedentsov.qa.pushquality.application.PushSemanticGuardedResponseReceipt.capture(inspected.guarded())
            ).then(Mono.fromCallable(() -> decode(
                inspected,
                batch.taskInput()
            ))))
            .map(decoded -> validateAndPrepare(
                authority,
                stageAttemptId,
                batch,
                decoded,
                securedRequest,
                fingerprint,
                lookup.status()
            ))
            .flatMap(prepared -> storePrepared(
                authority,
                securedRequest,
                prepared
            ))
            .onErrorResume(error -> recordLlmExchange(
                authority,
                securedRequest,
                null,
                "SEMANTIC_LLM_RESPONSE_UNAVAILABLE",
                durableUsage(error),
                profileInstruction,
                transportSnapshot,
                null
            )
                .onErrorResume(ignored -> Mono.empty())
                .then(Mono.error(error)));
        });
    }

    private Mono<ExecutionCompletion> recoverApproved(
        Command authority, UUID stageAttemptId, PrivateSemanticBatch batch,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction instruction,
        SecuredRequest request, FullEvaluationFingerprint fingerprint
    ) {
        var access = authority.batchAccess();
        return llmExchanges.find(access.projectId(), access.runId(), access.semanticBatchId(), stageAttemptId)
            .switchIfEmpty(Mono.error(new IllegalStateException("Persisted guarded response is unavailable")))
            .flatMap(exchange -> Mono.fromCallable(() -> {
                if (!exchange.attemptId().equals(stageAttemptId)
                    || !exchange.projectId().equals(access.projectId())
                    || !exchange.runId().equals(access.runId())
                    || !exchange.semanticBatchId().equals(access.semanticBatchId())
                    || !exchange.taskType().equals(access.taskType().name())
                    || !exchange.modelName().equals(request.requestOptions().modelName())
                    || !exchange.promptVersion().equals(instruction.versionBinding())
                    || !exchange.requestText().equals(PushSemanticLlmExchangePort.visibleRequest(request))
                    || exchange.guardedResponseReceipt() == null
                    || exchange.transportSnapshot() == null
                    || !Objects.equals(exchange.inferenceManifest(), request.inferenceManifest())
                    || !Objects.equals(exchange.runtimeReceipt(),
                        com.svedentsov.qa.pushquality.application.PushSemanticRuntimeContractReceipt.capture(request))) {
                    throw new IllegalArgumentException("Persisted semantic response scope or runtime changed");
                }
                var guarded = responses.restorePersisted(request, exchange.responseText(), exchange.guardedResponseReceipt());
                var usage = exchange.tokenUsageConfirmed()
                    ? ProviderUsageTelemetry.confirmed(exchange.inputTokens(), exchange.outputTokens())
                    : ProviderUsageTelemetry.unavailable();
                var decoded = decode(new InspectedProviderOutput(guarded, usage), batch.taskInput());
                // Same physical response, not semantic cache reuse and not a fresh model call.
                return validateAndPrepare(authority, stageAttemptId, batch, decoded, request, fingerprint, CacheStatus.MISS);
            }).flatMap(prepared -> storePrepared(authority, request, prepared)));
    }

    private static ProviderUsageTelemetry durableUsage(Throwable error) {
        if (error instanceof SemanticOutputRejectedException rejected
            && rejected.usageConfirmed()) {
            return ProviderUsageTelemetry.confirmed(
                rejected.inputTokens(),
                rejected.outputTokens()
            );
        }
        if (error instanceof SemanticStageWriteException failedWrite
            && failedWrite.usageConfirmed()) {
            return ProviderUsageTelemetry.confirmed(
                failedWrite.inputTokens(),
                failedWrite.outputTokens()
            );
        }
        if (error instanceof SemanticUsagePersistenceException failedUsage) {
            return ProviderUsageTelemetry.confirmed(
                failedUsage.inputTokens(),
                failedUsage.outputTokens()
            );
        }
        return ProviderUsageTelemetry.unavailable();
    }

    private Mono<Void> recordLlmExchange(
        Command authority,
        SecuredRequest request,
        String responseText,
        String unavailableReason,
        ProviderUsageTelemetry usage,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction
            profileInstruction,
        com.svedentsov.qa.pushquality.application.PushSemanticTransportSnapshot transportSnapshot,
        com.svedentsov.qa.pushquality.application.PushSemanticGuardedResponseReceipt guardedResponseReceipt
    ) {
        PushSemanticBatchAccess access = authority.batchAccess();
        ProviderUsageTelemetry telemetry = java.util.Objects.requireNonNull(
            usage,
            "usage"
        );
        return llmExchanges.record(new PushSemanticLlmExchangePort.Exchange(
            authority.semanticExecutionId(),
            access.projectId(),
            access.runId(),
            access.semanticBatchId(),
            access.taskType().name(),
            provider.providerName(),
            request.requestOptions().modelName(),
            profileInstruction.versionBinding(),
            PushSemanticLlmExchangePort.visibleRequest(request),
            responseText,
            unavailableReason,
            telemetry.confirmed(),
            telemetry.confirmed() ? telemetry.inputTokens() : null,
            telemetry.confirmed() ? telemetry.outputTokens() : null,
            telemetry.timingsConfirmed()
                ? telemetry.inputProcessingNanos()
                : null,
            telemetry.timingsConfirmed()
                ? telemetry.outputProcessingNanos()
                : null,
            telemetry.lifecycleTimingsConfirmed()
                ? telemetry.providerTotalDurationNanos()
                : null,
            telemetry.lifecycleTimingsConfirmed()
                ? telemetry.providerLoadDurationNanos()
                : null,
            request.inferenceManifest(),
            transportSnapshot,
            com.svedentsov.qa.pushquality.application.PushSemanticRuntimeContractReceipt.capture(request),
            guardedResponseReceipt
        ));
    }

    private Mono<PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction>
    profileInstruction(
        PushSemanticBatchAccess access,
        PrivateSemanticBatch batch
    ) {
        return profilePrompts == null
            ? Mono.empty()
            : profilePrompts.resolve(access, batch);
    }

    private Mono<ExecutionCompletion> materializeCached(
        Command authority,
        UUID stageAttemptId,
        PrivateSemanticBatch batch,
        SecuredRequest securedRequest,
        FullEvaluationFingerprint fingerprint,
        PushSemanticCacheEntry entry
    ) {
        PreparedStageResult prepared;
        try {
            if (entry == null
                || !fingerprint.equals(
                entry.evaluationFingerprint()
            )) {
                throw new IllegalArgumentException(
                    "semantic cache entry binding is invalid"
                );
            }
            var grounded = groundingValidator.validate(
                outputValidator.validate(
                    authority.batchAccess(),
                    batch.taskInput(),
                    entry.output()
                )
            );
            traceGroundingNormalization(stageAttemptId, grounded);
            PushSemanticTaskOutput output = grounded.output();
            ValidatedSemanticStageResultWrite write =
                batches.validateStageResult(
                    authority.batchAccess(),
                    authority.semanticExecutionId(),
                    stageAttemptId,
                    output
                );
            prepared = new PreparedStageResult(
                write,
                CacheStatus.REUSED,
                fingerprint.digest(),
                entry.validationReceipt()
                    .sourceSecuredRequestDigest(),
                entry.validationReceipt()
                    .sourceProviderOutputDigest(),
                entry.validationReceipt()
                    .sourceProviderReasoningDiscarded(),
                0,
                0,
                false,
                entry.sourceExecutionRef(),
                entry.sourceStageAttemptRef()
            );
        } catch (RuntimeException exception) {
            return Mono.error(new SemanticOutputRejectedException(
                exception
            ));
        }
        return llmExchanges.recordCacheReuse(new PushSemanticLlmExchangePort.CacheReuse(
            authority.batchAccess().projectId(), authority.batchAccess().runId(),
            authority.batchAccess().semanticBatchId(), stageAttemptId,
            entry.sourceExecutionRef(), entry.sourceStageAttemptRef(), fingerprint.digest()))
            .then(Mono.defer(() -> storePrepared(authority, securedRequest, prepared)));
    }

    private Mono<InspectedProviderOutput> captureUsageAndInspect(
        UUID stageAttemptId,
        SecuredRequest request,
        String rawProviderEnvelope
    ) {
        ProviderUsageTelemetry usage = responses.captureUsage(
            rawProviderEnvelope
        );
        Mono<Void> persistence = usage.confirmed()
            ? budgets.recordUsage(new UsageTelemetry(
                stageAttemptId,
                usage.inputTokens(),
                usage.outputTokens()
            )).then()
            .onErrorMap(error ->
                        new SemanticUsagePersistenceException(
                            error,
                            usage
                        ))
            : Mono.empty();
        return persistence.then(Mono.fromCallable(() -> inspect(
            request,
            rawProviderEnvelope,
            usage
        )));
    }

    private InspectedProviderOutput inspect(
        SecuredRequest request,
        String rawProviderEnvelope,
        ProviderUsageTelemetry usage
    ) {
        GuardedStructuredOutput guarded;
        try {
            guarded = responses.inspectPinnedOllama(
                request,
                rawProviderEnvelope
            );
        } catch (RuntimeException exception) {
            throw new SemanticOutputRejectedException(exception, usage);
        }
        return new InspectedProviderOutput(guarded, usage);
    }

    private DecodedProviderOutput decode(
        InspectedProviderOutput inspected,
        com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
            .SemanticTaskInput taskInput
    ) {
        try {
            PushSemanticTaskOutput output = decoder.decodeGuarded(
                inspected.guarded(),
                taskInput
            );
            return new DecodedProviderOutput(
                inspected.guarded(),
                output,
                inspected.usage()
            );
        } catch (RuntimeException exception) {
            throw new SemanticOutputRejectedException(
                exception,
                inspected.usage()
            );
        }
    }

    private PreparedStageResult validateAndPrepare(
        Command authority,
        UUID stageAttemptId,
        PrivateSemanticBatch batch,
        DecodedProviderOutput decoded,
        SecuredRequest securedRequest,
        FullEvaluationFingerprint fingerprint,
        CacheStatus cacheStatus
    ) {
        try {
            var grounded = groundingValidator.validate(
                outputValidator.validate(
                    authority.batchAccess(),
                    batch.taskInput(),
                    decoded.output()
                )
            );
            traceGroundingNormalization(stageAttemptId, grounded);
            PushSemanticTaskOutput output = grounded.output();
            ValidatedSemanticStageResultWrite write =
                batches.validateStageResult(
                    authority.batchAccess(),
                    authority.semanticExecutionId(),
                    stageAttemptId,
                    output
                );
            return new PreparedStageResult(
                write,
                cacheStatus,
                fingerprint.digest(),
                securedRequest.securedRequestDigest(),
                decoded.guarded().outputDigest(),
                decoded.guarded().providerReasoningDiscarded(),
                decoded.usage().inputTokens(),
                decoded.usage().outputTokens(),
                decoded.usage().confirmed(),
                null,
                null
            );
        } catch (RuntimeException exception) {
            throw new SemanticOutputRejectedException(
                exception,
                decoded.usage()
            );
        }
    }

    private Mono<ExecutionCompletion> storePrepared(
        Command authority,
        SecuredRequest request,
        PreparedStageResult prepared
    ) {
        return Mono.defer(() -> stageResults.putIfAbsent(
                prepared.write()
            ))
            .map(result -> completion(
                authority,
                request,
                prepared,
                result
            ))
            .onErrorMap(
                error -> !(error
                    instanceof SemanticStageWriteException),
                error -> new SemanticStageWriteException(
                    error,
                    prepared.inputTokens(),
                    prepared.outputTokens(),
                    prepared.usageConfirmed()
                )
            );
    }

    private static void traceGroundingNormalization(
        UUID stageAttemptId,
        PushEvidenceGroundingValidator.GroundedOutput grounded
    ) {
        var receipt = grounded.normalizationReceipt();
        if (receipt.normalizedResultCount() == 0) {
            return;
        }
        LOGGER.info(
            "Normalized grounded perfect-score evidence: "
                + "stageAttemptId={}, validatorVersion={}, "
                + "resultCount={}, evidenceCount={}",
            stageAttemptId,
            receipt.validatorVersion(),
            receipt.normalizedResultCount(),
            receipt.removedEvidenceCount()
        );
    }

    private static ExecutionCompletion completion(
        Command authority,
        SecuredRequest request,
        PreparedStageResult prepared,
        StageResultWriteResult result
    ) {
        return new ExecutionCompletion(
            authority.semanticExecutionId(),
            authority.batchAccess().semanticBatchId(),
            authority.batchAccess().taskType(),
            result.stageResultId(),
            result.outputFingerprint(),
            prepared.write().resultCount(),
            result.replay(),
            request.securedRequestDigest(),
            prepared.sourceSecuredRequestDigest(),
            prepared.providerOutputDigest(),
            prepared.providerReasoningDiscarded(),
            prepared.inputTokens(),
            prepared.outputTokens(),
            prepared.usageConfirmed(),
            prepared.cacheStatus(),
            prepared.evaluationFingerprint(),
            prepared.cacheSourceExecutionId(),
            prepared.cacheSourceStageAttemptId()
        );
    }

    private static Result success(ExecutionCompletion completion) {
        return Result.succeeded(new SuccessDetails(
            completion.semanticExecutionId(),
            completion.semanticBatchId(),
            completion.taskType(),
            completion.stageResultId(),
            completion.outputFingerprint(),
            completion.resultCount(),
            completion.replay(),
            completion.securedRequestDigest(),
            completion.sourceSecuredRequestDigest(),
            completion.providerOutputDigest(),
            completion.providerReasoningDiscarded(),
            new TokenUsage(
                completion.inputTokens(),
                completion.outputTokens(),
                completion.usageConfirmed()
            ),
            completion.cacheStatus(),
            completion.evaluationFingerprint(),
            completion.cacheSourceExecutionId(),
            completion.cacheSourceStageAttemptId()
        ));
    }

    private static FailureDetails failure(Throwable error) {
        if (error instanceof SemanticExecutionRejectedException rejected
            && rejected.failureCode() != null) {
            return failed(rejected.failureCode(), false);
        }
        if (error instanceof ProviderCallException providerFailure) {
            return switch (providerFailure.failure()) {
                case TIMEOUT -> failed("SEMANTIC_PROVIDER_TIMEOUT", true);
                case RESPONSE_TOO_LARGE -> failed(
                    "SEMANTIC_PROVIDER_RESPONSE_TOO_LARGE",
                    false
                );
                case UNAVAILABLE, HTTP_ERROR -> failed(
                    "SEMANTIC_PROVIDER_UNAVAILABLE",
                    true
                );
            };
        }
        if (error instanceof SemanticOutputRejectedException rejected) {
            return new FailureDetails(
                rejected.failureCode(),
                false,
                new TokenUsage(
                    rejected.inputTokens(),
                    rejected.outputTokens(),
                    rejected.usageConfirmed()
                )
            );
        }
        if (error instanceof SemanticStageWriteException rejected) {
            return new FailureDetails(
                "SEMANTIC_STAGE_RESULT_WRITE_FAILED",
                true,
                new TokenUsage(
                    rejected.inputTokens(),
                    rejected.outputTokens(),
                    rejected.usageConfirmed()
                )
            );
        }
        if (error instanceof SemanticUsagePersistenceException rejected) {
            return new FailureDetails(
                "SEMANTIC_USAGE_PERSISTENCE_FAILED",
                true,
                TokenUsage.confirmed(
                    rejected.inputTokens(),
                    rejected.outputTokens()
                )
            );
        }
        return failed("SEMANTIC_EXECUTION_REJECTED", false);
    }

    private static FailureDetails failed(String failureCode, boolean retryable) {
        return new FailureDetails(
            failureCode,
            retryable,
            TokenUsage.unavailable()
        );
    }
    private record DecodedProviderOutput(
        GuardedStructuredOutput guarded,
        PushSemanticTaskOutput output,
        ProviderUsageTelemetry usage
    ) {
    }

    private record InspectedProviderOutput(
        GuardedStructuredOutput guarded,
        ProviderUsageTelemetry usage
    ) {
    }

    private record PreparedStageResult(
        ValidatedSemanticStageResultWrite write,
        CacheStatus cacheStatus,
        String evaluationFingerprint,
        String sourceSecuredRequestDigest,
        String providerOutputDigest,
        boolean providerReasoningDiscarded,
        int inputTokens,
        int outputTokens,
        boolean usageConfirmed,
        UUID cacheSourceExecutionId,
        UUID cacheSourceStageAttemptId
    ) {

        private PreparedStageResult {
            boolean reused = cacheStatus == CacheStatus.REUSED;
            if (write == null
                || cacheStatus == null
                || evaluationFingerprint == null
                || sourceSecuredRequestDigest == null
                || providerOutputDigest == null
                || inputTokens < 0
                || outputTokens < 0
                || !usageConfirmed
                && (inputTokens != 0 || outputTokens != 0)
                || (reused && (inputTokens != 0 || outputTokens != 0))
                || reused && usageConfirmed
                || reused != (cacheSourceExecutionId != null)
                || reused != (cacheSourceStageAttemptId != null)) {
                throw new IllegalArgumentException(
                    "semantic prepared result provenance is invalid"
                );
            }
        }
    }

    private record ExecutionCompletion(
        UUID semanticExecutionId,
        UUID semanticBatchId,
        SemanticTaskType taskType,
        UUID stageResultId,
        String outputFingerprint,
        int resultCount,
        boolean replay,
        String securedRequestDigest,
        String sourceSecuredRequestDigest,
        String providerOutputDigest,
        boolean providerReasoningDiscarded,
        int inputTokens,
        int outputTokens,
        boolean usageConfirmed,
        CacheStatus cacheStatus,
        String evaluationFingerprint,
        UUID cacheSourceExecutionId,
        UUID cacheSourceStageAttemptId
    ) {
    }

    private static final class SemanticExecutionRejectedException
        extends RuntimeException {

        private final SemanticExecutionViolation violation;

        private SemanticExecutionRejectedException(
            RuntimeException ignored
        ) {
            super("semantic execution contract rejected", ignored);
            this.violation = null;
        }

        private SemanticExecutionRejectedException(
            SemanticExecutionViolation violation
        ) {
            super(
                "semantic execution contract rejected: "
                    + violation.name()
            );
            this.violation = Objects.requireNonNull(
                violation,
                "violation"
            );
        }

        private String failureCode() {
            return violation == null
                ? null
                : "SEMANTIC_" + violation.name();
        }
    }

    private enum SemanticExecutionViolation {
        INFERENCE_MANIFEST_MISSING
    }

    private static final class SemanticOutputRejectedException
        extends RuntimeException {

        private final String failureCode;
        private final int inputTokens;
        private final int outputTokens;
        private final boolean usageConfirmed;

        private SemanticOutputRejectedException(RuntimeException cause) {
            this(cause, ProviderUsageTelemetry.unavailable());
        }

        private SemanticOutputRejectedException(
            RuntimeException cause,
            ProviderUsageTelemetry usage
        ) {
            super("semantic provider output rejected", cause);
            this.failureCode = outputRejectionCode(cause);
            ProviderUsageTelemetry required = java.util.Objects
                .requireNonNull(usage, "usage");
            this.inputTokens = required.inputTokens();
            this.outputTokens = required.outputTokens();
            this.usageConfirmed = required.confirmed();
        }

        private String failureCode() {
            return failureCode;
        }

        private int inputTokens() {
            return inputTokens;
        }

        private int outputTokens() {
            return outputTokens;
        }

        private boolean usageConfirmed() {
            return usageConfirmed;
        }

        private static String outputRejectionCode(
            RuntimeException cause
        ) {
            if (cause instanceof PushSemanticProviderResponseGuard
                .ProviderResponseRejectedException rejected) {
                return PushSemanticFailureCodes.providerResponse(
                    rejected.violation()
                );
            }
            if (cause instanceof PushSemanticTaskOutputDecoder
                .DecodeRejectedException rejected) {
                return PushSemanticFailureCodes.providerOutput(
                    rejected.violation()
                );
            }
            if (cause instanceof PushSemanticOutputValidator
                .ReferenceRejectedException rejected) {
                return PushSemanticFailureCodes.reference(
                    rejected.diagnosticCode()
                );
            }
            if (cause instanceof PushEvidenceGroundingValidator
                .GroundingRejectedException rejected) {
                return PushSemanticFailureCodes.grounding(
                    rejected.violation()
                );
            }
            return "SEMANTIC_PROVIDER_OUTPUT_REJECTED_VALIDATION";
        }
    }

    private static final class SemanticStageWriteException
        extends RuntimeException {

        private final int inputTokens;
        private final int outputTokens;
        private final boolean usageConfirmed;

        private SemanticStageWriteException(
            Throwable ignored,
            int inputTokens,
            int outputTokens,
            boolean usageConfirmed
        ) {
            super("semantic stage result write failed");
            if (inputTokens < 0
                || outputTokens < 0
                || !usageConfirmed
                && (inputTokens != 0 || outputTokens != 0)) {
                throw new IllegalArgumentException(
                    "semantic stage write token usage is invalid"
                );
            }
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.usageConfirmed = usageConfirmed;
        }

        private int inputTokens() {
            return inputTokens;
        }

        private int outputTokens() {
            return outputTokens;
        }

        private boolean usageConfirmed() {
            return usageConfirmed;
        }
    }

    private static final class SemanticUsagePersistenceException
        extends RuntimeException {

        private final int inputTokens;
        private final int outputTokens;

        private SemanticUsagePersistenceException(
            Throwable cause,
            ProviderUsageTelemetry usage
        ) {
            super("semantic usage persistence failed", cause);
            ProviderUsageTelemetry required = java.util.Objects
                .requireNonNull(usage, "usage");
            if (!required.confirmed()) {
                throw new IllegalArgumentException(
                    "only confirmed semantic usage can fail persistence"
                );
            }
            this.inputTokens = required.inputTokens();
            this.outputTokens = required.outputTokens();
        }

        private int inputTokens() {
            return inputTokens;
        }

        private int outputTokens() {
            return outputTokens;
        }
    }

}
