package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RequestIdentityTest {

    @Test
    void shouldExtractUserRolesAndPermissionsFromHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", " qa.lead@example.test ");
        headers.add("X-User-Id", "u-42");
        headers.add("X-User-Roles", "admin, user");
        headers.add("X-AgentOps-Permissions", "agentops_view; agentops_model_edit");

        RequestIdentity identity = RequestIdentity.fromHeaders(headers, "system");

        assertEquals("qa.lead@example.test", identity.username());
        assertEquals("u-42", identity.userId());
        assertEquals(List.of("ROLE_ADMIN", "ROLE_USER"), identity.roles());
        assertEquals(List.of("AGENTOPS_VIEW", "AGENTOPS_MODEL_EDIT"), identity.permissions());
    }

    @Test
    void shouldUseNeutralSystemIdentityWithoutImplicitRoles() {
        RequestIdentity identity = RequestIdentity.fromHeaders(new HttpHeaders(), "system");

        assertEquals("system", identity.username());
        assertEquals("system", identity.userId());
        assertEquals(List.of(), identity.roles());
        assertEquals(List.of(), identity.permissions());
    }
}
