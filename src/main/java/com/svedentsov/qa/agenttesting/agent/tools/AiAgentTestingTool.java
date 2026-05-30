package com.svedentsov.qa.agenttesting.agent.tools;

import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;

import java.util.Set;

public interface AiAgentTestingTool<TInput, TOutput> {

    String getName();

    String getDescription();

    Set<QualitySignal> getSignals();

    TOutput execute(TInput input);
}
