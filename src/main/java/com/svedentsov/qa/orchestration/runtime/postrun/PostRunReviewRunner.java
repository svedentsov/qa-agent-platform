package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/** Executes post-run reviews through a durable claim/lease/fencing protocol. */
@Service
public class PostRunReviewRunner {

    private final PostRunReviewService reviewService;
    private final CompletedRunEvidenceQueryPort completedRunQuery;
    private final PostRunEvidenceAssembler evidenceAssembler;
    private final PostRunLearningReviewer reviewer;
    private final PostRunCandidateRouter candidateRouter;
    private final PostRunQualityGateEvaluator qualityGateEvaluator;
    private final PostRunReviewProperties properties;
    private final ObjectMapper objectMapper;
    private final PostRunReviewWorkRepository workRepository;
    private final PostRunReviewCandidateReceiptStore receiptStore;
    private final PostRunDeterministicPrefilter prefilter;
    private final PostRunEvidencePackageStore evidencePackageStore;
    @Autowired
    public PostRunReviewRunner(
            PostRunReviewService reviewService,
            CompletedRunEvidenceQueryPort completedRunQuery,
            PostRunEvidenceAssembler evidenceAssembler,
            PostRunLearningReviewer reviewer,
            PostRunCandidateRouter candidateRouter,
            PostRunQualityGateEvaluator qualityGateEvaluator,
            PostRunReviewProperties properties,
            ObjectMapper objectMapper,
            PostRunReviewWorkRepository workRepository,
            PostRunReviewCandidateReceiptStore receiptStore,
            PostRunDeterministicPrefilter prefilter,
            PostRunEvidencePackageStore evidencePackageStore
    ) {
        this.reviewService = Objects.requireNonNull(reviewService, "reviewService");
        this.completedRunQuery = Objects.requireNonNull(completedRunQuery, "completedRunQuery");
        this.evidenceAssembler = Objects.requireNonNull(evidenceAssembler, "evidenceAssembler");
        this.reviewer = Objects.requireNonNull(reviewer, "reviewer");
        this.candidateRouter = Objects.requireNonNull(candidateRouter, "candidateRouter");
        this.qualityGateEvaluator = Objects.requireNonNull(qualityGateEvaluator, "qualityGateEvaluator");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.workRepository = Objects.requireNonNull(workRepository, "workRepository");
        this.receiptStore = Objects.requireNonNull(receiptStore, "receiptStore");
        this.prefilter = Objects.requireNonNull(prefilter, "prefilter");
        this.evidencePackageStore = Objects.requireNonNull(evidencePackageStore, "evidencePackageStore");
    }

    Mono<PostRunReviewRecord> runClaim(PostRunReviewClaim claim, PostRunReviewRecord review) {
        if (claim == null || review == null || review.getId() == null
                || !claim.reviewId().equals(review.getId())
                || claim.generation() != generation(review)) {
            return Mono.error(new PostRunReviewLeaseLostException("Post-run claim does not match persisted work"));
        }
        Mono<PostRunReviewRecord> operation = durablePipeline(claim, review)
                .onErrorResume(error -> handleDurableFailure(claim, error));
        return withLeaseHeartbeat(claim, operation)
                .onErrorResume(PostRunReviewLeaseLostException.class, error ->
                        workRepository.acknowledgeCancellation(claim)
                                .flatMap(acknowledged -> acknowledged
                                        ? reviewService.get(claim.reviewId())
                                        : Mono.error(error)));
    }

