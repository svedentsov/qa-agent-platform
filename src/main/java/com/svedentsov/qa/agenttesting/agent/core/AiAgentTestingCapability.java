package com.svedentsov.qa.agenttesting.agent.core;

import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.AiAgentTestingLevel;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;

import java.util.Set;

public record AiAgentTestingCapability(
        String name,
        String description,
        AiAgentTestingLevel level,
        AgentTestingDomain domain,
        Set<QualitySignal> signals
) {
}
