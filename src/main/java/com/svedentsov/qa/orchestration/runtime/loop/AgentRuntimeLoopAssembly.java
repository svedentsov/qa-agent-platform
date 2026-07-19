package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;

/** Explicit non-production assembly retained only for the source-compatible legacy adapter. */
final class AgentRuntimeLoopAssembly {
    private AgentRuntimeLoopAssembly() {
    }

    static Protocol assemble(
            AgentRuntimePlanner planner,
            CapabilityExecutionEngine executionEngine,
            AgentWorkflowProperties properties,
            AgentRuntimeControlInbox controlInbox,
            AgentRuntimeTranscriptSanitizer sanitizer,
            MultilingualDeterministicCommandParser parser,
            AgentRuntimeGroundedEvidenceCoordinator evidenceCoordinator,
            AgentRuntimeTranscriptService transcript,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        AgentRuntimeLoopTraceSupport traceSupport = new AgentRuntimeLoopTraceSupport(properties, timeSource);
        AgentRuntimeDeadlineGuard deadlineGuard = new AgentRuntimeDeadlineGuard(timeSource);
        AgentRuntimeCheckpointStep checkpoint = new AgentRuntimeCheckpointStep(transcript, properties);
        AgentRuntimeEvidenceStep evidence = new AgentRuntimeEvidenceStep(evidenceCoordinator, properties);
        AgentRuntimeCompletionStep completion = new AgentRuntimeCompletionStep(traceSupport, properties);
        AgentRuntimeControlCommandHandler control =
                new AgentRuntimeControlCommandHandler(controlInbox, traceSupport);
        AgentRuntimeDecisionStep decision = new AgentRuntimeDecisionStep(
                planner,
                new OrderedAgentRuntimeDecisionPolicy(parser),
                sanitizer,
                traceSupport,
                deadlineGuard,
                evidence,
                properties,
                idSource
        );
        AgentRuntimeExecutionStep execution = new AgentRuntimeExecutionStep(
                executionEngine, evidence, checkpoint, traceSupport, deadlineGuard);
        AgentRuntimeIterationStep iteration = new AgentRuntimeIterationStep(
                decision, execution, evidence, completion, control, checkpoint,
                traceSupport, deadlineGuard, properties);
        AgentRuntimeRunStep run = new AgentRuntimeRunStep(
                iteration, checkpoint, completion, traceSupport, deadlineGuard, properties);
        AgentRuntimeRecoveryStep recovery = new AgentRuntimeRecoveryStep(
                iteration, execution, checkpoint, completion, deadlineGuard, properties);
        return new Protocol(run, recovery, completion);
    }

    record Protocol(
            AgentRuntimeRunStep run,
            AgentRuntimeRecoveryStep recovery,
            AgentRuntimeCompletionStep completion
    ) {
    }
}