    private Mono<PostRunReviewRecord> durablePipeline(
            PostRunReviewClaim claim,
            PostRunReviewRecord review
    ) {
        PostRunReviewRequest request = request(review);
        Mono<FrozenPostRunEvidencePackage> frozenPackage = evidencePackageStore.findByReviewId(review.getId())
                .switchIfEmpty(Mono.defer(() -> completedRunQuery.findById(review.getTrajectoryId())
                        .flatMap(trajectory -> Mono.fromCallable(() -> evidenceAssembler.assemble(trajectory, request))
                                .onErrorMap(error -> new DurableReviewFailure(
                                        PostRunReviewFailureTypes.EVIDENCE_ASSEMBLY_FAILED,
                                        true,
                                        ImprovementContractValues.safeErrorSummary(error),
                                        error
                                ))
                                .flatMap(evidence -> evidencePackageStore.freeze(
                                        claim, review, trajectory, evidence, request)))));
        return frozenPackage
                .flatMap(frozen -> {
                    if (!matchesPersistedReview(frozen, review)) {
                        return Mono.error(new PostRunEvidencePackageVerificationException(
                                "review_package_binding_mismatch",
                                "Пакет доказательств относится к другому разбору или области действия"
                        ));
                    }
                    PostRunEvidencePackage evidence = frozen.evidence();
                    String summary;
                    try {
                        summary = evidenceAssembler.evidenceSummary(evidence);
                    } catch (RuntimeException error) {
                        return Mono.error(new DurableReviewFailure(
                                PostRunReviewFailureTypes.EVIDENCE_ASSEMBLY_FAILED,
                                true,
                                ImprovementContractValues.safeErrorSummary(error),
                                error
                        ));
                    }
                    PostRunPrefilterResult result = prefilter.evaluate(evidence);
                    PostRunReviewPhase phase = hasText(review.getReviewerOutputJson())
                            ? PostRunReviewPhase.OUTPUT_PERSISTED
                            : result.reviewRequired()
                            ? PostRunReviewPhase.REVIEWING
                            : PostRunReviewPhase.FINALIZING;
                    Mono<Void> saved = requireFence(
                            workRepository.saveEvidence(claim, summary, phase), claim, "save evidence");
                    if (!frozen.allowsProductionLearning()) {
                        PostRunQualityGateResult notEvaluated = qualityGateEvaluator.evaluateFrozen(null, frozen);
                        return saved
                                .then(requireFence(
                                        workRepository.saveEvidenceGate(claim, notEvaluated),
                                        claim,
                                        "save evidence gate"
                                ))
                                .then(durableComplete(
                                        claim,
                                        PostRunReviewOutcome.NOT_EVALUATED,
                                        summary + "\nQuality gate: " + notEvaluated.reason(),
                                        "[]"
                                ));
                    }
                    return saved.then(processPrefilterResult(claim, review, frozen, summary, result));
                })
                .switchIfEmpty(Mono.defer(() -> durableNotEvaluated(
                        claim,
                        "completed_run_evidence_missing"
                )))
                .onErrorResume(PostRunEvidencePackageVerificationException.class, error ->
                        durableNotEvaluated(claim, error.reasonCode()));
    }

    private Mono<PostRunReviewRecord> processPrefilterResult(
            PostRunReviewClaim claim,
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            String evidenceSummary,
            PostRunPrefilterResult result
    ) {
        PostRunEvidencePackage evidence = frozen.evidence();
        if (!result.reviewRequired()) {
            if (result.terminalOutcome() == PostRunReviewOutcome.NO_OP) {
                return durableComplete(claim, PostRunReviewOutcome.NO_OP, evidenceSummary, "[]");
            }
            return requireFence(workRepository.skip(claim, evidenceSummary, result.reason()), claim, "skip")
                    .then(reviewService.get(claim.reviewId()));
        }
        return loadOrCreateReviewerOutput(claim, review, evidence)
                .flatMap(output -> completeDurably(claim, review, frozen, evidenceSummary, output));
    }

    private Mono<PostRunReviewerOutput> loadOrCreateReviewerOutput(
            PostRunReviewClaim claim,
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence
    ) {
        if (hasText(review.getReviewerOutputJson())) {
            return Mono.fromCallable(() -> deserializeOutput(review));
        }
        return reviewer.review(evidence)
                .timeout(properties.getReviewerTimeout())
                .flatMap(output -> {
                    if (output == null) {
                        return Mono.error(new DurableReviewFailure(
                                PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                                false,
                                "Reviewer returned empty output.",
                                null
                        ));
                    }
                    String json = serializeOutput(output);
                    String hash = sha256(json);
                    return requireFence(workRepository.saveReviewerOutput(claim, json, hash), claim, "save reviewer output")
                            .thenReturn(output);
                });
    }

