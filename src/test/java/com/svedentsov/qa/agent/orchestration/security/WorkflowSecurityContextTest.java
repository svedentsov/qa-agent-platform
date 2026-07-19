package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowSecurityContextTest {

    @Test
    void stripsUntrustedAuthorityAndAppliesOnlyServerGrant() {
        RequestIdentity identity = new RequestIdentity(
                "local@example.test", "user-1", List.of("ROLE_QA"), List.of("BASE_PERMISSION")
        );
        WorkflowAclGrant grant = new WorkflowAclGrant(
                List.of("DATA_MASKING_APPROVE"),
                List.of("DATABASE:SCHEMA", "DATABASE:SAMPLE"),
                List.of("DATABASE:MASKED-SUBSET"),
                List.of("local-data-masking")
        );

        Map<String, Object> result = WorkflowSecurityContext.applyAuthoritativeIdentity(Map.of(
                "query", "safe",
                "mode", "CHAT",
                "roles", List.of("ROLE_ADMIN"),
                "requestIdentity", Map.of("roles", List.of("ROLE_ADMIN")),
                "authorizedReadScopes", List.of("database:anything"),
                "authorizedWriteScopes", List.of("database:anything")
        ), identity, grant);

        assertThat(result).containsEntry("query", "safe")
                .doesNotContainKey("mode")
                .doesNotContainKey("roles")
                .containsEntry("authorizedReadScopes", List.of("DATABASE:SCHEMA", "DATABASE:SAMPLE"))
                .containsEntry("authorizedWriteScopes", List.of("DATABASE:MASKED-SUBSET"));
        @SuppressWarnings("unchecked")
        Map<String, Object> requestIdentity = (Map<String, Object>) result.get("requestIdentity");
        assertThat(requestIdentity)
                .containsEntry("roles", List.of("ROLE_QA"))
                .containsEntry("permissions", List.of("BASE_PERMISSION", "DATA_MASKING_APPROVE"));
    }

    @Test
    void exposesEveryReservedInjectionKeyForFailClosedValidation() {
        assertThat(WorkflowSecurityContext.reservedKeys(Map.of(
                "authorizedReadScopes", List.of("database:anything"),
                "requestIdentity", Map.of(),
                "ordinary", "value"
        ))).containsExactly("authorizedReadScopes", "requestIdentity");
    }

    @Test
    @SuppressWarnings("unchecked")
    void stripsAllPrivilegeBearingFieldsFromClientAssertedIdentity() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "attacker@example.test");
        headers.add("X-User-Roles", "ADMIN");
        headers.add("X-User-Permissions", "AGENT_RUNTIME_APPROVAL_REVIEW");
        headers.add("X-Authorized-Project-Ids", "all-projects");

        Map<String, Object> result = WorkflowSecurityContext.applyAuthoritativeIdentity(
                Map.of("query", "safe"),
                RequestIdentity.fromHeaders(headers, null),
                new WorkflowAclGrant(
                        List.of("DATA_MASKING_APPROVE"),
                        List.of("DATABASE:SCHEMA"),
                        List.of("DATABASE:MASKED-SUBSET"),
                        List.of("forged")
                )
        );
        Map<String, Object> identity = (Map<String, Object>) result.get("requestIdentity");

        assertThat(identity)
                .containsEntry("trustLevel", "CLIENT_ASSERTED")
                .containsEntry("roles", List.of())
                .containsEntry("basePermissions", List.of())
                .containsEntry("workflowGrantPermissions", List.of())
                .containsEntry("permissions", List.of())
                .containsEntry("projectIds", List.of());
        assertThat(result)
                .doesNotContainKeys("authorizedReadScopes", "authorizedWriteScopes", "authorizedProjectIds");
    }
}
