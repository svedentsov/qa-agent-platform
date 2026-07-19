package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeModePolicyEnforcer;
import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;

import java.util.List;
import java.util.Objects;

/** Полностью собранные зависимости единственной производственной границы выполнения. */
record AgentRuntimeCapabilityExecutionDependencies(
        AgentRuntimeCapabilityDispatcher dispatcher,
        AgentRuntimeCapabilityContractValidator contractValidator,
        AgentRuntimeModePolicyEnforcer modePolicyEnforcer,
        AgentRuntimeCapabilityMiddlewareChain middlewareChain,
        AgentRuntimeObservationArtifactService observationArtifactService,
        AgentRuntimeExecutionContextFactory contextFactory,
        AgentRuntimeAuthorizationGuard authorizationGuard,
        AgentRuntimeAgentCallExecutor agentCallExecutor,
        AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor,
        AgentRuntimePipelineExecutor pipelineExecutor,
        AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor,
        List<AgentRuntimeMiddleware> middlewares,
        OrchestrationTelemetry telemetry
) {
    AgentRuntimeCapabilityExecutionDependencies {
        Objects.requireNonNull(dispatcher, "dispatcher");
        Objects.requireNonNull(contractValidator, "contractValidator");
        Objects.requireNonNull(modePolicyEnforcer, "modePolicyEnforcer");
        Objects.requireNonNull(middlewareChain, "middlewareChain");
        Objects.requireNonNull(observationArtifactService, "observationArtifactService");
        Objects.requireNonNull(contextFactory, "contextFactory");
        Objects.requireNonNull(authorizationGuard, "authorizationGuard");
        Objects.requireNonNull(agentCallExecutor, "agentCallExecutor");
        Objects.requireNonNull(delegatedTaskExecutor, "delegatedTaskExecutor");
        Objects.requireNonNull(pipelineExecutor, "pipelineExecutor");
        Objects.requireNonNull(deterministicCommandExecutor, "deterministicCommandExecutor");
        middlewares = List.copyOf(Objects.requireNonNull(middlewares, "middlewares"));
        Objects.requireNonNull(telemetry, "telemetry");
    }
}
