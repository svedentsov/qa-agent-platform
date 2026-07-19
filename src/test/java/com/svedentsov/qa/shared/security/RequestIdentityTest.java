package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RequestIdentityTest {

    @Test
    void shouldIgnoreClientAssertedRolesAndPermissions() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", " qa.lead@example.test ");
        headers.add("X-User-Id", "u-42");
        headers.add("X-User-Roles", "admin, user");
        headers.add("X-AgentOps-Permissions", "agentops_view; agentops_model_edit");

        RequestIdentity identity = RequestIdentity.fromHeaders(headers, "fallback-user");

        assertEquals("qa.lead@example.test", identity.username());
        assertEquals("u-42", identity.userId());
        assertEquals(List.of(), identity.roles());
        assertEquals(List.of(), identity.permissions());
        assertEquals(RequestIdentity.TrustLevel.CLIENT_ASSERTED, identity.trustLevel());
        assertEquals(false, identity.trustedForWorkflow());
    }

    @Test
    void shouldIgnoreClientAssertedProjectAndTenantScopes() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Project-Ids", "project-a, project-b");
        headers.add("X-Authorized-Tenant-Ids", "tenant-1; tenant-2");

        RequestIdentity identity = RequestIdentity.fromHeaders(headers, "fallback-user");

        assertEquals(List.of(), identity.projectIds());
        assertEquals(List.of(), identity.tenantIds());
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
    void shouldIgnoreFallbackPermissionsForUnsignedIdentity() {
        RequestIdentity identity = RequestIdentity.fromHeaders(
                new HttpHeaders(),
                null,
                List.of("AGENTOPS_VIEW", "AGENTOPS_SOURCE_HEALTH_VIEW")
        );

        assertNull(identity.username());
        assertEquals(List.of(), identity.permissions());
    }

    @Test
    void shouldIgnoreFallbackPermissionsForExplicitUnsignedIdentity() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "qa.viewer@example.test");

        RequestIdentity identity = RequestIdentity.fromHeaders(
                headers,
                "fallback-user",
                List.of("AGENTOPS_VIEW")
        );

        assertEquals("qa.viewer@example.test", identity.username());
        assertEquals(List.of(), identity.permissions());
    }

    @Test
    void shouldIgnoreExplicitAndFallbackPermissionsWithoutTrustedAuthentication() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "qa.editor@example.test");
        headers.add("X-AgentOps-Permissions", "AGENTOPS_MODEL_EDIT");

        RequestIdentity identity = RequestIdentity.fromHeaders(
                headers,
                "fallback-user",
                List.of("AGENTOPS_VIEW")
        );

        assertEquals("qa.editor@example.test", identity.username());
        assertEquals(List.of(), identity.permissions());
    }

    @Test
    void serverFixedIdentityIsTrustedAndIgnoresBrowserAuthorityProvenance() {
        RequestIdentity identity = RequestIdentity.serverFixed(
                "fixed@example.test",
                "fixed-1",
                List.of("admin"),
                List.of("agentops_manage"),
                List.of("project-a"),
                List.of("tenant-a")
        );

        assertEquals(RequestIdentity.TrustLevel.SERVER_FIXED, identity.trustLevel());
        assertEquals(true, identity.trustedForWorkflow());
        assertEquals(List.of("ROLE_ADMIN"), identity.roles());
        assertEquals(List.of("AGENTOPS_MANAGE"), identity.permissions());
    }
}
