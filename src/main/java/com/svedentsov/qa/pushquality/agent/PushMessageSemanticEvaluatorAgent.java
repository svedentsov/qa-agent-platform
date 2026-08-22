package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.orchestration.execution.StepIdempotencyGuard;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.pushquality.application.PrivateSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptMaterialResolver;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.UsageTelemetry;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchReadPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushEvidenceGroundingValidator;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheEntry;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService;
import com.svedentsov.qa.pushquality.application.PushSemanticEvaluationFingerprintFactory;
import com.svedentsov.qa.pushquality.agent.PushSemanticExecutionApprovalGuard.ExecutionAuthority;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputValidator;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort.ProviderCallException;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.ProviderUsageTelemetry;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticRetryPolicy;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort.StageResultWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskOutputDecoder;
import com.svedentsov.qa.pushquality.application.ValidatedSemanticStageResultWrite;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts.FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The sole platform agent identity for push semantic evaluation.
 *
 * <p>The durable agent context remains reference-only. Private task content
 * is read only after an in-execution approval re-check, sent through the
 * secured raw-provider boundary, strictly decoded and persisted as a typed
 * stage result.</p>
 */
@Component
@AgentMetadata(
    name = PushMessageSemanticEvaluatorAgent.AGENT_NAME,
    description = PushMessageSemanticEvaluatorAgent.DESCRIPTION,
    level = AgentLevel.L3,
    category = AgentCategory.ANALYTICS,
    tags = {
        "push-quality",
        "semantic-evaluation",
        "weak-model",
        "bounded-candidates"
    },
    version = "1.1.0",
    owner = "pushquality",
    requiresApproval = true,
    permissions = {
        PushMessageSemanticEvaluatorAgent.EXECUTE_PERMISSION
    },
    tools = {},
    readScopes = {
        PushMessageSemanticEvaluatorAgent.BATCH_READ_SCOPE
    },
    writeScopes = {
        PushMessageSemanticEvaluatorAgent.STAGE_WRITE_SCOPE
    },
    externalIntegrations = {
        PushMessageSemanticEvaluatorAgent.LLM_INTEGRATION
    },
    riskLevel = "HIGH",
    contractId = PushMessageSemanticEvaluatorAgent.INPUT_CONTRACT_ID
)
public class PushMessageSemanticEvaluatorAgent implements QaAgent {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushMessageSemanticEvaluatorAgent.class
    );

    public static final String AGENT_NAME = "push-message-semantic-evaluator";
    public static final String DESCRIPTION =
        "Executes one server-selected narrow push semantic task "
            + "and returns only untrusted bounded candidates.";
    public static final String EXECUTE_PERMISSION = "PUSHQUALITY_SEMANTIC_EVALUATE";
    public static final String BATCH_READ_SCOPE = "PUSHQUALITY_SEMANTIC_BATCH_READ";
    public static final String STAGE_WRITE_SCOPE = "PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE";
    public static final String LLM_INTEGRATION = "LLM_JUDGE";
    public static final String INPUT_CONTRACT_ID =
        AGENT_NAME + "@context-v1";

    private static final String SCHEMA_DIALECT =
        "https://json-schema.org/draft/2020-12/schema";
    private static final String VERSION_PATTERN =
        "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$";
    private static final String SHA_256_PATTERN = "^[0-9a-f]{64}$";
    private static final List<String> REQUIRED_FIELDS = List.of(
        "runId",
        "projectId",
        "semanticBatchId",
        "semanticTaskType",
        "evaluationSubjectType",
        "evaluationSubjectId",
        "evaluationProfileVersion",
        "configFingerprint",
        PushSemanticExecutionApprovalGuard
            .SEMANTIC_CACHE_POLICY_KEY,
        PushSemanticExecutionApprovalGuard
            .SEMANTIC_ATTEMPT_NUMBER_KEY
    );
    private static final Set<String> BUSINESS_FIELDS =
        Set.copyOf(REQUIRED_FIELDS);
    private static final Set<String> SERVER_ENVELOPE_FIELDS = Set.of(
        "mode",
        PushSemanticExecutionApprovalGuard.APPROVAL_ID_KEY,
        StepIdempotencyGuard.IDEMPOTENCY_KEY,
        StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY,
        "workflowStepId",
        WorkflowSecurityContextKeys.REQUEST_IDENTITY,
        WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
        WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
        WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES
    );
    private static final Map<String, Object> INPUT_SCHEMA =
        createInputSchema();

    private final PushSemanticBatchService batches;
    private final PushSemanticExecutionApprovalGuard approvals;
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

    /**
     * Supports schema/registry and explicit fail-closed unit construction.
     * Spring uses the annotated runtime constructor below.
     */
    public PushMessageSemanticEvaluatorAgent() {
        this(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            PushSemanticLlmExchangePort.noOp()
        );
    }

    public PushMessageSemanticEvaluatorAgent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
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
        PushSemanticLlmExchangePort llmExchanges
    ) {
        this(
            batches,
            approvals,
            batchReader,
            requests,
            provider,
            responses,
            decoder,
            outputValidator,
            stageResults,
            semanticCache,
            fingerprints,
            budgets,
            profilePrompts,
            llmExchanges,
            new PushEvidenceGroundingValidator()
        );
    }

    @Autowired
    public PushMessageSemanticEvaluatorAgent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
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
        this.batches = batches;
        this.approvals = approvals;
        this.batchReader = batchReader;
        this.requests = requests;
        this.provider = provider;
        this.responses = responses;
        this.decoder = decoder;
        this.outputValidator = outputValidator;
        this.groundingValidator = Objects.requireNonNull(
            groundingValidator,
            "groundingValidator"
        );
        this.stageResults = stageResults;
        this.semanticCache = semanticCache;
        this.fingerprints = fingerprints;
        this.budgets = budgets;
        this.profilePrompts = profilePrompts;
        this.llmExchanges = Objects.requireNonNull(
            llmExchanges,
            "llmExchanges"
        );
    }

    public PushMessageSemanticEvaluatorAgent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort batchReader,
        PushSemanticProviderRequestFactory requests,
        PushSemanticProviderPort provider,
        PushSemanticProviderResponseGuard responses,
        PushSemanticTaskOutputDecoder decoder,
        PushSemanticOutputValidator outputValidator,
        PushSemanticStageResultPort stageResults,
        PushSemanticCacheService semanticCache,
        PushSemanticEvaluationFingerprintFactory fingerprints,
        SemanticBudgetLedgerPort budgets
    ) {
        this(
            batches,
            approvals,
            batchReader,
            requests,
            provider,
            responses,
            decoder,
            outputValidator,
            stageResults,
            semanticCache,
            fingerprints,
            budgets,
            null,
            PushSemanticLlmExchangePort.noOp()
        );
    }

    public PushMessageSemanticEvaluatorAgent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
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
        PushProfileRunPromptMaterialResolver profilePrompts
    ) {
        this(
            batches,
            approvals,
            batchReader,
            requests,
            provider,
            responses,
            decoder,
            outputValidator,
            stageResults,
            semanticCache,
            fingerprints,
            budgets,
            profilePrompts,
            PushSemanticLlmExchangePort.noOp()
        );
    }

    @Override
    public String getName() {
        return AGENT_NAME;
    }

    @Override
    public String getDescription() {
        return DESCRIPTION;
    }

    @Override
    public Map<String, Object> getInputSchema() {
        return INPUT_SCHEMA;
    }

    @Override
    public boolean canHandle(AgentContext context) {
        if (context == null) {
            return false;
        }
        Map<String, Object> payload = context.payload();
        if (!payload.keySet().stream().allMatch(
            PushMessageSemanticEvaluatorAgent::isAllowedContextKey
        )) {
            return false;
        }
        String runId = canonicalUuid(payload.get("runId"));
        String projectId = canonicalUuid(payload.get("projectId"));
        String batchId = canonicalUuid(payload.get("semanticBatchId"));
        String subjectId = canonicalUuid(
            payload.get("evaluationSubjectId")
        );
        String taskType = exactText(payload.get("semanticTaskType"));
        String subjectType = exactText(
            payload.get("evaluationSubjectType")
        );
        String profileVersion = exactText(
            payload.get("evaluationProfileVersion")
        );
        String configFingerprint = exactText(
            payload.get("configFingerprint")
        );
        String cachePolicy = exactText(payload.get(
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_CACHE_POLICY_KEY
        ));
        Integer attemptNumber = exactAttemptNumber(payload.get(
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_ATTEMPT_NUMBER_KEY
        ));
        String approvalId = payload.containsKey(
            PushSemanticExecutionApprovalGuard.APPROVAL_ID_KEY
        )
            ? canonicalUuid(payload.get(
            PushSemanticExecutionApprovalGuard.APPROVAL_ID_KEY
        ))
            : null;
        if (runId == null
            || projectId == null
            || batchId == null
            || subjectId == null
            || !validTaskType(taskType)
            || !validSubjectType(subjectType)
            || profileVersion == null
            || !profileVersion.matches(VERSION_PATTERN)
            || configFingerprint == null
            || !configFingerprint.matches(SHA_256_PATTERN)
            || !validCachePolicy(cachePolicy)
            || attemptNumber == null
            || payload.containsKey(
            PushSemanticExecutionApprovalGuard.APPROVAL_ID_KEY
        ) && approvalId == null) {
            return false;
        }
        return !"BATCH_RUN".equals(subjectType)
            || runId.equals(subjectId);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        if (!canHandle(context)) {
            return Mono.just(failure(
                "SEMANTIC_AGENT_CONTEXT_INVALID",
                false
            ));
        }
        if (!runtimeAvailable()) {
            return Mono.just(failure(
                "SEMANTIC_EXECUTION_GUARD_UNAVAILABLE",
                false
            ));
        }
        ContextReference reference;
        try {
            reference = ContextReference.from(context);
        } catch (IllegalArgumentException exception) {
            return Mono.just(failure(
                "SEMANTIC_AGENT_CONTEXT_INVALID",
                false
            ));
        }
        return batches.loadBatchAccess(
                reference.projectId(),
                reference.semanticBatchId()
            )
            .map(access -> requireBinding(reference, access))
            .flatMap(access -> approvals.reauthorize(
                context,
                access
            ))
            .flatMap(authority -> batchReader.read(
                    authority.batchAccess()
                )
                .flatMap(batch -> profileInstruction(
                    authority.batchAccess(),
                    batch
                )
                    .flatMap(instruction -> executeApproved(
                        authority,
                        batch,
                        instruction
                    ))
                    .switchIfEmpty(Mono.error(
                        new SemanticExecutionRejectedException(
                            new IllegalStateException(
                                "Exact stored evaluator prompt is unavailable"
                            )
                        )
                    ))))
            .map(PushMessageSemanticEvaluatorAgent::success)
            .onErrorResume(error -> {
                LOGGER.warn(
                    "Push semantic evaluation failed for task {}",
                    reference.taskType(),
                    error
                );
                return Mono.just(failure(error));
            });
    }

    private Mono<ExecutionCompletion> executeApproved(
        ExecutionAuthority authority,
        PrivateSemanticBatch batch,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction
            profileInstruction
    ) {
        UUID stageAttemptId = authority.semanticExecutionId();
        SecuredRequest securedRequest;
        FullEvaluationFingerprint fingerprint;
        try {
            securedRequest = requests.create(
                stageAttemptId,
                batch.taskInput(),
                profileInstruction,
                authority.attemptNumber()
            );
            fingerprint = fingerprints.create(
                authority.batchAccess(),
                batch.taskInput()
            );
        } catch (RuntimeException exception) {
            return Mono.error(new SemanticExecutionRejectedException(
                exception
            ));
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
        return provider.execute(securedRequest)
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
                profileInstruction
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
                profileInstruction
            )
                .onErrorResume(ignored -> Mono.empty())
                .then(Mono.error(error)));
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
        ExecutionAuthority authority,
        SecuredRequest request,
        String responseText,
        String unavailableReason,
        ProviderUsageTelemetry usage,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction
            profileInstruction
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
                : null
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
        ExecutionAuthority authority,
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
        return storePrepared(
            authority,
            securedRequest,
            prepared
        );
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
        ExecutionAuthority authority,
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
        ExecutionAuthority authority,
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
        ExecutionAuthority authority,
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

    private static AgentResult success(ExecutionCompletion completion) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(
            "semanticExecutionId",
            completion.semanticExecutionId().toString()
        );
        details.put(
            "semanticBatchId",
            completion.semanticBatchId().toString()
        );
        details.put(
            "semanticTaskType",
            completion.taskType().name()
        );
        details.put(
            "stageResultId",
            completion.stageResultId().toString()
        );
        details.put(
            "outputFingerprint",
            completion.outputFingerprint()
        );
        details.put("resultCount", completion.resultCount());
        details.put("replay", completion.replay());
        details.put(
            "securedRequestDigest",
            completion.securedRequestDigest()
        );
        details.put(
            "providerOutputDigest",
            completion.providerOutputDigest()
        );
        details.put(
            "providerReasoningDiscarded",
            completion.providerReasoningDiscarded()
        );
        details.put("inputTokens", completion.inputTokens());
        details.put("outputTokens", completion.outputTokens());
        details.put("usageConfirmed", completion.usageConfirmed());
        details.put(
            "sourceSecuredRequestDigest",
            completion.sourceSecuredRequestDigest()
        );
        details.put("cacheStatus", completion.cacheStatus().name());
        details.put(
            "evaluationFingerprint",
            completion.evaluationFingerprint()
        );
        details.put(
            "cacheSourceExecutionId",
            completion.cacheSourceExecutionId() == null
                ? null
                : completion.cacheSourceExecutionId().toString()
        );
        details.put(
            "cacheSourceStageAttemptId",
            completion.cacheSourceStageAttemptId() == null
                ? null
                : completion.cacheSourceStageAttemptId()
                .toString()
        );
        return new AgentResult(
            AGENT_NAME,
            AgentResult.Status.SUCCESS,
            "Semantic stage result validated and stored.",
            details
        );
    }

    private static AgentResult failure(Throwable error) {
        if (error instanceof ProviderCallException providerFailure) {
            return switch (providerFailure.failure()) {
                case TIMEOUT -> failure(
                    "SEMANTIC_PROVIDER_TIMEOUT",
                    true
                );
                case RESPONSE_TOO_LARGE -> failure(
                    "SEMANTIC_PROVIDER_RESPONSE_TOO_LARGE",
                    false
                );
                case UNAVAILABLE, HTTP_ERROR -> failure(
                    "SEMANTIC_PROVIDER_UNAVAILABLE",
                    true
                );
            };
        }
        if (error instanceof SemanticOutputRejectedException) {
            SemanticOutputRejectedException rejected =
                (SemanticOutputRejectedException) error;
            return failure(
                rejected.failureCode(),
                false,
                rejected.inputTokens(),
                rejected.outputTokens(),
                rejected.usageConfirmed()
            );
        }
        if (error instanceof SemanticStageWriteException rejected) {
            return failure(
                "SEMANTIC_STAGE_RESULT_WRITE_FAILED",
                true,
                rejected.inputTokens(),
                rejected.outputTokens(),
                rejected.usageConfirmed()
            );
        }
        if (error instanceof SemanticUsagePersistenceException rejected) {
            return failure(
                "SEMANTIC_USAGE_PERSISTENCE_FAILED",
                true,
                rejected.inputTokens(),
                rejected.outputTokens(),
                true
            );
        }
        return failure("SEMANTIC_EXECUTION_REJECTED", false);
    }

    private static AgentResult failure(
        String failureCode,
        boolean retryable
    ) {
        return failure(failureCode, retryable, 0, 0, false);
    }

    private static AgentResult failure(
        String failureCode,
        boolean retryable,
        int inputTokens,
        int outputTokens,
        boolean usageConfirmed
    ) {
        if (inputTokens < 0
            || outputTokens < 0
            || !usageConfirmed
            && (inputTokens != 0 || outputTokens != 0)) {
            throw new IllegalArgumentException(
                "semantic failure token usage is invalid"
            );
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("failureCode", failureCode);
        details.put("retryable", retryable);
        details.put("usageConfirmed", usageConfirmed);
        details.put("inputTokens", inputTokens);
        details.put("outputTokens", outputTokens);
        return new AgentResult(
            AGENT_NAME,
            AgentResult.Status.FAILURE,
            "Semantic evaluation did not produce a stage result.",
            details
        );
    }

    private boolean runtimeAvailable() {
        return batches != null
            && approvals != null
            && batchReader != null
            && requests != null
            && provider != null
            && responses != null
            && decoder != null
            && outputValidator != null
            && groundingValidator != null
            && stageResults != null
            && semanticCache != null
            && fingerprints != null
            && budgets != null
            && profilePrompts != null;
    }

    private static PushSemanticBatchAccess requireBinding(
        ContextReference reference,
        PushSemanticBatchAccess access
    ) {
        if (!reference.projectId().equals(access.projectId())
            || !reference.runId().equals(access.runId())
            || !reference.semanticBatchId().equals(
            access.semanticBatchId()
        )
            || reference.taskType() != access.taskType()
            || reference.subjectType()
            != access.evaluationSubjectType()
            || !reference.subjectId().equals(
            access.evaluationSubjectId()
        )
            || !reference.profileVersion().equals(
            access.versions().evaluationProfileVersion()
        )
            || !reference.configFingerprint().equals(
            access.configFingerprint()
        )) {
            throw new IllegalArgumentException(
                "semantic execution context does not match its batch"
            );
        }
        return access;
    }

    private record ContextReference(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        SemanticTaskType taskType,
        PushSemanticBatchAccess.EvaluationSubjectType subjectType,
        UUID subjectId,
        String profileVersion,
        String configFingerprint
    ) {

        private static ContextReference from(AgentContext context) {
            Map<String, Object> payload = context.payload();
            return new ContextReference(
                UUID.fromString((String) payload.get("projectId")),
                UUID.fromString((String) payload.get("runId")),
                UUID.fromString(
                    (String) payload.get("semanticBatchId")
                ),
                SemanticTaskType.valueOf(
                    (String) payload.get("semanticTaskType")
                ),
                PushSemanticBatchAccess.EvaluationSubjectType
                    .valueOf((String) payload.get(
                        "evaluationSubjectType"
                    )),
                UUID.fromString(
                    (String) payload.get("evaluationSubjectId")
                ),
                (String) payload.get("evaluationProfileVersion"),
                (String) payload.get("configFingerprint")
            );
        }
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

        private SemanticExecutionRejectedException(
            RuntimeException ignored
        ) {
            super("semantic execution contract rejected");
        }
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
                return "SEMANTIC_PROVIDER_RESPONSE_REJECTED_"
                    + rejected.violation().name();
            }
            if (cause instanceof PushSemanticTaskOutputDecoder
                .DecodeRejectedException rejected) {
                return "SEMANTIC_PROVIDER_OUTPUT_REJECTED_"
                    + rejected.violation().name();
            }
            if (cause instanceof PushSemanticOutputValidator
                .ReferenceRejectedException rejected) {
                return "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                    + rejected.diagnosticCode();
            }
            if (cause instanceof PushEvidenceGroundingValidator
                .GroundingRejectedException rejected) {
                return "SEMANTIC_OUTPUT_REJECTED_GROUNDING_"
                    + rejected.violation().name();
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

    private static Map<String, Object> createInputSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("runId", uuidReference(
            "Immutable evaluation run reference."
        ));
        properties.put("projectId", uuidReference(
            "Authorized project reference."
        ));
        properties.put("semanticBatchId", uuidReference(
            "Server-authored semantic batch reference."
        ));
        properties.put("semanticTaskType", Map.of(
            "type", "string",
            "enum", List.of(
                SemanticTaskType.CLAIM_EXTRACT.name(),
                SemanticTaskType
                    .LANGUAGE_RELATION_EVALUATE
                    .name(),
                SemanticTaskType.TONE_SAFETY_CLASSIFY.name(),
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE.name(),
                SemanticTaskType.FINDING_VERIFY.name()
            )
        ));
        properties.put("evaluationSubjectType", Map.of(
            "type", "string",
            "enum", List.of("BATCH_RUN", "ROW_REVISION")
        ));
        properties.put("evaluationSubjectId", uuidReference(
            "Run or row-evaluation subject reference."
        ));
        properties.put("evaluationProfileVersion", Map.of(
            "type", "string",
            "pattern", VERSION_PATTERN,
            "maxLength", 160
        ));
        properties.put("configFingerprint", Map.of(
            "type", "string",
            "pattern", SHA_256_PATTERN,
            "minLength", 64,
            "maxLength", 64
        ));
        properties.put(
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_CACHE_POLICY_KEY,
            Map.of(
                "type", "string",
                "enum", List.of(
                    SemanticCachePolicy.ALLOW_REUSE.name(),
                    SemanticCachePolicy.BYPASS.name()
                )
            )
        );
        properties.put(
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_ATTEMPT_NUMBER_KEY,
            Map.of(
                "type", "integer",
                "minimum", 1,
                "maximum", 2
            )
        );
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", SCHEMA_DIALECT);
        schema.put(
            "$id",
            "urn:qa-agent-platform:"
                + INPUT_CONTRACT_ID
        );
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        schema.put("required", REQUIRED_FIELDS);
        schema.put(
            "properties",
            Collections.unmodifiableMap(properties)
        );
        return Collections.unmodifiableMap(schema);
    }

    private static Map<String, Object> uuidReference(
        String description
    ) {
        return Map.of(
            "type", "string",
            "format", "uuid",
            "minLength", 36,
            "maxLength", 36,
            "description", description
        );
    }

    private static boolean isAllowedContextKey(String key) {
        return BUSINESS_FIELDS.contains(key)
            || SERVER_ENVELOPE_FIELDS.contains(key);
    }

    private static String exactText(Object value) {
        if (!(value instanceof String text)
            || text.isBlank()
            || !text.equals(text.trim())) {
            return null;
        }
        return text;
    }

    private static String canonicalUuid(Object value) {
        String text = exactText(value);
        if (text == null) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(text);
            return parsed.toString().equalsIgnoreCase(text)
                ? parsed.toString()
                : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Integer exactAttemptNumber(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        int attemptNumber = number.intValue();
        return number.doubleValue() == attemptNumber
            && attemptNumber >= 1
            && attemptNumber <= PushSemanticRetryPolicy.MAX_ATTEMPTS
            ? attemptNumber
            : null;
    }

    private static boolean validTaskType(String value) {
        if (value == null) {
            return false;
        }
        try {
            SemanticTaskType.valueOf(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean validSubjectType(String value) {
        return "BATCH_RUN".equals(value)
            || "ROW_REVISION".equals(value);
    }

    private static boolean validCachePolicy(String value) {
        if (value == null) {
            return false;
        }
        try {
            SemanticCachePolicy.valueOf(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
