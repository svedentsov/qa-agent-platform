package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.orchestration.approval.AgentRuntimeApprovalRequestPort;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeModePolicyEnforcer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandRouter;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Единственная производственная точка сборки выполнения возможностей.
 *
 * <p>Здесь создание компонентов является явной конфигурацией приложения. В самом движке,
 * маршрутизаторе и исполнителях нет запасного создания зависимостей или позднего setter-внедрения.</p>
 */
@Configuration(proxyBeanMethods = false)
class AgentRuntimeCapabilityExecutionConfiguration {

    @Bean
    AgentRuntimeCapabilityCatalogExecutor agentRuntimeCapabilityCatalogExecutor() {
        return new AgentRuntimeCapabilityCatalogExecutor();
    }

    @Bean
    AgentRuntimeRagCapabilityExecutor agentRuntimeRagCapabilityExecutor(AgentRuntimeRagService service) {
        return new AgentRuntimeRagCapabilityExecutor(service);
    }

    @Bean
    AgentRuntimeSessionSearchExecutor agentRuntimeSessionSearchExecutor(
            ChatMessageRepository repository,
            AgentSessionMemoryVectorService vectorService
    ) {
        return new AgentRuntimeSessionSearchExecutor(repository, vectorService);
    }

    @Bean
    AgentRuntimeSkillViewExecutor agentRuntimeSkillViewExecutor(SkillRuntimeService service) {
        return new AgentRuntimeSkillViewExecutor(service);
    }

    @Bean
    AgentRuntimeUpdateProposalExecutor agentRuntimeUpdateProposalExecutor(
            AgentRuntimeUpdateProposalService service
    ) {
        return new AgentRuntimeUpdateProposalExecutor(service);
    }

    @Bean
    AgentRuntimeApprovalObservationFactory agentRuntimeApprovalObservationFactory(
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentRuntimeModeMetrics metrics,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        return new AgentRuntimeApprovalObservationFactory(approvalPort, metrics, timeSource, idSource);
    }

    @Bean
    AgentRuntimeExecutionContextFactory agentRuntimeExecutionContextFactory() {
        return new AgentRuntimeExecutionContextFactory();
    }

    @Bean
    AgentRuntimeAgentCallExecutor agentRuntimeAgentCallExecutor(
            AgentPipelineExecutionService pipelineService,
            CustomAgentRuntimeService customAgentService,
            AgentRuntimeApprovalObservationFactory approvals,
            AgentRuntimeExecutionContextFactory contextFactory,
            AgentRuntimeAuthorizationGuard authorizationGuard
    ) {
        return new AgentRuntimeAgentCallExecutor(
                pipelineService,
                customAgentService,
                approvals::approvalRequiredObservation,
                contextFactory::create,
                approvals::approvalExecutionObservation,
                (name, context, capability, approvalSatisfied) -> approvalSatisfied
                        ? authorizationGuard.denyAgent(name, context, capability)
                        : authorizationGuard.denyAgent(name, context)
        );
    }

    @Bean
    AgentRuntimePipelineExecutor agentRuntimePipelineExecutor(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeApprovalObservationFactory approvals,
            AgentRuntimeExecutionContextFactory contextFactory,
            AgentRuntimeAuthorizationGuard authorizationGuard
    ) {
        return new AgentRuntimePipelineExecutor(
                pipelineService,
                approvals::approvalRequiredObservation,
                contextFactory::create,
                approvals::approvalExecutionObservation,
                authorizationGuard::denyPipeline
        );
    }

    @Bean
    AgentRuntimeDelegatedTaskExecutor agentRuntimeDelegatedTaskExecutor(
            AgentSubtaskService subtaskService,
            AgentRuntimeApprovalObservationFactory approvals
    ) {
        return new AgentRuntimeDelegatedTaskExecutor(
                subtaskService,
                approvals::approvalRequiredObservation,
                approvals::approvalExecutionObservation
        );
    }

    @Bean
    AgentRuntimeDeterministicCommandExecutor agentRuntimeDeterministicCommandExecutor(
            DeterministicCommandRouter router,
            AgentRuntimeApprovalObservationFactory approvals
    ) {
        return new AgentRuntimeDeterministicCommandExecutor(
                router,
                approvals::approvalRequiredObservation,
                approvals::approvalExecutionObservation
        );
    }

