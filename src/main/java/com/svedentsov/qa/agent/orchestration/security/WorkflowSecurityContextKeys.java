package com.svedentsov.qa.agent.orchestration.security;

public final class WorkflowSecurityContextKeys {

    public static final String REQUEST_IDENTITY = "requestIdentity";
    public static final String AUTHORIZED_READ_SCOPES = "authorizedReadScopes";
    public static final String AUTHORIZED_WRITE_SCOPES = "authorizedWriteScopes";
    public static final String AUTHORIZED_PROJECT_IDS = "authorizedProjectIds";
    public static final String AUTHORIZED_TENANT_IDS = "authorizedTenantIds";

    private WorkflowSecurityContextKeys() {
    }
}
