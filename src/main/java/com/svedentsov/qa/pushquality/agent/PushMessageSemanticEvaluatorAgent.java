package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.orchestration.execution.StepIdempotencyGuard;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentExecutionService;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Command;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.SuccessDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticRetryPolicy;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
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
 * <p>The durable agent context remains reference-only. This host adapter
 * validates the business references and repeats the durable approval check
 * before handing the typed command to the module-owned execution service.</p>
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
    private final PushSemanticAgentExecutionService execution;

    @Autowired
    public PushMessageSemanticEvaluatorAgent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticAgentExecutionService execution
    ) {
        this.batches = Objects.requireNonNull(batches, "batches");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
        this.execution = Objects.requireNonNull(execution, "execution");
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
        return execute(context, false);
    }

    /** Re-authorized application of a saved response; cannot invoke the provider or cache substitute. */
    public Mono<AgentResult> recoverStoredResponse(AgentContext context) {
        return execute(context, true);
    }

    private Mono<AgentResult> execute(
        AgentContext context,
        boolean recoveryOnly
    ) {
        if (!canHandle(context)) {
            return Mono.just(failure(
                "SEMANTIC_AGENT_CONTEXT_INVALID",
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
            .flatMap(access -> approvals.reauthorize(context, access))
            .flatMap(authority -> execution.execute(
                new Command(
                    authority.approvalId(),
                    authority.semanticExecutionId(),
                    authority.batchAccess(),
                    authority.semanticCachePolicy(),
                    authority.attemptNumber()
                ),
                recoveryOnly
            ))
            .map(PushMessageSemanticEvaluatorAgent::toAgentResult)
            .onErrorResume(error -> {
                LOGGER.warn(
                    "Push semantic evaluation failed for task {}",
                    reference.taskType(),
                    error
                );
                return Mono.just(failure(
                    "SEMANTIC_EXECUTION_REJECTED",
                    false
                ));
            });
    }

    private static AgentResult toAgentResult(Result result) {
        return switch (result.status()) {
            case SUCCESS -> success(result.success());
            case FAILURE -> failure(result.failure());
            case PENDING -> new AgentResult(
                AGENT_NAME,
                AgentResult.Status.PENDING,
                "Semantic evaluation is pending.",
                Map.of()
            );
        };
    }

    private static AgentResult success(SuccessDetails success) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(
            "semanticExecutionId",
            success.semanticExecutionId().toString()
        );
        details.put(
            "semanticBatchId",
            success.semanticBatchId().toString()
        );
        details.put(
            "semanticTaskType",
            success.taskType().name()
        );
        details.put("stageResultId", success.stageResultId().toString());
        details.put("outputFingerprint", success.outputFingerprint());
        details.put("resultCount", success.resultCount());
        details.put("replay", success.replay());
        details.put("securedRequestDigest", success.securedRequestDigest());
        details.put(
            "providerOutputDigest",
            success.providerOutputDigest()
        );
        details.put(
            "providerReasoningDiscarded",
            success.providerReasoningDiscarded()
        );
        details.put("inputTokens", success.usage().inputTokens());
        details.put("outputTokens", success.usage().outputTokens());
        details.put("usageConfirmed", success.usage().confirmed());
        details.put(
            "sourceSecuredRequestDigest",
            success.sourceSecuredRequestDigest()
        );
        details.put("cacheStatus", success.cacheStatus().name());
        details.put("evaluationFingerprint", success.evaluationFingerprint());
        details.put(
            "cacheSourceExecutionId",
            success.cacheSourceExecutionId() == null
                ? null
                : success.cacheSourceExecutionId().toString()
        );
        details.put(
            "cacheSourceStageAttemptId",
            success.cacheSourceStageAttemptId() == null
                ? null
                : success.cacheSourceStageAttemptId().toString()
        );
        return new AgentResult(
            AGENT_NAME,
            AgentResult.Status.SUCCESS,
            "Semantic stage result validated and stored.",
            details
        );
    }

    private static AgentResult failure(FailureDetails failure) {
        return failure(
            failure.failureCode(),
            failure.retryable(),
            failure.usage().inputTokens(),
            failure.usage().outputTokens(),
            failure.usage().confirmed()
        );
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
