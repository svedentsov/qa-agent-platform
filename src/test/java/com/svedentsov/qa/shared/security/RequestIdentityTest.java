package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RequestIdentityTest {

    @Test
    void shouldExtractUserRolesAndPermissionsFromHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", " qa.lead@example.test ");
        headers.add("X-User-Id", "u-42");
        headers.add("X-User-Roles", "admin, user");
        headers.add("X-AgentOps-Permissions", "agentops_view; agentops_model_edit");

        RequestIdentity identity = RequestIdentity.fromHeaders(headers, "fallback-user");

        assertEquals("qa.lead@example.test", identity.username());
        assertEquals("u-42", identity.userId());
        assertEquals(List.of("ROLE_ADMIN", "ROLE_USER"), identity.roles());
        assertEquals(List.of("AGENTOPS_VIEW", "AGENTOPS_MODEL_EDIT"), identity.permissions());
    }

    @Test
    void shouldExtractProjectAndTenantScopesFromHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Project-Ids", "project-a, project-b");
        headers.add("X-Authorized-Tenant-Ids", "tenant-1; tenant-2");

        RequestIdentity identity = RequestIdentity.fromHeaders(headers, "fallback-user");

        assertEquals(List.of("project-a", "project-b"), identity.projectIds());
        assertEquals(List.of("tenant-1", "tenant-2"), identity.tenantIds());
    }

    @Test
    void shouldKeepIdentityEmptyWithoutConfiguredFallback() {
        RequestIdentity identity = RequestIdentity.fromHeaders(new HttpHeaders(), null);

        assertNull(identity.username());
        assertNull(identity.userId());
        assertEquals(List.of(), identity.roles());
        assertEquals(List.of(), identity.permissions());
    }

    @Test
    void shouldUseConfiguredFallbackIdentityWithoutImplicitRoles() {
        RequestIdentity identity = RequestIdentity.fromHeaders(new HttpHeaders(), "fallback-user");

        assertEquals("fallback-user", identity.username());
        assertEquals("fallback-user", identity.userId());
        assertEquals(List.of(), identity.roles());
        assertEquals(List.of(), identity.permissions());
    }

    @Test
    void shouldApplyFallbackPermissionsWhenIdentityHeadersAreMissing() {
        RequestIdentity identity = RequestIdentity.fromHeaders(
                new HttpHeaders(),
                null,
                List.of("AGENTOPS_VIEW", "AGENTOPS_SOURCE_HEALTH_VIEW")
        );

        assertNull(identity.username());
        assertEquals(List.of("AGENTOPS_VIEW", "AGENTOPS_SOURCE_HEALTH_VIEW"), identity.permissions());
    }

    @Test
    void shouldApplyFallbackPermissionsToExplicitIdentityWithoutAuthorities() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "qa.viewer@example.test");

        RequestIdentity identity = RequestIdentity.fromHeaders(
                headers,
                "fallback-user",
                List.of("AGENTOPS_VIEW")
        );

        assertEquals("qa.viewer@example.test", identity.username());
        assertEquals(List.of("AGENTOPS_VIEW"), identity.permissions());
    }

    @Test
    void shouldPreferExplicitPermissionsOverFallbackPermissions() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "qa.editor@example.test");
        headers.add("X-AgentOps-Permissions", "AGENTOPS_MODEL_EDIT");

        RequestIdentity identity = RequestIdentity.fromHeaders(
                headers,
                "fallback-user",
                List.of("AGENTOPS_VIEW")
        );

        assertEquals("qa.editor@example.test", identity.username());
        assertEquals(List.of("AGENTOPS_MODEL_EDIT"), identity.permissions());
    }
}
