package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Source-compatible adapter for historical callers.
 *
 * <p>Production traffic is wired through {@link AgentRuntimeLoopCoordinator}. All protocol work is
 * owned by the same concrete steps used by that coordinator.</p>
 */
public class AgentRuntimeLoopEngine implements AgentRuntimeLoopPort {
    private final AgentRuntimeLoopAssembly.Protocol protocol;

    public AgentRuntimeLoopEngine(
            AgentRuntimePlanner planner,
            CapabilityExecutionEngine executionEngine,
            UnifiedLlmClient llmClient,
            AgentWorkflowProperties properties,
            AgentRuntimeControlInbox controlInbox
    ) {
        this(planner, executionEngine, llmClient, properties, controlInbox,
                new AgentRuntimeTranscriptSanitizer(), new MultilingualDeterministicCommandParser(),
                null, null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    public AgentRuntimeLoopEngine(
            AgentRuntimePlanner planner,
            CapabilityExecutionEngine executionEngine,
            UnifiedLlmClient llmClient,
            AgentWorkflowProperties properties,
            AgentRuntimeControlInbox controlInbox,
            AgentRuntimeTranscriptSanitizer sanitizer,
            MultilingualDeterministicCommandParser parser
    ) {
        this(planner, executionEngine, llmClient, properties, controlInbox, sanitizer, parser,
                null, null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    public AgentRuntimeLoopEngine(
            AgentRuntimePlanner planner,
            CapabilityExecutionEngine executionEngine,
            UnifiedLlmClient llmClient,
            AgentWorkflowProperties properties,
            AgentRuntimeControlInbox controlInbox,
            AgentRuntimeTranscriptSanitizer sanitizer,
            MultilingualDeterministicCommandParser parser,
            AgentRuntimeGroundedEvidenceCoordinator evidenceCoordinator
    ) {
        this(planner, executionEngine, llmClient, properties, controlInbox, sanitizer, parser,
                evidenceCoordinator, null,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    AgentRuntimeLoopEngine(
            AgentRuntimePlanner planner,
            CapabilityExecutionEngine executionEngine,
            UnifiedLlmClient llmClient,
            AgentWorkflowProperties properties,
            AgentRuntimeControlInbox controlInbox,
            AgentRuntimeTranscriptSanitizer sanitizer,
            MultilingualDeterministicCommandParser parser,
            AgentRuntimeGroundedEvidenceCoordinator evidenceCoordinator,
            AgentRuntimeTranscriptService transcript,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.protocol = AgentRuntimeLoopAssembly.assemble(
                planner, executionEngine, properties, controlInbox, sanitizer, parser,
                evidenceCoordinator, transcript, timeSource, idSource);
    }

    @Override
    public Mono<AgentRuntimeResult> run(
            AgentRuntimeState initialState,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        return protocol.run().execute(initialState, taskId, trace)
                .flatMap(protocol.completion()::verify)
                .switchIfEmpty(protocol.completion().verify(null));
    }

    @Override
    public Mono<AgentRuntimeResult> resume(
            AgentRuntimeRecoverySnapshot recovery,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        return protocol.recovery().execute(recovery, taskId, trace)
                .flatMap(protocol.completion()::verify)
                .switchIfEmpty(protocol.completion().verify(null));
    }
}
