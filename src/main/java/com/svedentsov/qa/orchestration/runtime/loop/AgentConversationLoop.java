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
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;

/** Focused package-private construction seam for protocol tests. */
public class AgentConversationLoop extends AgentRuntimeLoopEngine {
    AgentConversationLoop(AgentRuntimePlanner planner, CapabilityExecutionEngine executionEngine,
                                 UnifiedLlmClient llmClient, AgentWorkflowProperties properties,
                                 AgentRuntimeControlInbox controlInbox,
                                 AgentRuntimeTranscriptSanitizer sanitizer,
                                 MultilingualDeterministicCommandParser parser,
                                 AgentRuntimeGroundedEvidenceCoordinator evidenceCoordinator,
                                 AgentRuntimeTranscriptService transcript,
                                 OrchestrationTimeSource timeSource,
                                 OrchestrationIdSource idSource) {
        super(planner, executionEngine, llmClient, properties, controlInbox, sanitizer, parser,
                evidenceCoordinator, transcript, timeSource, idSource);
    }
}
