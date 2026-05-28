package com.svedentsov.qa.aiagenttesting.agent.tools;

import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;

import java.util.Set;

public interface AiAgentTestingTool<TInput, TOutput> {

    String getName();

    String getDescription();

    Set<QualitySignal> getSignals();

    TOutput execute(TInput input);
}
