package com.svedentsov.qa.aiagenttesting.agent.skills;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.aiagenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

public interface AiAgentTestingSkill {

    String getName();

    String getDescription();

    AgentTestingDomain getDomain();

    Set<QualitySignal> getSignals();

    Set<String> getRequiredTools();

    Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools);
}
