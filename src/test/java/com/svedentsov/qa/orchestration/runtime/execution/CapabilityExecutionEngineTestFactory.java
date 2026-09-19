package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.orchestration.approval.AgentRuntimeApprovalRequestPort;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeModePolicyEnforcer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.mock;

/**
 * Явная сборка совместимых окружений только для модульных тестов.
 * Производственный движок не содержит этих сокращённых вариантов конструктора.
 */
public final class CapabilityExecutionEngineTestFactory {

    private CapabilityExecutionEngineTestFactory() {
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                null, null, null, null, null, List.of(), null, null);
    }

    public static CapabilityExecutionEngine createWithSource(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            AgentRuntimeSourceCapabilityExecutor sourceExecutor
    ) {
        return createWithSource(
                pipelineService, ragService, customAgentService, subtaskService,
                null, null, null, null, null, List.of(), null, null, sourceExecutor
        );
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, null, null, null, null, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, null, null, null, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, null, null, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, approvalPort, null, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentSessionMemoryVectorService vectorService
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, null, vectorService, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentSessionMemoryVectorService vectorService
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, approvalPort, vectorService, List.of(), null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentSessionMemoryVectorService vectorService,
            List<AgentRuntimeMiddleware> middlewares
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, approvalPort, vectorService,
                middlewares, null, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentSessionMemoryVectorService vectorService,
            List<AgentRuntimeMiddleware> middlewares,
            AgentRuntimeArtifactStore artifactStore
    ) {
        return create(pipelineService, ragService, customAgentService, subtaskService,
                skillService, updateService, messageRepository, approvalPort, vectorService,
                middlewares, artifactStore, null);
    }

    public static CapabilityExecutionEngine create(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentSessionMemoryVectorService vectorService,
            List<AgentRuntimeMiddleware> middlewares,
            AgentRuntimeArtifactStore artifactStore,
            AgentRuntimeAuthorizationGuard authorizationGuard
    ) {
        return createWithSource(
                pipelineService, ragService, customAgentService, subtaskService, skillService,
                updateService, messageRepository, approvalPort, vectorService, middlewares,
                artifactStore, authorizationGuard, null
        );
    }

    public static CapabilityExecutionEngine createWithSource(
            AgentPipelineExecutionService pipelineService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillService,
            AgentRuntimeUpdateProposalService updateService,
            ChatMessageRepository messageRepository,
            AgentRuntimeApprovalRequestPort approvalPort,
            AgentSessionMemoryVectorService vectorService,
            List<AgentRuntimeMiddleware> middlewares,
            AgentRuntimeArtifactStore artifactStore,
            AgentRuntimeAuthorizationGuard authorizationGuard,
            AgentRuntimeSourceCapabilityExecutor sourceExecutor
    ) {
        List<AgentRuntimeMiddleware> safeMiddlewares = middlewares == null ? List.of() : List.copyOf(middlewares);
        AgentRuntimeAuthorizationGuard safeAuthorizationGuard = authorizationGuard == null
                ? mock(AgentRuntimeAuthorizationGuard.class)
                : authorizationGuard;
        AgentRuntimeArtifactStore safeArtifactStore = artifactStore == null
                ? mock(AgentRuntimeArtifactStore.class)
                : artifactStore;
        AgentRuntimeModeMetrics metrics = AgentRuntimeModeMetrics.noop();
        AgentRuntimeApprovalObservationFactory approvals =
                new AgentRuntimeApprovalObservationFactory(
                        approvalPort,
                        metrics,
                        new SystemOrchestrationTimeSource(),
                        new SystemOrchestrationIdSource()
                );
        AgentRuntimeExecutionContextFactory contextFactory = new AgentRuntimeExecutionContextFactory();
        AgentRuntimeAgentCallExecutor agentExecutor = new AgentRuntimeAgentCallExecutor(
                pipelineService,
                customAgentService,
                approvals::approvalRequiredObservation,
                contextFactory::create,
                approvals::approvalExecutionObservation,
                (name, context, capability, approved) -> approved
                        ? safeAuthorizationGuard.denyAgent(name, context, capability)
                        : safeAuthorizationGuard.denyAgent(name, context)
        );
        AgentRuntimePipelineExecutor pipelineExecutor = new AgentRuntimePipelineExecutor(
                pipelineService,
                approvals::approvalRequiredObservation,
                contextFactory::create,
                approvals::approvalExecutionObservation,
                safeAuthorizationGuard::denyPipeline
        );
        AgentRuntimeDelegatedTaskExecutor delegatedExecutor = new AgentRuntimeDelegatedTaskExecutor(
                subtaskService,
                approvals::approvalRequiredObservation,
                approvals::approvalExecutionObservation
        );
        AgentRuntimeDeterministicCommandExecutor deterministicExecutor =
                new AgentRuntimeDeterministicCommandExecutor(
                        null,
                        approvals::approvalRequiredObservation,
                        approvals::approvalExecutionObservation
                );
        RuntimeCapabilityExecutor source = sourceExecutor == null
                ? (decision, state, taskId) -> Mono.just(new AgentRuntimeObservation(
                        decision == null || decision.type() == null ? "SOURCE" : decision.type().name(),
                        AgentRuntimeObservation.Status.FAILURE,
                        "Core source tool executor is unavailable.",
                        Map.of("failureCode", "SOURCE_TOOL_EXECUTOR_UNAVAILABLE")
                ))
                : sourceExecutor;
        AgentRuntimeBuiltInCapabilityRegistry builtIns = new AgentRuntimeBuiltInCapabilityRegistry(
                new AgentRuntimeCapabilityCatalogExecutor(),
                new AgentRuntimeRagCapabilityExecutor(ragService),
                new AgentRuntimeSessionSearchExecutor(messageRepository, vectorService),
                new AgentRuntimeSkillViewExecutor(skillService),
                new AgentRuntimeUpdateProposalExecutor(updateService),
                agentExecutor,
                delegatedExecutor,
                pipelineExecutor,
                deterministicExecutor,
                source
        );
        AgentRuntimeCapabilityDispatcher dispatcher = new AgentRuntimeCapabilityDispatcher(
                new AgentRuntimeCapabilityRegistry(List.of(
                        new AgentRuntimeBuiltInCapabilityBinding(builtIns)
                ))
        );
        return new CapabilityExecutionEngine(new AgentRuntimeCapabilityExecutionDependencies(
                dispatcher,
                new AgentRuntimeCapabilityContractValidator(),
                new AgentRuntimeModePolicyEnforcer(new AgentWorkflowProperties(), metrics),
                new AgentRuntimeCapabilityMiddlewareChain(safeMiddlewares),
                new AgentRuntimeObservationArtifactService(safeArtifactStore),
                contextFactory,
                safeAuthorizationGuard,
                agentExecutor,
                delegatedExecutor,
                pipelineExecutor,
                deterministicExecutor,
                safeMiddlewares,
                OrchestrationTelemetry.noop()
        ));
    }
}