    private Mono<PostRunReviewRecord> completeDurably(
            PostRunReviewClaim claim,
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            String evidenceSummary,
            PostRunReviewerOutput output
    ) {
        PostRunEvidencePackage evidence = frozen.evidence();
        if (output.outcome() == PostRunReviewOutcome.FAILED) {
            return durableFail(
                    claim,
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    output.rationale(),
                    false,
                    "[]"
            );
        }
        if (output.outcome() != PostRunReviewOutcome.CANDIDATES_CREATED) {
            return durableComplete(claim, output.outcome(), evidenceSummary, "[]");
        }
        PostRunQualityGateResult gateResult = qualityGateEvaluator.evaluateFrozen(output, frozen);
        return requireFence(
                workRepository.saveEvidenceGate(claim, gateResult), claim, "save evidence gate"
        ).then(Mono.defer(() -> {
            if (gateResult.notEvaluated()) {
                return durableComplete(
                        claim,
                        PostRunReviewOutcome.NOT_EVALUATED,
                        evidenceSummary + "\nQuality gate: " + gateResult.reason(),
                        "[]"
                );
            }
            if (gateResult.blockedBySafety()) {
                return durableComplete(
                    claim,
                    PostRunReviewOutcome.BLOCKED_BY_SAFETY,
                    evidenceSummary + "\nQuality gate: " + gateResult.reason(),
                    "[]"
                );
            }
            if (!gateResult.allowCandidates()) {
                return durableComplete(
                    claim,
                    PostRunReviewOutcome.NO_OP,
                    evidenceSummary + "\nQuality gate: " + gateResult.reason(),
                    "[]"
                );
            }
            if (properties.isShadowMode() && !properties.isCreateCandidatesInShadow()) {
                return durableComplete(
                    claim,
                    PostRunReviewOutcome.CANDIDATES_CREATED,
                    evidenceSummary + "\nShadow mode: candidate creation skipped after quality gate.",
                    shadowRefsJson(output)
                );
            }
            return requireFence(workRepository.markPhase(claim, PostRunReviewPhase.ROUTING), claim, "begin routing")
                .then(receiptStore.findComplete(review.getId(), claim.generation(), output.decisions()))
                .flatMap(existing -> existing
                        .map(Mono::just)
                        .orElseGet(() -> candidateRouter.route(review, frozen, output)
                                .flatMap(routing -> receiptStore.save(
                                        claim,
                                        output.decisions(),
                                        routing
                                ))))
                .flatMap(routing -> finalizeRouting(claim, evidenceSummary, routing));
        }));
    }

