package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.agent.orchestration.execution.StepIdempotencyGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Command;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticExecutionApprovalPort;
import com.svedentsov.qa.pushquality.application.PushSemanticRetryPolicy;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Converts durable push approval into a minimal server-owned agent context.
 */
@Component
public final class PushSemanticExecutionApprovalGuard {

    public static final String WORKLOAD_IDENTITY = "pushquality-semantic-workload";
    public static final String APPROVAL_ID_KEY = "approvalId";
    public static final String SEMANTIC_CACHE_POLICY_KEY = "semanticCachePolicy";
    public static final String SEMANTIC_ATTEMPT_NUMBER_KEY =
        "semanticAttemptNumber";

    private final PushSemanticExecutionApprovalPort approvals;

    public PushSemanticExecutionApprovalGuard(
        PushSemanticExecutionApprovalPort approvals
    ) {
        this.approvals = Objects.requireNonNull(approvals, "approvals");
    }

    public Mono<ApprovedInvocation> authorize(Command command) {
        Objects.requireNonNull(command, "command");
        return approvals.requireActive(
                command.approvalId(),
                command.batchAccess()
            )
            .thenReturn(new ApprovedInvocation(
                command.approvalId(),
                command.semanticExecutionId(),
                securedContext(command)
            ));
    }

    /**
     * Re-checks the durable approval from inside agent execution.
     *
     * <p>The supplied context must be byte-for-byte equivalent at the
     * structured-value level to the context this guard would issue for the
     * loaded batch. This prevents a caller from changing a reference or
     * authority field between the outer invocation and the private read.</p>
     */
    public Mono<ExecutionAuthority> reauthorize(
        AgentContext context,
        PushSemanticBatchAccess batchAccess
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(batchAccess, "batchAccess");
        Command command = commandFrom(context, batchAccess);
        AgentContext normalized;
        try {
            normalized = withoutVerifiedPipelineEnvelope(
                context,
                command
            );
        } catch (IllegalArgumentException exception) {
            return Mono.error(exception);
        }
        if (!securedContext(command).equals(normalized)) {
            return Mono.error(new IllegalArgumentException(
                "semantic execution context binding is invalid"
            ));
        }
        return approvals.requireActive(
                command.approvalId(),
                batchAccess
            )
            .thenReturn(new ExecutionAuthority(
                command.approvalId(),
                command.semanticExecutionId(),
                batchAccess,
                command.semanticCachePolicy(),
                command.attemptNumber()
            ));
    }

    private static AgentContext withoutVerifiedPipelineEnvelope(
        AgentContext context,
        Command command
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(
            context.payload()
        );
        Object idempotencyKey = payload.remove(
            StepIdempotencyGuard.IDEMPOTENCY_KEY
        );
        Object workflowKey = payload.remove(
            StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY
        );
        Object workflowStepId = payload.remove("workflowStepId");
        if (idempotencyKey == null
            && workflowKey == null
            && workflowStepId == null) {
            return context;
        }
        String agent = PushMessageSemanticEvaluatorAgent.AGENT_NAME;
        String expectedKey = command.semanticExecutionId()
            + ":" + agent + ":" + agent;
        if (!expectedKey.equals(idempotencyKey)
            || !expectedKey.equals(workflowKey)
            || !agent.equals(workflowStepId)) {
            throw new IllegalArgumentException(
                "semantic execution pipeline envelope is invalid"
            );
        }
        return new AgentContext(
            context.sessionId(),
            context.traceId(),
            payload
        );
    }

    private static AgentContext securedContext(Command command) {
        PushSemanticBatchAccess access = command.batchAccess();
        Map<String, Object> business = new LinkedHashMap<>();
        business.put("runId", access.runId().toString());
        business.put("projectId", access.projectId().toString());
        business.put(
            "semanticBatchId",
            access.semanticBatchId().toString()
        );
        business.put("semanticTaskType", access.taskType().name());
        business.put(
            "evaluationSubjectType",
            access.evaluationSubjectType().name()
        );
        business.put(
            "evaluationSubjectId",
            access.evaluationSubjectId().toString()
        );
        business.put(
            "evaluationProfileVersion",
            access.versions().evaluationProfileVersion()
        );
        business.put(
            "configFingerprint",
            access.configFingerprint()
        );
        business.put(
            SEMANTIC_CACHE_POLICY_KEY,
            command.semanticCachePolicy().name()
        );
        business.put(
            SEMANTIC_ATTEMPT_NUMBER_KEY,
            command.attemptNumber()
        );

        RequestIdentity identity = RequestIdentity.serverFixed(
            WORKLOAD_IDENTITY,
            WORKLOAD_IDENTITY,
            List.of(),
            List.of(
                PushMessageSemanticEvaluatorAgent
                    .EXECUTE_PERMISSION
            ),
            List.of(access.projectId().toString()),
            List.of()
        );
        WorkflowAclGrant grant = new WorkflowAclGrant(
            List.of(
                PushMessageSemanticEvaluatorAgent
                    .EXECUTE_PERMISSION
            ),
            List.of(
                PushMessageSemanticEvaluatorAgent
                    .BATCH_READ_SCOPE
            ),
            List.of(
                PushMessageSemanticEvaluatorAgent
                    .STAGE_WRITE_SCOPE
            ),
            List.of("push-semantic-execution-approval-v1")
        );
        Map<String, Object> secured =
            WorkflowSecurityContext.applyAuthoritativeIdentity(
                business,
                identity,
                grant
            );
        secured.put("mode", "AGENT");
        secured.put(
            APPROVAL_ID_KEY,
            command.approvalId().toString()
        );
        return new AgentContext(
            command.semanticExecutionId(),
            "push-semantic:" + command.semanticExecutionId(),
            secured
        );
    }

