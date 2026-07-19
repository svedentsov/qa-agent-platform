package com.svedentsov.qa.assistant.contract;

import java.util.Map;

/** Read-only projection used when a trusted correlation envelope is persisted as JSON. */
public interface AssistantCorrelationContext {

    String CONTEXT_KEY = "agentRuntimeCorrelationIds";

    Map<String, Object> toTraceMap();
}
