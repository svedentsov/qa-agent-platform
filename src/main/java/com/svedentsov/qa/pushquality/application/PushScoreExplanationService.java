package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
        .ScoreAggregate;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
        .SemanticAttemptBinding;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard
        .SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .PromptEnvelope;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .DimensionBreakdown;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .LlmMessage;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .LlmRequestSnapshot;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .LlmResponseSnapshot;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .ScoreExplanation;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .SemanticExchange;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .SemanticUsage;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .TraceContentState;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .VerdictBreakdown;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_LLM_TRACE_READ;
import static com.svedentsov.qa.pushquality.domain
        .PushScoreExplanationContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind.CONFLICT;

/** Authorized facade for reproducible score and private semantic provenance. */
@Service
public final class PushScoreExplanationService {

    private static final String NOT_FOUND =
            "Push evaluation score explanation not found";
    private static final String FORMULA_CODE =
            "AVERAGE_INCLUDED_ROW_SOFT_SCORE";
    private static final int ROUNDING_SCALE = 3;

    private final PushProjectScopeAuthorizer authorizer;
    private final PermissionDecisionService permissions;
    private final PushRunRepositoryPort runs;
    private final PushScoreExplanationPort explanations;
    private final PushSoftScoringAdapter scoring;
    private final PushSemanticBatchService batches;
    private final PushSemanticBatchReadPort batchReader;
    private final PushSemanticStageResultReadPort resultReader;
    private final PushProfileRunPromptMaterialResolver promptMaterials;
    private final PushSemanticProviderRequestFactory requestFactory;
    private final PushSemanticLlmExchangePort llmExchanges;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PushScoreExplanationService(
            PushProjectScopeAuthorizer authorizer,
            PermissionDecisionService permissions,
            PushRunRepositoryPort runs,
            PushScoreExplanationPort explanations,
            PushSoftScoringAdapter scoring,
            PushSemanticBatchService batches,
            PushSemanticBatchReadPort batchReader,
            PushSemanticStageResultReadPort resultReader,
            PushProfileRunPromptMaterialResolver promptMaterials,
            PushSemanticProviderRequestFactory requestFactory,
            PushSemanticLlmExchangePort llmExchanges,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.explanations = Objects.requireNonNull(
                explanations,
                "explanations"
        );
        this.scoring = Objects.requireNonNull(scoring, "scoring");
        this.batches = Objects.requireNonNull(batches, "batches");
        this.batchReader = Objects.requireNonNull(
                batchReader,
                "batchReader"
        );
        this.resultReader = Objects.requireNonNull(
                resultReader,
                "resultReader"
        );
        this.promptMaterials = Objects.requireNonNull(
                promptMaterials,
                "promptMaterials"
        );
        this.requestFactory = Objects.requireNonNull(
                requestFactory,
                "requestFactory"
        );
        this.llmExchanges = Objects.requireNonNull(
                llmExchanges,
                "llmExchanges"
        );
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ScoreExplanation> explain(UUID runId) {
        return authorized(runId)
                .flatMap(run -> Mono.zip(
                        explanations.aggregate(run.projectId(), run.id())
                                .switchIfEmpty(Mono.error(notFound())),
                        permissions.can(PUSH_QUALITY_LLM_TRACE_READ)
                ))
                .map(tuple -> explanation(tuple.getT1(), tuple.getT2()));
    }

    public Mono<SemanticExchange> exchange(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID stageAttemptId
    ) {
        return attempt(
                runId,
                rowId,
                rowEvaluationId,
                stageAttemptId
        )
                .flatMap(binding -> renderExchange(runId, binding));
    }

    private Mono<SemanticAttemptBinding> attempt(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID stageAttemptId
    ) {
        if (rowId == null
                || rowEvaluationId == null
                || stageAttemptId == null) {
            return Mono.error(notFound());
        }
        return authorized(runId)
                .flatMap(run -> permissions
                        .require(PUSH_QUALITY_LLM_TRACE_READ)
                        .then(Mono.defer(() -> explanations.findAttempt(
                                run.projectId(),
                                run.id(),
                                rowId,
                                rowEvaluationId,
                                stageAttemptId
                        ))))
                .switchIfEmpty(Mono.error(notFound()));
    }

    private ScoreExplanation explanation(
            ScoreAggregate aggregate,
            boolean traceAccess
    ) {
        BigDecimal recomputed = aggregate.includedRowCount() == 0
                ? null
                : aggregate.scoreSum().divide(
                        BigDecimal.valueOf(aggregate.includedRowCount()),
                        ROUNDING_SCALE,
                        RoundingMode.HALF_UP
                );
        boolean totalsMatch = aggregate.storedTotalScore() == null
                ? recomputed == null
                : recomputed != null
                && aggregate.storedTotalScore().compareTo(recomputed) == 0;
        int excluded = Math.subtractExact(
                aggregate.totalRowCount(),
                aggregate.includedRowCount()
        );
        List<VerdictBreakdown> verdicts = List.of(
                verdict(aggregate, "PASS"),
                verdict(aggregate, "WARN"),
                verdict(aggregate, "REVIEW"),
                verdict(aggregate, "BLOCK")
        );
        List<DimensionBreakdown> dimensions = new ArrayList<>();
        Map<String, BigDecimal> dimensionWeights =
                aggregate.dimensionWeights().isEmpty()
                        ? scoring.dimensionWeights()
                        : aggregate.dimensionWeights();
        for (Map.Entry<String, BigDecimal> weight
                : dimensionWeights.entrySet()) {
            BigDecimal average = aggregate.dimensionAverages().get(
                    weight.getKey()
            );
            dimensions.add(new DimensionBreakdown(
                    weight.getKey(),
                    weight.getValue(),
                    scaled(average),
                    contribution(aggregate, weight, average)
            ));
        }
        return new ScoreExplanation(
                CONTRACT_VERSION,
                aggregate.runId(),
                aggregate.projectId(),
                aggregate.runStatus(),
                aggregate.storedTotalScore(),
                recomputed,
                totalsMatch,
                aggregate.verdict(),
                FORMULA_CODE,
                ROUNDING_SCALE,
                RoundingMode.HALF_UP.name(),
                aggregate.scoreSum(),
                aggregate.includedRowCount(),
                excluded,
                aggregate.totalRowCount(),
                aggregate.partialFailureCount(),
                aggregate.minimumRowScore(),
                aggregate.maximumRowScore(),
                verdicts,
                dimensions,
                aggregate.scoreDefinitionVersion(),
                aggregate.thresholdVersion(),
                aggregate.hardGatePolicyVersion(),
                aggregate.versionsConsistent(),
                new SemanticUsage(
                        aggregate.semanticAttemptCount(),
                        aggregate.completedSemanticAttemptCount(),
                        aggregate.inputTokens(),
                        aggregate.outputTokens(),
                        aggregate.latencyMillis()
                ),
                traceAccess
        );
    }

    private static BigDecimal contribution(
            ScoreAggregate aggregate,
            Map.Entry<String, BigDecimal> weight,
            BigDecimal average
    ) {
        BigDecimal persisted = aggregate.dimensionContributions().get(
                weight.getKey()
        );
        if (persisted != null) {
            return scaled(persisted);
        }
        return average == null
                ? null
                : average.multiply(weight.getValue()).divide(
                        BigDecimal.valueOf(100),
                        ROUNDING_SCALE,
                        RoundingMode.HALF_UP
                );
    }

    private Mono<SemanticExchange> renderExchange(
            UUID routeRunId,
            SemanticAttemptBinding binding
    ) {
        if (!"READY".equals(binding.batchStatus())
                || !clock.instant().isBefore(binding.retentionDeadline())) {
            TraceContentState state = "EXPIRED".equals(binding.batchStatus())
                    || !clock.instant().isBefore(binding.retentionDeadline())
                    ? TraceContentState.EXPIRED
                    : TraceContentState.UNAVAILABLE;
            String reason = state == TraceContentState.EXPIRED
                    ? "PRIVATE_ARTIFACT_EXPIRED"
                    : "PRIVATE_BATCH_NOT_READY";
            return Mono.just(exchange(
                    routeRunId,
                    binding,
                    TracePart.unavailable(state, reason),
                    binding.stageResultId() == null
                            && state != TraceContentState.EXPIRED
                            ? TracePart.unavailable(
                                    TraceContentState.NOT_PRODUCED,
                                    "MODEL_RESULT_NOT_ACCEPTED"
                            )
                            : TracePart.unavailable(state, reason)
            ));
        }
        return batches.loadBatchAccess(
                        binding.projectId(),
                        binding.semanticBatchId()
                )
                .flatMap(access -> Mono.zip(
                        requestPart(access, binding),
                        responsePart(access, binding)
                ))
                .map(parts -> exchange(
                        routeRunId,
                        binding,
                        parts.getT1(),
                        parts.getT2()
                ))
                .onErrorResume(error -> Mono.just(exchange(
                        routeRunId,
                        binding,
                        TracePart.unavailable(
                                TraceContentState.UNAVAILABLE,
                                traceFailureReason(error)
                        ),
                        binding.stageResultId() == null
                                ? TracePart.unavailable(
                                        TraceContentState.NOT_PRODUCED,
                                        "MODEL_RESULT_NOT_ACCEPTED"
                                )
                                : TracePart.unavailable(
                                        TraceContentState.UNAVAILABLE,
                                        traceFailureReason(error)
                                )
                )));
    }

    private Mono<TracePart<LlmRequestSnapshot>> requestPart(
            PushSemanticBatchAccess access,
            SemanticAttemptBinding binding
    ) {
        return batchReader.read(access)
                .flatMap(batch -> promptMaterials.resolveOptional(
                                access,
                                batch
                        )
                        .flatMap(instruction -> exactReplayRequest(
                                access,
                                binding,
                                batch,
                                instruction
                        )))
                .map(this::requestSnapshot)
                .map(TracePart::available)
                .onErrorResume(error -> Mono.just(TracePart.unavailable(
                        TraceContentState.UNAVAILABLE,
                        traceFailureReason(error)
                )));
    }

    private Mono<SecuredRequest> exactReplayRequest(
            PushSemanticBatchAccess access,
            SemanticAttemptBinding binding,
            PrivateSemanticBatch batch,
            Optional<ProfileTaskInstruction> profileInstruction
    ) {
        var input = batch.taskInput();
        var instruction = profileInstruction.orElse(null);
        if (requestFactory.canReconstructExactRequest(
                access.versions(),
                input.taskType(),
                instruction
        )) {
            return Mono.fromCallable(() -> requestFactory.create(
                    binding.stageAttemptId(),
                    input,
                    instruction
            ));
        }
        UUID exchangeId = binding.semanticExecutionId() == null
                ? binding.stageAttemptId()
                : binding.semanticExecutionId();
        return llmExchanges.find(
                        access.projectId(),
                        access.runId(),
                        access.semanticBatchId(),
                        exchangeId
                )
                .switchIfEmpty(Mono.error(
                        new HistoricalPromptVersionUnavailableException()
                ))
                .flatMap(stored -> Mono.fromCallable(() -> requestFactory
                                .create(
                                        binding.stageAttemptId(),
                                        input,
                                        instruction
                                ))
                        .filter(request -> exactRecordedRequest(
                                access,
                                instruction,
                                request,
                                stored
                        ))
                        .switchIfEmpty(Mono.error(
                                new HistoricalPromptVersionUnavailableException()
                        )));
    }

    private static boolean exactRecordedRequest(
            PushSemanticBatchAccess access,
            ProfileTaskInstruction instruction,
            SecuredRequest request,
            PushSemanticLlmExchangePort.Exchange stored
    ) {
        String promptVersion = instruction == null
                ? access.versions().promptVersion()
                : instruction.versionBinding();
        return stored.taskType().equals(access.taskType().name())
                && stored.modelName().equals(
                request.requestOptions().modelName())
                && stored.promptVersion().equals(promptVersion)
                && stored.requestText().equals(
                PushSemanticLlmExchangePort.visibleRequest(request)
        );
    }

    private Mono<TracePart<LlmResponseSnapshot>> responsePart(
            PushSemanticBatchAccess access,
            SemanticAttemptBinding binding
    ) {
        if (binding.stageResultId() == null
                || binding.outputFingerprint() == null) {
            return Mono.just(TracePart.unavailable(
                    TraceContentState.NOT_PRODUCED,
                    "MODEL_RESULT_NOT_ACCEPTED"
            ));
        }
        return resultReader.read(
                        access,
                        binding.stageResultId(),
                        binding.semanticExecutionId(),
                        binding.stageAttemptId(),
                        binding.outputFingerprint()
                )
                .map(output -> responseSnapshot(
                        output,
                        binding.outputFingerprint()
                ))
                .map(TracePart::available)
                .onErrorResume(error -> Mono.just(TracePart.unavailable(
                        TraceContentState.UNAVAILABLE,
                        traceFailureReason(error)
                )));
    }

    private LlmRequestSnapshot requestSnapshot(SecuredRequest request) {
        PromptEnvelope prompt = request.promptEnvelope();
        var options = request.requestOptions();
        JsonNode schema = objectMapper.valueToTree(
                options.structuredOutputSchema().schema()
        );
        JsonNode runtime = objectMapper.valueToTree(
                options.ollamaRuntimeOptions()
        );
        return new LlmRequestSnapshot(
                options.provider().name(),
                options.modelName(),
                List.of(
                        new LlmMessage("system", prompt.systemMessage()),
                        new LlmMessage("user", prompt.userMessage())
                ),
                Objects.requireNonNull(options.maxOutputTokens()),
                options.structuredOutputSchema().name(),
                schema,
                runtime,
                options.hasTools(),
                Boolean.TRUE.equals(options.store()),
                prompt.inputDigest(),
                prompt.envelopeDigest(),
                request.securedRequestDigest()
        );
    }

    private LlmResponseSnapshot responseSnapshot(
            PushSemanticTaskOutput output,
            String outputFingerprint
    ) {
        return new LlmResponseSnapshot(
                "NORMALIZED_ACCEPTED_TYPED_RESULT",
                output.schemaVersion(),
                objectMapper.valueToTree(output),
                outputFingerprint
        );
    }

    private static SemanticExchange exchange(
            UUID routeRunId,
            SemanticAttemptBinding binding,
            TracePart<LlmRequestSnapshot> request,
            TracePart<LlmResponseSnapshot> response
    ) {
        return new SemanticExchange(
                CONTRACT_VERSION,
                routeRunId,
                binding.rowId(),
                binding.rowEvaluationId(),
                binding.stageAttemptId(),
                binding.taskType(),
                binding.attemptNumber(),
                binding.status(),
                binding.failureReasonCode(),
                binding.startedAt(),
                binding.completedAt(),
                binding.retentionDeadline(),
                request.state(),
                request.reasonCode(),
                request.value(),
                response.state(),
                response.reasonCode(),
                response.value(),
                false,
                false
        );
    }

    private Mono<Run> authorized(UUID runId) {
        if (runId == null) {
            return Mono.error(notFound());
        }
        return runs.findById(runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(run -> authorizer.requireProjectAccess(
                                run.projectId()
                        )
                        .thenReturn(run));
    }

    private static VerdictBreakdown verdict(
            ScoreAggregate aggregate,
            String code
    ) {
        return new VerdictBreakdown(
                code,
                aggregate.verdictCounts().getOrDefault(code, 0)
        );
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value == null
                ? null
                : value.setScale(ROUNDING_SCALE, RoundingMode.HALF_UP);
    }

    private static String traceFailureReason(Throwable error) {
        if (error instanceof HistoricalPromptVersionUnavailableException) {
            return "HISTORICAL_PROMPT_VERSION_UNAVAILABLE";
        }
        if (error instanceof IllegalStateException) {
            return "HISTORICAL_MATERIAL_UNAVAILABLE";
        }
        if (error instanceof IllegalArgumentException) {
            return "PRIVATE_ARTIFACT_BINDING_UNAVAILABLE";
        }
        return "PRIVATE_TRACE_READ_FAILED";
    }

    private static final class HistoricalPromptVersionUnavailableException
            extends IllegalStateException {
    }

    private static NotFoundException notFound() {
        return new NotFoundException(NOT_FOUND);
    }

    private record TracePart<T>(
            TraceContentState state,
            String reasonCode,
            T value
    ) {

        private static <T> TracePart<T> available(T value) {
            return new TracePart<>(
                    TraceContentState.AVAILABLE,
                    null,
                    Objects.requireNonNull(value, "value")
            );
        }

        private static <T> TracePart<T> unavailable(
                TraceContentState state,
                String reasonCode
        ) {
            if (state == TraceContentState.AVAILABLE) {
                throw new IllegalArgumentException(
                        "Unavailable trace part cannot be AVAILABLE"
                );
            }
            return new TracePart<>(state, reasonCode, null);
        }
    }
}
