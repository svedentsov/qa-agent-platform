package com.svedentsov.qa.aiagenttesting.agent.core;

import com.svedentsov.qa.aiagenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.aiagenttesting.domain.model.AiAgentTestingLevel;
import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;

import java.util.Set;

public record AiAgentTestingCapability(
        String name,
        String description,
        AiAgentTestingLevel level,
        AgentTestingDomain domain,
        Set<QualitySignal> signals
) {
}
