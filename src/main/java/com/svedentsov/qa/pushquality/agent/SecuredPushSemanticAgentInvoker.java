package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.pushquality.agent.PushSemanticExecutionApprovalGuard.ApprovedInvocation;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * The only push-quality entry point into the platform agent runtime.
 */
@Component
public final class SecuredPushSemanticAgentInvoker implements PushSemanticAgentInvoker {

    private final PushSemanticExecutionApprovalGuard approvalGuard;
    private final AgentPipelineExecutionService pipelines;
    private final PushMessageSemanticEvaluatorAgent agent;
    private final PushSemanticAgentResultAdapter results;

    public SecuredPushSemanticAgentInvoker(
        PushSemanticExecutionApprovalGuard approvalGuard,
        AgentPipelineExecutionService pipelines,
        PushMessageSemanticEvaluatorAgent agent,
        PushSemanticAgentResultAdapter results
    ) {
        this.approvalGuard = Objects.requireNonNull(
            approvalGuard,
            "approvalGuard"
        );
        this.pipelines = Objects.requireNonNull(pipelines, "pipelines");
        this.agent = Objects.requireNonNull(agent, "agent");
        this.results = Objects.requireNonNull(results, "results");
    }

    @Override
    public Mono<Result> invoke(Command command) {
        Objects.requireNonNull(command, "command");
        return approvalGuard.authorize(command)
            .onErrorResume(
                IllegalArgumentException.class,
                ignored -> Mono.empty()
            )
            .flatMap(this::invokeApproved)
            .map(results::adapt)
            .switchIfEmpty(Mono.fromSupplier(
                SecuredPushSemanticAgentInvoker::rejected
            ));
    }

    private static Result rejected() {
        return Result.failed(
            new PushSemanticAgentInvoker.FailureDetails(
                "SEMANTIC_EXECUTION_REJECTED",
                false,
                PushSemanticAgentInvoker.TokenUsage.unavailable()
            )
        );
    }

    @Override
    public Mono<Result> recoverStoredResponse(Command command) {
        Objects.requireNonNull(command, "command");
        // This is reconciliation, not another agent-pipeline/inference dispatch.
        // Both authorization checks are retained; the agent method has no provider fallback.
        return approvalGuard.authorize(command)
            .flatMap(approved -> agent.recoverStoredResponse(approved.context()))
            .map(results::adapt)
            .switchIfEmpty(Mono.fromSupplier(SecuredPushSemanticAgentInvoker::rejected));
    }

    private Mono<AgentResult> invokeApproved(
        ApprovedInvocation approved
    ) {
        if (!agent.canHandle(approved.context())) {
            return Mono.error(new IllegalArgumentException(
                "approved semantic agent context is invalid"
            ));
        }
        return pipelines.runSingleAgentApproved(
            PushMessageSemanticEvaluatorAgent.AGENT_NAME,
            approved.context(),
            approved.approvalId().toString()
        );
    }

}
