package com.svedentsov.qa.assistant.contract;

/** Stable keys reserved for server-owned assistant context. */
public final class AssistantContextKeys {
    public static final String CONTEXT_PACKET = "agentRuntimeContextPacket";
    public static final String ISOLATION_ENVELOPE = "agentRuntimeIsolation";
    public static final String ALLOWED_TOOLSETS = "agentRuntimeAllowedToolsets";
    public static final String CORRELATION_IDS = AssistantCorrelationContext.CONTEXT_KEY;
    public static final String DELEGATED_APPROVAL_SATISFIED = "agentRuntimeDelegatedApprovalSatisfied";
    public static final String DELEGATED_APPROVAL_TARGET = "agentRuntimeDelegatedApprovalTarget";
    public static final String DELEGATED_APPROVAL_ID = "agentRuntimeDelegatedApprovalId";

    private AssistantContextKeys() {
    }
}
