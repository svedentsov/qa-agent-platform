package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowAclGrantResolverTest {

    @Test
    void resolvesOnlyServerConfiguredGrantForMatchingSubjectAndAuthority() {
        WorkflowAclProperties properties = properties();
        WorkflowAclGrantResolver resolver = new WorkflowAclGrantResolver(properties);

        WorkflowAclGrant grant = resolver.resolve(new RequestIdentity(
                "local@example.test",
                "user-1",
                List.of("ROLE_ADMIN"),
                List.of("UNTRUSTED_CLIENT_PERMISSION")
        ));

        assertThat(grant.permissions()).containsExactly("DATA_MASKING_APPROVE");
        assertThat(grant.readScopes()).containsExactly("DATABASE:SCHEMA", "DATABASE:SAMPLE");
        assertThat(grant.writeScopes()).containsExactly("DATABASE:MASKED-SUBSET");
        assertThat(grant.provenance()).containsExactly("local-data-masking");
    }

    @Test
    void neverUsesCapabilityOrClientSuppliedScopeNamesAsGrants() {
        WorkflowAclGrantResolver resolver = new WorkflowAclGrantResolver(properties());

        WorkflowAclGrant wrongSubject = resolver.resolve(new RequestIdentity(
                "attacker@example.test",
                "attacker",
                List.of("ROLE_ADMIN"),
                List.of("DATA_MASKING_APPROVE", "DATABASE:SCHEMA")
        ));
        WorkflowAclGrant wrongAuthority = resolver.resolve(new RequestIdentity(
                "local@example.test",
                "user-1",
                List.of("ROLE_USER"),
                List.of("DATA_MASKING_APPROVE", "DATABASE:SCHEMA")
        ));

        assertThat(wrongSubject).isEqualTo(WorkflowAclGrant.empty());
        assertThat(wrongAuthority).isEqualTo(WorkflowAclGrant.empty());
    }

    @Test
    void browserHeadersCannotSelfGrantWorkflowOrReviewerAuthority() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-User-Name", "local@example.test");
        headers.add("X-User-Id", "user-1");
        headers.add("X-User-Roles", "ADMIN");
        headers.add("X-User-Permissions", "AGENT_RUNTIME_APPROVAL_REVIEW,DATA_MASKING_APPROVE");

        WorkflowAclGrant grant = new WorkflowAclGrantResolver(properties())
                .resolve(RequestIdentity.fromHeaders(headers, null));

        assertThat(grant).isEqualTo(WorkflowAclGrant.empty());
    }

    @Test
    void returnsEmptyGrantWhenRequestIdentityHasNoSubject() {
        WorkflowAclGrantResolver resolver = new WorkflowAclGrantResolver(properties());

        WorkflowAclGrant grant = resolver.resolve(new RequestIdentity(
                null,
                null,
                List.of("ROLE_ADMIN"),
                List.of("DATA_MASKING_APPROVE")
        ));

        assertThat(grant).isEqualTo(WorkflowAclGrant.empty());
    }

    @Test
    void ignoresSelectorlessRuleInsteadOfGrantingItToEveryIdentity() {
        WorkflowAclProperties properties = new WorkflowAclProperties();
        WorkflowAclProperties.GrantRule selectorless = new WorkflowAclProperties.GrantRule();
        selectorless.setReadScopes(List.of("database:anything"));
        selectorless.setWriteScopes(List.of("database:anything"));
        properties.setGrants(new LinkedHashMap<>(java.util.Map.of("selectorless", selectorless)));
        WorkflowAclGrantResolver resolver = new WorkflowAclGrantResolver(properties);

        WorkflowAclGrant grant = resolver.resolve(new RequestIdentity(
                "ordinary@example.test",
                "ordinary-user",
                List.of("ROLE_USER"),
                List.of()
        ));

        assertThat(grant).isEqualTo(WorkflowAclGrant.empty());
    }

    @Test
    void returnsEmptyGrantWhenAclConfigurationIsMissing() {
        WorkflowAclProperties properties = new WorkflowAclProperties();
        properties.setGrants(null);
        WorkflowAclGrantResolver resolver = new WorkflowAclGrantResolver(properties);

        WorkflowAclGrant grant = resolver.resolve(new RequestIdentity(
                "local@example.test",
                "user-1",
                List.of("ROLE_ADMIN"),
                List.of("DATA_MASKING_APPROVE")
        ));

        assertThat(grant).isEqualTo(WorkflowAclGrant.empty());
    }

    private WorkflowAclProperties properties() {
        WorkflowAclProperties properties = new WorkflowAclProperties();
        WorkflowAclProperties.GrantRule rule = new WorkflowAclProperties.GrantRule();
        rule.setSubjects(List.of("local@example.test", "user-1"));
        rule.setAuthorities(List.of("ROLE_ADMIN"));
        rule.setPermissions(List.of("data_masking_approve"));
        rule.setReadScopes(List.of("database:schema", "database:sample"));
        rule.setWriteScopes(List.of("database:masked-subset"));
        properties.setGrants(new LinkedHashMap<>(java.util.Map.of("local-data-masking", rule)));
        return properties;
    }
}