    private Mono<PostRunReviewRecord> durableNotEvaluated(
            PostRunReviewClaim claim,
            String reasonCode
    ) {
        String safeReason = hasText(reasonCode) ? reasonCode : "evidence_not_evaluated";
        PostRunQualityGateResult result = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package was not accepted: " + safeReason,
                safeReason
        );
        return requireFence(workRepository.saveEvidenceGate(claim, result), claim, "save evidence gate")
                .then(durableComplete(
                        claim,
                        PostRunReviewOutcome.NOT_EVALUATED,
                        "Post-run evidence was not evaluated: " + safeReason,
                        "[]"
                ));
    }

    private boolean matchesPersistedReview(
            FrozenPostRunEvidencePackage frozen,
            PostRunReviewRecord review
    ) {
        if (frozen == null || review == null
                || !java.util.Objects.equals(frozen.reviewId(), review.getId())
                || !java.util.Objects.equals(frozen.trajectoryId(), review.getTrajectoryId())) {
            return false;
        }
        PostRunEvidenceItem scope = frozen.items().stream()
                .filter(item -> item != null && "SCOPE_BINDING".equals(item.itemType()))
                .findFirst()
                .orElse(null);
        if (scope == null || !"VERIFIED".equals(scope.integrityStatus())) {
            return false;
        }
        Map<String, Object> payload = scope.payload();
        return sameCoordinate(review.getTenantId(), payload.get("tenantId"))
                && sameCoordinate(review.getProjectId(), payload.get("projectId"))
                && sameCoordinate(review.getWorkspaceId(), payload.get("workspaceId"))
                && sameCoordinate(review.getSessionId(), payload.get("sessionId"))
                && sameCoordinate(review.getRuntimeModeId(), payload.get("runtimeModeId"))
                && sameCoordinate(review.getRuntimeModeFingerprint(), payload.get("runtimeModeFingerprint"));
    }

    private boolean sameCoordinate(String expected, Object stored) {
        String expectedValue = expected == null ? "" : expected.trim();
        String storedValue = stored == null ? "" : String.valueOf(stored).trim();
        return expectedValue.equals(storedValue);
    }

    private Mono<PostRunReviewRecord> finalizeRouting(
            PostRunReviewClaim claim,
            String evidenceSummary,
            PostRunCandidateRoutingResult routing
    ) {
        String refsJson = routing.refsJson(objectMapper);
        if (routing.hasFailures()) {
            return durableFail(
                    claim,
                    PostRunReviewFailureTypes.CANDIDATE_ROUTING_FAILED,
                    "Post-run candidate routing had failures.",
                    true,
                    refsJson
            );
        }
        return requireFence(workRepository.markPhase(claim, PostRunReviewPhase.FINALIZING), claim, "finalize routing")
                .then(durableComplete(
                        claim,
                        PostRunReviewOutcome.CANDIDATES_CREATED,
                        evidenceSummary,
                        refsJson
                ));
    }

    private Mono<PostRunReviewRecord> durableComplete(
            PostRunReviewClaim claim,
            PostRunReviewOutcome outcome,
            String evidenceSummary,
            String refsJson
    ) {
        return requireFence(
                        workRepository.complete(claim, outcome, evidenceSummary, refsJson),
                        claim,
                        "complete"
                )
                .then(reviewService.get(claim.reviewId()));
    }

    private Mono<PostRunReviewRecord> durableFail(
            PostRunReviewClaim claim,
            String failureType,
            String message,
            boolean retryable,
            String refsJson
    ) {
        return requireFence(workRepository.fail(
                                claim,
                                failureType,
                                message,
                                retryable,
                                properties.getRetryDelay(),
                                refsJson
                        ),
                        claim,
                        "fail"
                )
                .then(reviewService.get(claim.reviewId()));
    }

    private Mono<PostRunReviewRecord> handleDurableFailure(PostRunReviewClaim claim, Throwable error) {
        if (hasCause(error, PostRunReviewLeaseLostException.class)) {
            return Mono.error(error);
        }
        if (error instanceof DurableReviewFailure failure) {
            return durableFail(
                    claim,
                    failure.failureType,
                    ImprovementContractValues.safeErrorSummary(failure),
                    failure.retryable,
                    "[]");
        }
        if (error instanceof PostRunReviewerOutputException outputError) {
            return durableFail(
                    claim,
                    outputError.failureType(),
                    ImprovementContractValues.safeErrorSummary(outputError),
                    false,
                    "[]");
        }
        if (hasCause(error, TimeoutException.class)) {
            return durableFail(
                    claim,
                    PostRunReviewFailureTypes.REVIEWER_TIMEOUT,
                    ImprovementContractValues.safeErrorSummary(error),
                    true,
                    "[]"
            );
        }
        return durableFail(
                claim,
                PostRunReviewFailureTypes.REVIEWER_UNAVAILABLE,
                ImprovementContractValues.safeErrorSummary(error),
                true,
                "[]"
        );
    }

    private Mono<PostRunReviewRecord> withLeaseHeartbeat(
            PostRunReviewClaim claim,
            Mono<PostRunReviewRecord> operation
    ) {
        Mono<Signal<PostRunReviewRecord>> terminal = operation.materialize().cache();
        Duration interval = positive(properties.getHeartbeatInterval(), Duration.ofSeconds(20));
        Mono<Void> heartbeat = Flux.interval(interval)
                .concatMap(ignored -> workRepository.heartbeat(claim, properties.getLeaseTtl()))
                .flatMap(renewed -> renewed
                        ? Mono.empty()
                        : Mono.error(new PostRunReviewLeaseLostException(
                                "Post-run review lease was lost for " + claim.reviewId()
                        )))
                .takeUntilOther(terminal)
                .then();
        return Mono.when(terminal.then(), heartbeat)
                .then(terminal.flatMap(signal -> {
                    if (signal.isOnError()) {
                        return Mono.error(signal.getThrowable());
                    }
                    if (signal.hasValue()) {
                        return Mono.just(signal.get());
                    }
                    return Mono.empty();
                }));
    }

    private Mono<Void> requireFence(
            Mono<Boolean> mutation,
            PostRunReviewClaim claim,
            String operation
    ) {
        return mutation.flatMap(updated -> updated
                ? Mono.empty()
                : Mono.error(new PostRunReviewLeaseLostException(
                        "Stale post-run claim rejected while attempting to " + operation
                                + " for " + claim.reviewId()
                )));
    }

    private PostRunReviewerOutput deserializeOutput(PostRunReviewRecord review) {
        String json = review.getReviewerOutputJson();
        String expected = review.getReviewerOutputHash();
        if (!hasText(expected) || !MessageDigest.isEqual(
                sha256(json).getBytes(StandardCharsets.US_ASCII),
                expected.getBytes(StandardCharsets.US_ASCII)
        )) {
            throw new DurableReviewFailure(
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    false,
                    "Persisted reviewer output hash mismatch",
                    null
            );
        }
        try {
            return objectMapper.readValue(json, PostRunReviewerOutput.class);
        } catch (JsonProcessingException error) {
            throw new DurableReviewFailure(
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    false,
                    "Persisted reviewer output is invalid",
                    error
            );
        }
    }

    private String serializeOutput(PostRunReviewerOutput output) {
        try {
            return objectMapper.writeValueAsString(output);
        } catch (JsonProcessingException error) {
            throw new DurableReviewFailure(
                    PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT,
                    false,
                    "Reviewer output cannot be serialized",
                    error
            );
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private String shadowRefsJson(PostRunReviewerOutput output) {
        List<PostRunCandidateRef> refs = output.decisions().stream()
                .map(decision -> new PostRunCandidateRef(
                        "agent_learning_candidate", "", decision.type().name(), decision.targetRef(), "SHADOW",
                        "Shadow mode: candidate creation skipped"))
                .toList();
        return new PostRunCandidateRoutingResult(refs).refsJson(objectMapper);
    }

    private PostRunReviewRequest request(PostRunReviewRecord review) {
        return new PostRunReviewRequest(
                review.getTrajectoryId(), review.getSourceTaskId(), review.getTenantId(), review.getProjectId(),
                review.getWorkspaceId(), review.getSessionId(), review.getRuntimeModeId(),
                review.getRuntimeModeFingerprint(), review.getSource(), false);
    }

    private long generation(PostRunReviewRecord review) {
        return review.getGeneration() == null ? 0L : review.getGeneration();
    }

    private Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static final class DurableReviewFailure extends RuntimeException {
        private final String failureType;
        private final boolean retryable;

        private DurableReviewFailure(String failureType, boolean retryable, String message, Throwable cause) {
            super(message == null || message.isBlank() ? failureType : message, cause);
            this.failureType = failureType;
            this.retryable = retryable;
        }
    }
}