    private static Command commandFrom(
        AgentContext context,
        PushSemanticBatchAccess batchAccess
    ) {
        UUID executionId = context.sessionId();
        Object approvalValue = context.payload().get(APPROVAL_ID_KEY);
        if (executionId == null || !(approvalValue instanceof String text)) {
            throw new IllegalArgumentException(
                "semantic execution approval context is invalid"
            );
        }
        try {
            UUID approvalId = UUID.fromString(text);
            if (!approvalId.toString().equalsIgnoreCase(text)) {
                throw new IllegalArgumentException();
            }
            return new Command(
                approvalId,
                executionId,
                batchAccess,
                SemanticCachePolicy.valueOf(requiredString(
                    context,
                    SEMANTIC_CACHE_POLICY_KEY
                )),
                requiredAttemptNumber(context)
            );
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "semantic execution approval context is invalid"
            );
        }
    }

    private static String requiredString(
        AgentContext context,
        String key
    ) {
        Object value = context.payload().get(key);
        if (!(value instanceof String text)
            || text.isBlank()
            || !text.equals(text.trim())) {
            throw new IllegalArgumentException(
                "semantic execution context field is invalid"
            );
        }
        return text;
    }

    private static int requiredAttemptNumber(AgentContext context) {
        Object value = context.payload().get(
            SEMANTIC_ATTEMPT_NUMBER_KEY
        );
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(
                "semantic execution attempt number is invalid"
            );
        }
        int attemptNumber = number.intValue();
        if (number.doubleValue() != attemptNumber
            || attemptNumber < 1
            || attemptNumber > PushSemanticRetryPolicy.MAX_ATTEMPTS) {
            throw new IllegalArgumentException(
                "semantic execution attempt number is invalid"
            );
        }
        return attemptNumber;
    }

    /**
     * Private-constructor capability consumed only by the approved invoker.
     */
    public static final class ApprovedInvocation {

        private final UUID approvalId;
        private final UUID semanticExecutionId;
        private final AgentContext context;

        private ApprovedInvocation(
            UUID approvalId,
            UUID semanticExecutionId,
            AgentContext context
        ) {
            this.approvalId = approvalId;
            this.semanticExecutionId = semanticExecutionId;
            this.context = context;
        }

        public UUID approvalId() {
            return approvalId;
        }

        public UUID semanticExecutionId() {
            return semanticExecutionId;
        }

        public AgentContext context() {
            return context;
        }

        @Override
        public String toString() {
            return "ApprovedInvocation[approvalId="
                + approvalId
                + ", semanticExecutionId=" + semanticExecutionId
                + ", context=[REFERENCE_ONLY]]";
        }
    }

    /**
     * Opaque authority that can exist only after the in-agent durable check.
     */
    public static final class ExecutionAuthority {

        private final UUID approvalId;
        private final UUID semanticExecutionId;
        private final PushSemanticBatchAccess batchAccess;
        private final SemanticCachePolicy semanticCachePolicy;
        private final int attemptNumber;

        private ExecutionAuthority(
            UUID approvalId,
            UUID semanticExecutionId,
            PushSemanticBatchAccess batchAccess,
            SemanticCachePolicy semanticCachePolicy,
            int attemptNumber
        ) {
            this.approvalId = approvalId;
            this.semanticExecutionId = semanticExecutionId;
            this.batchAccess = batchAccess;
            this.semanticCachePolicy = semanticCachePolicy;
            this.attemptNumber = attemptNumber;
        }

        public UUID approvalId() {
            return approvalId;
        }

        public UUID semanticExecutionId() {
            return semanticExecutionId;
        }

        public PushSemanticBatchAccess batchAccess() {
            return batchAccess;
        }

        public SemanticCachePolicy semanticCachePolicy() {
            return semanticCachePolicy;
        }

        public int attemptNumber() {
            return attemptNumber;
        }

        @Override
        public String toString() {
            return "ExecutionAuthority[approvalId=" + approvalId
                + ", semanticExecutionId=" + semanticExecutionId
                + ", batchAccess=[REFERENCE_ONLY]]";
        }
    }
}
