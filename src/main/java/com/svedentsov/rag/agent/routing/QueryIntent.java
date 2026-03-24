package com.svedentsov.rag.agent.routing;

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
    DIRECT_INVOCATION,
    UNKNOWN
}