    @Bean
    AgentRuntimeCapabilityContractValidator agentRuntimeCapabilityContractValidator() {
        return new AgentRuntimeCapabilityContractValidator();
    }

    @Bean
    AgentRuntimeModePolicyEnforcer agentRuntimeModePolicyEnforcer(
            AgentWorkflowProperties properties,
            AgentRuntimeModeMetrics metrics
    ) {
        return new AgentRuntimeModePolicyEnforcer(properties, metrics);
    }

    @Bean
    AgentRuntimeCapabilityMiddlewareChain agentRuntimeCapabilityMiddlewareChain(
            List<AgentRuntimeMiddleware> middlewares
    ) {
        return new AgentRuntimeCapabilityMiddlewareChain(middlewares);
    }

    @Bean
    AgentRuntimeObservationArtifactService agentRuntimeObservationArtifactService(
            AgentRuntimeArtifactStore artifactStore
    ) {
        return new AgentRuntimeObservationArtifactService(artifactStore);
    }

    @Bean
    AgentRuntimeBuiltInCapabilityRegistry agentRuntimeBuiltInCapabilityRegistry(
            AgentRuntimeCapabilityCatalogExecutor catalogExecutor,
            AgentRuntimeRagCapabilityExecutor ragExecutor,
            AgentRuntimeSessionSearchExecutor sessionSearchExecutor,
            AgentRuntimeSkillViewExecutor skillViewExecutor,
            AgentRuntimeUpdateProposalExecutor updateProposalExecutor,
            AgentRuntimeAgentCallExecutor agentCallExecutor,
            AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor,
            AgentRuntimePipelineExecutor pipelineExecutor,
            AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor,
            AgentRuntimeSourceCapabilityExecutor sourceCapabilityExecutor
    ) {
        return new AgentRuntimeBuiltInCapabilityRegistry(
                catalogExecutor,
                ragExecutor,
                sessionSearchExecutor,
                skillViewExecutor,
                updateProposalExecutor,
                agentCallExecutor,
                delegatedTaskExecutor,
                pipelineExecutor,
                deterministicCommandExecutor,
                sourceCapabilityExecutor
        );
    }

    @Bean
    AgentRuntimeCapabilityDispatcher agentRuntimeCapabilityDispatcher(
            AgentRuntimeCapabilityRegistry registry
    ) {
        return new AgentRuntimeCapabilityDispatcher(registry);
    }

    @Bean
    AgentRuntimeBuiltInCapabilityBinding agentRuntimeBuiltInCapabilityBinding(
            AgentRuntimeBuiltInCapabilityRegistry builtInRegistry
    ) {
        return new AgentRuntimeBuiltInCapabilityBinding(builtInRegistry);
    }

    @Bean
    AgentRuntimeCapabilityExecutionDependencies agentRuntimeCapabilityExecutionDependencies(
            AgentRuntimeCapabilityDispatcher dispatcher,
            AgentRuntimeCapabilityContractValidator contractValidator,
            AgentRuntimeModePolicyEnforcer modePolicyEnforcer,
            AgentRuntimeCapabilityMiddlewareChain middlewareChain,
            AgentRuntimeObservationArtifactService artifactService,
            AgentRuntimeExecutionContextFactory contextFactory,
            AgentRuntimeAuthorizationGuard authorizationGuard,
            AgentRuntimeAgentCallExecutor agentCallExecutor,
            AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor,
            AgentRuntimePipelineExecutor pipelineExecutor,
            AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor,
            List<AgentRuntimeMiddleware> middlewares,
            OrchestrationTelemetry telemetry
    ) {
        return new AgentRuntimeCapabilityExecutionDependencies(
                dispatcher,
                contractValidator,
                modePolicyEnforcer,
                middlewareChain,
                artifactService,
                contextFactory,
                authorizationGuard,
                agentCallExecutor,
                delegatedTaskExecutor,
                pipelineExecutor,
                deterministicCommandExecutor,
                middlewares,
                telemetry
        );
    }
}
