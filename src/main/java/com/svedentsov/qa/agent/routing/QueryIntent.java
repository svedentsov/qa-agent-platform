package com.svedentsov.qa.agent.routing;

import com.fasterxml.jackson.annotation.JsonAlias;

public enum QueryIntent {
    RAG_QUERY,
    @JsonAlias({"BUG ANALYSIS", "БОГ_АНАЛИЗА"})
    BUG_ANALYSIS,
    @JsonAlias("CHIT CHAT")
    CHITCHAT,
    OPENAPI_QUERY,
    CODE_GENERATION,
    SUMMARIZATION,
    AGENT_WORKFLOW,
    DIRECT_INVOCATION,
    UNKNOWN
}
